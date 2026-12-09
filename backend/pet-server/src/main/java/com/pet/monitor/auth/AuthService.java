package com.pet.monitor.auth;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.auth.vo.LoginVO;
import com.pet.monitor.auth.vo.UserVO;
import com.pet.monitor.common.BizException;
import com.pet.monitor.config.WechatProperties;
import com.pet.monitor.domain.entity.SysUser;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.mapper.SysUserMapper;
import com.pet.monitor.mapper.WaybillMapper;
import com.pet.monitor.service.WxApiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 登录与身份绑定。
 *
 * 两条入口：
 *   1) 微信授权：code → openid → 查 sys_user.openid。
 *      命中员工 → 直接进对应工作台；没命中 → 自动注册成客户端（OWNER）。
 *   2) 账号密码：给 Web 管理端和答辩现场备用，密码按 {noop}/{bcrypt} 前缀校验。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final Map<String, String> ROLE_NAMES = Map.of(
            "OWNER", "客户端",
            "DRIVER", "司机端",
            "CS", "客服端",
            "ADMIN", "管理员端");

    private final SysUserMapper sysUserMapper;
    private final WaybillMapper waybillMapper;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;
    private final WechatProperties wechat;
    private final WxApiClient wxApi;

    public LoginVO loginByPassword(String account, String password, String role) {
        SysUser user = sysUserMapper.selectOne(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getAccount, account));
        if (user == null) {
            throw new BizException("账号不存在，请使用演示账号");
        }
        if (user.getPassword() == null || user.getPassword().isEmpty()) {
            // 微信登录自动开号的客户端、以及只录入档案未设密码的司机都会走到这里；
            // 不拦的话 passwordEncoder.matches(raw, null) 会 NPE，前端只看到 500
            throw new BizException("该账号未设置登录密码，请用微信登录，或联系管理员重置密码");
        }
        if (!passwordEncoder.matches(password, user.getPassword())) {
            throw new BizException("密码错误");
        }
        if (role != null && !role.isEmpty() && !role.equals(user.getRoleCode())) {
            throw new BizException("该账号属于「" + roleName(user.getRoleCode()) + "」，与所选入口不一致");
        }
        if ("DISABLED".equals(user.getStatus())) {
            throw new BizException("账号已停用，请联系管理员");
        }
        touchLogin(user);
        LoginVO vo = session(user);
        vo.setOpenid("oPwd_" + user.getId());
        return vo;
    }

    public LoginVO loginByWechat(String code, String openid) {
        return loginWithOpenid(resolveOpenid(code, openid));
    }

    /** 按 openid 找人或自动注册，登录成功返回会话 */
    private LoginVO loginWithOpenid(String openid) {
        SysUser user = sysUserMapper.selectOne(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getOpenid, openid));
        if (user == null) {
            // 首次进来：自动注册成客户端，符合「微信一键登录」的产品预期
            user = registerOwner(openid);
        }
        if ("DISABLED".equals(user.getStatus())) {
            throw new BizException("账号已停用，请联系管理员");
        }
        touchLogin(user);
        LoginVO vo = session(user);
        vo.setOpenid(openid);
        return vo;
    }

    /**
     * 员工认领：工号 + 绑定码 → 把当前微信 openid 写到自己名下。
     *
     * 员工档案与账号是同一行（sys_user）：管理员录入时先建一行 status='UNBOUND'、
     * 没有 openid / 登录名的记录，员工认领后才转 ACTIVE。
     * 这样「未认领的工号」天然不可能登录 —— 没有 openid 也没有账号密码，
     * 不必再靠额外的档案表来判断身份是否已激活。
     */
    public LoginVO bind(String openid, String workNo, String bindCode) {
        if (openid == null || openid.isEmpty()) {
            throw new BizException(401, "登录已过期，请重新微信授权登录");
        }
        SysUser staff = sysUserMapper.selectOne(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getWorkNo, workNo).last("LIMIT 1"));
        if (staff == null) {
            throw new BizException("工号不存在，请联系管理员确认是否已录入");
        }
        if (staff.getBindCode() == null) {
            // 绑定码用完即焚：认领后这一列会被清空。
            // 此时要区分「工号已被人用掉」和「码输错了」，否则真正的主人换微信后
            // 只会看到「绑定码不正确」，无从知道该找管理员解绑。
            throw new BizException(Boolean.TRUE.equals(staff.getBindStatus())
                    ? "该工号已绑定其他微信，如需更换设备请联系管理员解绑"
                    : "该工号的绑定码已失效，请联系管理员重新生成");
        }
        if (!staff.getBindCode().equals(bindCode)) {
            throw new BizException("绑定码不正确");
        }
        // 已绑定的工号不能被第二个微信抢走：绑定码是「一次性凭证」，
        // 但它躺在管理员表格里，泄露了也不能让人顶替在职司机
        if (Boolean.TRUE.equals(staff.getBindStatus()) && staff.getBindOpenid() != null
                && !staff.getBindOpenid().equals(openid)) {
            throw new BizException("该工号已被其他微信绑定，请联系管理员解绑");
        }

        // 一个微信只认一个员工身份：先看这个 openid 是否已经绑给别人
        SysUser occupied = sysUserMapper.selectOne(
                Wrappers.<SysUser>lambdaQuery().eq(SysUser::getOpenid, openid));
        if (occupied != null && !occupied.getId().equals(staff.getId())) {
            throw new BizException("当前微信已绑定为「" + roleName(occupied.getRoleCode())
                    + "」，一个微信只能对应一个身份。验收其他角色请退回登录页用「演示模式」切换");
        }

        SysUser patch = new SysUser();
        patch.setId(staff.getId());
        patch.setOpenid(openid);
        patch.setBindStatus(true);
        patch.setBindAt(LocalDateTime.now());
        patch.setBindOpenid(openid);
        patch.setStatus("ACTIVE");
        sysUserMapper.updateById(patch);
        // 绑定码用完即焚：同一个码再被拿去试，也不该还有效
        sysUserMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .eq(SysUser::getId, staff.getId())
                .set(SysUser::getBindCode, null));
        staff.setOpenid(openid);
        staff.setBindStatus(true);
        staff.setStatus("ACTIVE");

        touchLogin(staff);
        LoginVO vo = session(staff);
        vo.setOpenid(openid);
        vo.setJustBound(true);
        return vo;
    }

    /**
     * 演示用「换一个微信号」：答辩时只有一个微信，也要能给老师切四个端。
     * 做法是挑一个还没被真实微信占用的同角色账号，把它的 openid 设成 oDemo_<ROLE>。
     */
    public LoginVO demoLogin(String role) {
        if (role == null || role.isEmpty() || "OWNER".equals(role)) {
            // 演示货主固定取种子账号 account='owner'，**不再用 openid 定位**。
            //
            // 原来这里走 loginWithOpenid("oDemo_OWNER")，靠 openid 找演示账号；
            // 但 openid 现在还兼着「真实微信身份」的职责 —— 真机授权拿到的 openid
            // 必须挂在演示货主身上，货主才能收到告警与订单状态推送。
            // 两个职责抢同一个字段，用 openid 定位就会互相踩：挂了真 openid，
            // 演示登录就找不到人，于是自动注册一个空账号，名下 6 张运单全部消失。
            SysUser demo = sysUserMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                    .eq(SysUser::getAccount, "owner")
                    .last("LIMIT 1"));
            if (demo == null) {
                throw new BizException("找不到演示货主账号（account=owner），请先导入种子数据");
            }
            // 演示入口也得看状态：账号在后台被停用后，这里还能换出一张 token，
            // 下一个请求就被拦截器打回 401，前端表现为「登录成功 → 立刻被踢」的鬼打墙。
            if ("DISABLED".equals(demo.getStatus())) {
                throw new BizException("演示账号已被停用，请先在后台「账号」页启用");
            }
            touchLogin(demo);
            LoginVO vo = session(demo);
            vo.setOpenid(demo.getOpenid());
            return vo;
        }
        SysUser user = sysUserMapper.selectOne(
                Wrappers.<SysUser>lambdaQuery()
                        .eq(SysUser::getRoleCode, role)
                        .eq(SysUser::getBindStatus, true)
                        .ne(SysUser::getStatus, "UNBOUND")
                        .orderByAsc(SysUser::getId)
                        .last("LIMIT 1"));
        if (user == null) {
            throw new BizException("没有可用的" + roleName(role) + "演示账号，请先在后台录入员工");
        }
        if ("DISABLED".equals(user.getStatus())) {
            throw new BizException("演示账号「" + (user.getNickname() == null ? user.getAccount() : user.getNickname())
                    + "」已停用，请先在后台「账号」页启用");
        }
        String demoOpenid = "oDemo_" + role;
        if (user.getOpenid() == null || user.getOpenid().startsWith("oDemo_")) {
            SysUser patch = new SysUser();
            patch.setId(user.getId());
            patch.setOpenid(demoOpenid);
            sysUserMapper.updateById(patch);
            user.setOpenid(demoOpenid);
        }
        touchLogin(user);
        LoginVO vo = session(user);
        vo.setOpenid(user.getOpenid());
        return vo;
    }

    public UserVO currentUser() {
        LoginUser me = UserContext.required();
        SysUser user = sysUserMapper.selectById(me.getId());
        if (user == null) {
            throw new BizException(401, "账号不存在或已被删除");
        }
        return toVO(user);
    }

    /**
     * code → openid 的两条路径：
     *   mock 模式：前端传了 openid 就用（方便演示切身份），否则本地派生稳定的伪 openid；
     *   真实模式：只认 code2session。前端传的 openid 一律不采信 ——
     *             它是明文参数，采信等于「知道谁的 openid 就能登谁的号」，
     *             而且订阅消息推送要求 openid 来自真实授权，伪 openid 必然 40003。
     */
    private String resolveOpenid(String code, String openid) {
        if (wechat.isMock()) {
            return (openid != null && !openid.isEmpty()) ? openid : mockOpenid(code);
        }
        if (code == null || code.isBlank()) {
            throw new BizException(401, "缺少微信登录 code");
        }
        return wxApi.code2session(code);
    }

    /**
     * 没有 AppSecret 时的本地替代：把 code 派生成稳定 openid。
     * 同一个微信号多次登录拿到同一个 openid，才能演示「登录态保持」。
     */
    private String mockOpenid(String code) {
        String c = (code == null || code.isBlank()) ? "no-code" : code;
        long h = 5381;
        for (int i = 0; i < c.length(); i++) {
            h = (h * 33 + c.charAt(i)) % 2147483647L;
        }
        return "oMock_" + Long.toString(Math.abs(h), 36);
    }

    private SysUser registerOwner(String openid) {
        SysUser u = new SysUser();
        u.setOpenid(openid);
        u.setRoleCode("OWNER");
        String suffix = openid.length() > 4 ? openid.substring(openid.length() - 4) : openid;
        u.setNickname("微信用户" + suffix);
        u.setMemberLevel("普通会员");
        u.setPoints(0);
        u.setStatus("ACTIVE");
        sysUserMapper.insert(u);
        log.info("新微信用户自动注册: id={}, openid={}", u.getId(), openid);
        return u;
    }

    private void touchLogin(SysUser user) {
        SysUser patch = new SysUser();
        patch.setId(user.getId());
        patch.setLastLoginAt(LocalDateTime.now());
        sysUserMapper.updateById(patch);
    }

    private LoginVO session(SysUser user) {
        LoginUser loginUser = new LoginUser(user.getId(), user.getRoleCode(), user.getAccount(), user.getNickname());
        LoginVO vo = new LoginVO();
        vo.setToken(jwtService.issue(loginUser));
        vo.setRole(user.getRoleCode());
        vo.setUser(toVO(user));
        vo.setBound(!"OWNER".equals(user.getRoleCode()));
        return vo;
    }

    private UserVO toVO(SysUser u) {
        UserVO vo = new UserVO();
        vo.setId(u.getId());
        vo.setAccount(u.getAccount());
        vo.setNickname(u.getNickname());
        vo.setRealName(u.getRealName());
        vo.setPhone(u.getPhone());
        vo.setAvatar(u.getAvatar());
        vo.setMemberLevel(u.getMemberLevel());
        vo.setPoints(u.getPoints());
        vo.setWorkNo(u.getWorkNo());
        vo.setDept(u.getDept());
        vo.setPlateNo(u.getPlateNo());
        vo.setTitle(u.getTitle());
        vo.setRating(u.getRating());
        vo.setRole(u.getRoleCode());
        vo.setRoleName(roleName(u.getRoleCode()));
        vo.setStatus(u.getStatus());
        fillStats(vo, u);
        return vo;
    }

    /** 「我的」页面顶部的三个统计位，按角色给不同口径 */
    private void fillStats(UserVO vo, SysUser u) {
        List<UserVO.StatLabel> labels = new ArrayList<>();
        Map<String, Object> stats = new HashMap<>();
        Long ownerId = "OWNER".equals(u.getRoleCode()) ? u.getId() : null;
        Long driverId = "DRIVER".equals(u.getRoleCode()) ? u.getId() : null;

        if (ownerId != null) {
            labels.add(new UserVO.StatLabel("totalWaybill", "累计运单"));
            labels.add(new UserVO.StatLabel("inTransit", "运输中"));
            labels.add(new UserVO.StatLabel("alarmCount", "待处理告警"));
            stats.put("totalWaybill", count(ownerId, null, null));
            stats.put("inTransit", count(ownerId, null, WaybillStatus.IN_TRANSIT) + count(ownerId, null, WaybillStatus.ARRIVED));
            stats.put("alarmCount", 0);
        } else if (driverId != null) {
            labels.add(new UserVO.StatLabel("totalTask", "累计任务"));
            labels.add(new UserVO.StatLabel("running", "进行中"));
            labels.add(new UserVO.StatLabel("todayDone", "今日完成"));
            stats.put("totalTask", count(null, driverId, null));
            stats.put("running", count(null, driverId, WaybillStatus.IN_TRANSIT) + count(null, driverId, WaybillStatus.ARRIVED));
            stats.put("todayDone", todayDelivered(driverId));
        } else {
            labels.add(new UserVO.StatLabel("pendingTicket", "待处理工单"));
            labels.add(new UserVO.StatLabel("todayDone", "今日处理"));
            stats.put("pendingTicket", 0);
            stats.put("todayDone", 0);
        }
        vo.setStatLabels(labels);
        vo.setStats(stats);
    }

    private long count(Long ownerId, Long driverId, String status) {
        return waybillMapper.selectCount(Wrappers.<Waybill>lambdaQuery()
                .eq(ownerId != null, Waybill::getOwnerId, ownerId)
                .eq(driverId != null, Waybill::getDriverId, driverId)
                .eq(status != null, Waybill::getStatus, status));
    }

    private long todayDelivered(Long driverId) {
        return waybillMapper.selectCount(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getDriverId, driverId)
                .eq(Waybill::getStatus, WaybillStatus.DELIVERED)
                .ge(Waybill::getDeliveredTime, LocalDate.now().atStartOfDay()));
    }

    private String roleName(String role) {
        return ROLE_NAMES.getOrDefault(role, role);
    }
}
