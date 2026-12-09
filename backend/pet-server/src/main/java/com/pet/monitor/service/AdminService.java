package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.auth.AuthService;
import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.common.BizException;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.domain.entity.PetProfile;
import com.pet.monitor.domain.entity.SysUser;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.domain.dto.AdminOverview;
import com.pet.monitor.domain.dto.StaffSaveRequest;
import com.pet.monitor.domain.dto.UserSaveRequest;
import com.pet.monitor.domain.dto.WaybillAssignRequest;
import com.pet.monitor.mapper.OverviewMapper;
import com.pet.monitor.mapper.PetProfileMapper;
import com.pet.monitor.mapper.SysUserMapper;
import com.pet.monitor.mapper.WaybillMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 管理员端：数据看板、账号管理、员工档案。
 *
 * 看板上的每个数字都来自真实查询（趋势按最近 7 天的下单量、承运排名按实际运单数），
 * 只有尚未接入组件的能力（Redis、定位上报链路）在 systemStatus 里如实标注「未接入」。
 */
@Service
@RequiredArgsConstructor
public class AdminService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MM-dd");
    private static final Map<String, String> ROLE_NAMES = Map.of(
            "OWNER", "客户端",
            "DRIVER", "司机端",
            "CS", "客服端",
            "ADMIN", "管理员端");
    private static final Map<String, String> ROLE_COLORS = Map.of(
            "OWNER", "#2BA471",
            "DRIVER", "#3370FF",
            "CS", "#FF8800",
            "ADMIN", "#8B7CF6");

    private final SysUserMapper sysUserMapper;
    private final WaybillMapper waybillMapper;
    private final PetProfileMapper petProfileMapper;
    private final OverviewMapper overviewMapper;
    private final WaybillEventWriter eventWriter;
    private final WxSubscribeService wxPush;
    private final AuthService authService;
    private final PasswordEncoder passwordEncoder;

    /** 登录名：4-20 位字母数字下划线，避免中文/空格进 URL 与日志 */
    private static final Pattern ACCOUNT = Pattern.compile("^[A-Za-z0-9_]{4,20}$");
    /** 工号：允许字母数字与短横线，如 DRV-0235 / CS009 */
    private static final Pattern WORK_NO = Pattern.compile("^[A-Za-z0-9-]{3,20}$");
    private static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");
    private static final Pattern BIND_CODE = Pattern.compile("^\\d{6}$");

    public Map<String, Object> dashboard() {
        requireAdmin();
        // 8 个统计数字一次取完（视图 v_admin_overview）：原来是 7 条 count 分 7 次往返，
        // 且口径散在 Java 里；现在 SQL 只维护一处，也省掉看板首屏的往返开销。
        // 「在途」口径含待签收：到站但没签收的单，对管理员来说仍然在路上 —— 这条判断
        // 写在视图的 WHERE 里（status IN ('IN_TRANSIT','ARRIVED')），不再由调用方决定。
        AdminOverview ov = overviewMapper.overview();

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalWaybill", ov.getTotalWaybill());
        stats.put("inTransit", ov.getInTransit());
        stats.put("pendingPickup", ov.getPendingPickup());
        stats.put("delivered", ov.getDelivered());
        stats.put("unhandledAlarm", ov.getUnhandledAlarm());
        stats.put("userCount", ov.getUserCount());
        stats.put("carrierCount", ov.getCarrierCount());
        stats.put("onTimeRate", ov.getOnTimeRate());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("user", authService.currentUser());
        out.put("stats", stats);
        out.put("trend", trend7Days());
        out.put("carrierRank", carrierRank());
        out.put("roleDist", roleDist());
        out.put("systemStatus", systemStatus());
        return out;
    }

    /** 账号列表：按角色 + 关键字过滤，顺带回各角色数量（页签角标用） */
    public Map<String, Object> users(String role, String keyword) {
        requireAdmin();
        // 未认领的员工档案（bind_status=0）不是可登录账号，不混进「账号管理」
        List<SysUser> all = sysUserMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getBindStatus, true)
                .orderByAsc(SysUser::getId));
        String r = (role == null || role.isBlank() || "ALL".equalsIgnoreCase(role)) ? null : role;
        String kw = keyword == null ? "" : keyword.trim();

        List<Map<String, Object>> list = new ArrayList<>();
        for (SysUser u : all) {
            if (r != null && !r.equals(u.getRoleCode())) {
                continue;
            }
            if (!kw.isEmpty() && !contains(u.getNickname(), kw)
                    && !contains(u.getAccount(), kw) && !contains(u.getPhone(), kw)) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", u.getId());
            m.put("nickname", u.getNickname());
            m.put("account", u.getAccount() == null ? "" : u.getAccount());
            m.put("phone", maskPhone(u.getPhone()));
            // 员工账号在列表里要能看到工号，管理员才知道这个司机对应哪条车队档案
            m.put("workNo", u.getWorkNo() == null ? "" : u.getWorkNo());
            m.put("dept", u.getDept() == null ? "" : u.getDept());
            m.put("role", u.getRoleCode());
            m.put("roleName", ROLE_NAMES.getOrDefault(u.getRoleCode(), u.getRoleCode()));
            // 编辑表单要回填这些资料：少回一个字段，保存时就会被更新成 null，
            // 管理员只是改个昵称却把车牌清掉了，属于看不见的数据损坏
            m.put("realName", u.getRealName() == null ? "" : u.getRealName());
            m.put("plateNo", u.getPlateNo() == null ? "" : u.getPlateNo());
            m.put("vehicleModel", u.getVehicleModel() == null ? "" : u.getVehicleModel());
            m.put("tempControl", u.getTempControl() == null ? "" : u.getTempControl());
            m.put("memberLevel", u.getMemberLevel() == null ? "" : u.getMemberLevel());
            m.put("points", u.getPoints() == null ? 0 : u.getPoints());
            m.put("status", u.getStatus());
            m.put("statusText", "ACTIVE".equals(u.getStatus()) ? "正常" : "已停用");
            m.put("lastLogin", u.getLastLoginAt());
            m.put("createdAt", u.getCreatedAt());
            list.add(m);
        }

        Map<String, Integer> tally = new LinkedHashMap<>();
        tally.put("ALL", all.size());
        for (SysUser u : all) {
            tally.merge(u.getRoleCode(), 1, Integer::sum);
        }
        Map<String, Object> counts = new LinkedHashMap<>(tally);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("list", list);
        out.put("total", list.size());
        out.put("counts", counts);
        return out;
    }

    /** 启停账号：超管账号不允许停用，避免把自己锁在门外 */
    public Map<String, Object> toggleUser(Long id) {
        requireAdmin();
        SysUser u = sysUserMapper.selectById(id);
        if (u == null) {
            throw new BizException(404, "账号不存在");
        }
        if ("admin".equals(u.getAccount())) {
            throw new BizException("超级管理员账号不可停用");
        }
        String next = "ACTIVE".equals(u.getStatus()) ? "DISABLED" : "ACTIVE";
        SysUser patch = new SysUser();
        patch.setId(id);
        patch.setStatus(next);
        sysUserMapper.updateById(patch);
        return Map.of("id", id, "status", next, "statusText", "ACTIVE".equals(next) ? "正常" : "已停用");
    }

    /**
     * 新增 / 编辑账号。
     *
     * 校验集中在这里，而不是散在 Controller：这套规则前端也要照做一遍，
     * 服务端这层是最后一道，不能依赖前端拦。
     */
    public Map<String, Object> saveUser(UserSaveRequest req) {
        requireAdmin();
        LoginUser me = UserContext.required();
        boolean create = req.getId() == null;

        SysUser u = create ? new SysUser() : sysUserMapper.selectById(req.getId());
        if (u == null) {
            throw new BizException(404, "账号不存在");
        }

        String role = trim(req.getRoleCode());
        if (!ROLE_NAMES.containsKey(role)) {
            throw new BizException("角色不正确，只能是 OWNER / DRIVER / CS / ADMIN");
        }
        String status = trim(req.getStatus());
        if (status.isEmpty()) {
            status = create ? "ACTIVE" : u.getStatus();
        }
        if (!"ACTIVE".equals(status) && !"DISABLED".equals(status)) {
            throw new BizException("状态只能是 ACTIVE 或 DISABLED");
        }

        String account = trim(req.getAccount());
        if (account.isEmpty()) {
            // 微信用户靠 openid 登录，本来就没有登录名；员工必须有，否则密码登录不了
            if (!"OWNER".equals(role)) {
                throw new BizException("员工账号必须填写登录名");
            }
            account = null;
        } else {
            if (!ACCOUNT.matcher(account).matches()) {
                throw new BizException("登录名需 4-20 位字母、数字或下划线");
            }
            SysUser dup = sysUserMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                    .eq(SysUser::getAccount, account).last("LIMIT 1"));
            if (dup != null && !dup.getId().equals(req.getId())) {
                throw new BizException("登录名「" + account + "」已被占用");
            }
        }

        // 手机号三态：不传（null）= 不修改；传空串 = 清空；传值 = 校验后写入。
        // 列表接口的手机号是打码的，编辑表单拿不到原值，只能靠「不传即不改」兜住。
        String phone = req.getPhone() == null ? (create ? "" : null) : trim(req.getPhone());
        if (phone != null && !phone.isEmpty() && !PHONE.matcher(phone).matches()) {
            throw new BizException("手机号格式不正确");
        }

        String nickname = trim(req.getNickname());
        if (nickname.isEmpty()) {
            nickname = trim(req.getRealName());
        }
        if (nickname.isEmpty()) {
            throw new BizException("昵称不能为空");
        }
        if (nickname.length() > 50) {
            throw new BizException("昵称不能超过 50 个字");
        }

        // 三道防呆，都是为了避免管理员把自己锁在门外
        if (!create) {
            if (u.getId().equals(me.getId())) {
                if (!role.equals(u.getRoleCode())) {
                    throw new BizException("不能修改自己的角色");
                }
                if ("DISABLED".equals(status)) {
                    throw new BizException("不能停用自己的账号");
                }
            }
            if ("admin".equals(u.getAccount()) && !"ADMIN".equals(role)) {
                throw new BizException("内置超级管理员不能改角色");
            }
            boolean losingAdmin = "ADMIN".equals(u.getRoleCode())
                    && (!"ADMIN".equals(role) || "DISABLED".equals(status));
            if (losingAdmin && countActiveAdmins() <= 1) {
                throw new BizException("系统至少要保留一个可用的管理员账号");
            }
        }

        String pwd = req.getPassword() == null ? "" : req.getPassword().trim();
        if (pwd.isEmpty()) {
            // 客户端账号靠微信登录，后台补录时可以不设密码；员工必须能密码登录后台
            if (create && !"OWNER".equals(role)) {
                throw new BizException("新增账号必须设置初始密码");
            }
        } else {
            if (pwd.length() < 6 || pwd.length() > 20) {
                throw new BizException("密码长度需 6-20 位");
            }
            u.setPassword(passwordEncoder.encode(pwd));
        }

        u.setAccount(account);
        u.setRoleCode(role);
        u.setNickname(nickname);
        u.setRealName(emptyToNull(req.getRealName()));
        if (phone != null) {
            u.setPhone(phone.isEmpty() ? null : phone);
        }
        u.setStatus(status);
        u.setWorkNo(emptyToNull(req.getWorkNo()));
        u.setDept(emptyToNull(req.getDept()));
        u.setPlateNo(emptyToNull(req.getPlateNo()));
        u.setVehicleModel(emptyToNull(req.getVehicleModel()));
        u.setTempControl(emptyToNull(req.getTempControl()));
        u.setTitle(emptyToNull(req.getTitle()));
        u.setMemberLevel(emptyToNull(req.getMemberLevel()));
        if (req.getPoints() != null) {
            u.setPoints(Math.max(0, req.getPoints()));
        }

        if (create) {
            if (u.getPoints() == null) {
                u.setPoints(0);
            }
            u.setRating(java.math.BigDecimal.ZERO);
            sysUserMapper.insert(u);
        } else {
            sysUserMapper.updateById(u);
            // updateById 默认跳过 null 字段，「清空手机号 / 清空车牌」这类操作会静默失效，
            // 所以只把「表单里真的会提交」的字段显式写一遍；title / rating 这类
            // 表单不管的字段必须留给 updateById，否则会被顺手清成 null
            sysUserMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                    .eq(SysUser::getId, u.getId())
                    .set(SysUser::getAccount, u.getAccount())
                    .set(SysUser::getRealName, u.getRealName())
                    .set(SysUser::getPhone, u.getPhone())
                    .set(SysUser::getWorkNo, u.getWorkNo())
                    .set(SysUser::getDept, u.getDept())
                    .set(SysUser::getPlateNo, u.getPlateNo())
                    .set(SysUser::getVehicleModel, u.getVehicleModel())
                    .set(SysUser::getTempControl, u.getTempControl())
                    .set(SysUser::getMemberLevel, u.getMemberLevel()));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", u.getId());
        out.put("account", u.getAccount());
        out.put("nickname", u.getNickname());
        out.put("role", u.getRoleCode());
        out.put("roleName", ROLE_NAMES.get(u.getRoleCode()));
        out.put("status", u.getStatus());
        out.put("created", create);
        return out;
    }

    /**
     * 录入 / 编辑员工档案（直接落在 sys_user 上，不再单开一张档案表）。
     *
     * 新建时写一行 status='UNBOUND'、没有 openid / 登录名的账号：
     * 它不能登录、也不出现在「账号管理」列表里，只出现在员工档案页，
     * 等员工拿工号 + 绑定码认领后才转 ACTIVE。这样「先录人、后开号」的流程不变，
     * 但少了一张与账号 1:1 的表，也少了一次 join。
     */
    public Map<String, Object> saveStaff(StaffSaveRequest req) {
        requireAdmin();
        boolean create = req.getId() == null;
        SysUser s = create ? null : sysUserMapper.selectById(req.getId());
        if (!create && s == null) {
            throw new BizException(404, "员工档案不存在");
        }

        String workNo = trim(req.getWorkNo()).toUpperCase();
        if (!WORK_NO.matcher(workNo).matches()) {
            throw new BizException("工号需 3-20 位字母、数字或短横线");
        }
        SysUser dup = sysUserMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getWorkNo, workNo).last("LIMIT 1"));
        if (dup != null && !dup.getId().equals(req.getId())) {
            throw new BizException("工号「" + workNo + "」已存在");
        }

        String role = trim(req.getRoleCode()).toUpperCase();
        if (!"DRIVER".equals(role) && !"CS".equals(role) && !"ADMIN".equals(role)) {
            throw new BizException("员工角色只能是 DRIVER / CS / ADMIN");
        }
        if (!create && Boolean.TRUE.equals(s.getBindStatus()) && !role.equals(s.getRoleCode())) {
            throw new BizException("该员工已绑定微信，改角色请先解绑，否则账号与档案会对不上");
        }

        String name = trim(req.getRealName());
        if (name.isEmpty()) {
            throw new BizException("员工姓名不能为空");
        }

        String code = trim(req.getBindCode());
        if (code.isEmpty()) {
            code = create ? randomBindCode() : s.getBindCode();
        } else {
            if (!BIND_CODE.matcher(code).matches()) {
                throw new BizException("绑定码需 6 位数字");
            }
            SysUser sameCode = sysUserMapper.selectOne(Wrappers.<SysUser>lambdaQuery()
                    .eq(SysUser::getBindCode, code).last("LIMIT 1"));
            if (sameCode != null && !sameCode.getId().equals(req.getId())) {
                throw new BizException("绑定码已被其他员工占用");
            }
        }

        SysUser row = create ? new SysUser() : s;
        row.setWorkNo(workNo);
        row.setBindCode(code);
        row.setRoleCode(role);
        row.setNickname(name);
        row.setRealName(name);
        row.setDept(emptyToNull(req.getDept()));
        row.setStaffRemark(emptyToNull(req.getRemark()));
        if (create) {
            row.setBindStatus(false);
            row.setStatus("UNBOUND");
            row.setPoints(0);
            row.setRating(java.math.BigDecimal.ZERO);
            sysUserMapper.insert(row);
        } else {
            sysUserMapper.updateById(row);
            // 同账号编辑：空部门 / 空备注要能真的清掉，不能被 null 策略吞掉
            sysUserMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                    .eq(SysUser::getId, row.getId())
                    .set(SysUser::getDept, row.getDept())
                    .set(SysUser::getStaffRemark, row.getStaffRemark()));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", row.getId());
        out.put("workNo", row.getWorkNo());
        out.put("bindCode", row.getBindCode());
        out.put("realName", row.getRealName());
        out.put("role", row.getRoleCode());
        out.put("roleName", ROLE_NAMES.get(row.getRoleCode()));
        out.put("dept", row.getDept());
        out.put("bound", Boolean.TRUE.equals(row.getBindStatus()));
        out.put("created", create);
        return out;
    }

    /** 员工档案：工号 + 绑定状态，管理员据此把绑定码发给员工 */
    public List<Map<String, Object>> staff() {
        requireAdmin();
        // 有工号的就是员工；档案与账号同表，已认领的直接读出手机号，不用再 join
        List<SysUser> staff = sysUserMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                .isNotNull(SysUser::getWorkNo)
                .ne(SysUser::getWorkNo, "")
                .orderByAsc(SysUser::getId));
        List<Map<String, Object>> out = new ArrayList<>();
        for (SysUser s : staff) {
            boolean bound = Boolean.TRUE.equals(s.getBindStatus());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("workNo", s.getWorkNo());
            m.put("name", s.getRealName() == null ? s.getNickname() : s.getRealName());
            m.put("role", s.getRoleCode());
            m.put("roleName", ROLE_NAMES.getOrDefault(s.getRoleCode(), s.getRoleCode()));
            m.put("dept", s.getDept());
            m.put("phone", s.getPhone() == null ? "--" : maskPhone(s.getPhone()));
            m.put("bound", bound);
            m.put("wxName", bound ? "已绑定微信" : "未绑定");
            // 绑定码只给未绑定的档案：已绑定的码再用就是口令泄漏
            m.put("bindCode", bound ? null : s.getBindCode());
            m.put("remark", s.getStaffRemark());
            m.put("bindAt", s.getBindAt());
            out.add(m);
        }
        return out;
    }

    /* ------------------------------ 派单 ------------------------------ */

    /**
     * 待揽收运单，按「有没有司机」分成两个视角：
     * scope=UNASSIGNED（默认）是待派单池，scope=ASSIGNED 是已派单等待司机接单。
     * 下单接口只写运单不写 driver_id，所以新单都会落到第一个池子里。
     */
    public List<Map<String, Object>> pendingAssign(String scope) {
        requireAdmin();
        boolean assigned = "ASSIGNED".equalsIgnoreCase(scope);
        com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Waybill> q =
                Wrappers.<Waybill>lambdaQuery()
                        .eq(Waybill::getStatus, WaybillStatus.PENDING_PICKUP)
                        .orderByAsc(Waybill::getCreatedAt);
        if (assigned) {
            q.isNotNull(Waybill::getDriverId);
        } else {
            q.isNull(Waybill::getDriverId);
        }
        List<Waybill> bills = waybillMapper.selectList(q);
        List<Map<String, Object>> out = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (Waybill w : bills) {
            SysUser owner = w.getOwnerId() == null ? null : sysUserMapper.selectById(w.getOwnerId());
            PetProfile pet = w.getPetId() == null ? null : petProfileMapper.selectById(w.getPetId());
            SysUser driver = w.getDriverId() == null ? null : sysUserMapper.selectById(w.getDriverId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", w.getId());
            m.put("waybillNo", w.getWaybillNo());
            m.put("petName", pet == null ? "—" : pet.getName());
            m.put("petBreed", pet == null ? "" : pet.getBreed());
            m.put("ownerName", owner == null ? "—" : owner.getNickname());
            m.put("from", w.getFromCity());
            m.put("to", w.getToCity());
            m.put("distanceKm", w.getDistanceTotal() == null ? 0 : Math.round(w.getDistanceTotal() / 1000.0));
            m.put("fee", w.getFee());
            m.put("expectTime", w.getEstimateTime());
            m.put("driverId", w.getDriverId());
            m.put("driverName", driver == null ? null : driver.getNickname());
            m.put("driverPlate", driver == null ? null : driver.getPlateNo());
            m.put("waitMinutes", w.getCreatedAt() == null ? 0
                    : Math.max(0, Duration.between(w.getCreatedAt(), now).toMinutes()));
            out.add(m);
        }
        return out;
    }

    /**
     * 派单用的司机下拉：只列在岗司机，并把「在途 / 待接单」带上，
     * 免得把单派给已经满载的人 —— 这比在派单时才校验运力更省事。
     */
    public List<Map<String, Object>> driverOptions() {
        requireAdmin();
        List<SysUser> drivers = sysUserMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getRoleCode, "DRIVER")
                .eq(SysUser::getBindStatus, true)
                .ne(SysUser::getStatus, "DISABLED")
                .orderByAsc(SysUser::getId));
        List<Map<String, Object>> out = new ArrayList<>();
        for (SysUser d : drivers) {
            long running = countDriverBills(d.getId(), WaybillStatus.IN_TRANSIT) + countDriverBills(d.getId(), WaybillStatus.ARRIVED);
            long pending = countDriverBills(d.getId(), WaybillStatus.PENDING_PICKUP);
            String plate = trim(d.getPlateNo());
            String workNo = trim(d.getWorkNo());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", d.getId());
            m.put("name", d.getNickname());
            m.put("workNo", workNo);
            m.put("plateNo", plate);
            m.put("dept", d.getDept());
            m.put("running", running);
            m.put("pending", pending);
            // 前端弹层直接用这个串渲染，省得模板里拼三段可能为空的值
            m.put("label", d.getNickname()
                    + (workNo.isEmpty() ? "" : " · " + workNo)
                    + (plate.isEmpty() ? "" : " · " + plate));
            m.put("busy", running > 0);
            out.add(m);
        }
        return out;
    }

    /**
     * 派单 / 改派 / 收回，三种动作走同一个入口：
     * driverId 为空即「收回派单」，运单退回待接单池。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> assign(WaybillAssignRequest req) {
        requireAdmin();
        LoginUser me = UserContext.required();
        Waybill w = waybillMapper.selectById(req.getWaybillId());
        if (w == null) {
            throw new BizException(404, "运单不存在");
        }
        // 运输中改派会把已上报的轨迹算到新司机头上，进度/告警口径全乱，直接拦住
        if (!WaybillStatus.PENDING_PICKUP.equals(w.getStatus())) {
            throw new BizException("运单当前为「" + waybillStatus(w.getStatus()) + "」，只有待揽收的运单可以派单");
        }
        Long old = w.getDriverId();
        LocalDateTime now = LocalDateTime.now();
        String action;

        if (req.getDriverId() == null) {
            if (old == null) {
                throw new BizException("该运单还没有派给司机，无需收回");
            }
            // 显式 set：updateById 会跳过 null 字段，「收回派单」写不下去
            waybillMapper.update(null, Wrappers.<Waybill>lambdaUpdate()
                    .eq(Waybill::getId, w.getId())
                    .set(Waybill::getDriverId, null));
            eventWriter.add(w.getId(), "UNASSIGN", "收回派单",
                    "管理员 " + me.getNickname() + " 收回派单，运单退回待接单池", now, me.getId());
            action = "UNASSIGN";
        } else {
            SysUser d = sysUserMapper.selectById(req.getDriverId());
            if (d == null || !"DRIVER".equals(d.getRoleCode())) {
                throw new BizException("只能派给司机账号");
            }
            if ("DISABLED".equals(d.getStatus())) {
                throw new BizException("司机「" + d.getNickname() + "」账号已停用，无法派单");
            }
            if (req.getDriverId().equals(old)) {
                throw new BizException("该运单已经派给「" + d.getNickname() + "」了");
            }
            waybillMapper.update(null, Wrappers.<Waybill>lambdaUpdate()
                    .eq(Waybill::getId, w.getId())
                    .set(Waybill::getDriverId, d.getId()));
            boolean reassign = old != null;
            String plate = trim(d.getPlateNo());
            eventWriter.add(w.getId(), reassign ? "REASSIGN" : "ASSIGN",
                    reassign ? "改派司机" : "派单",
                    "管理员 " + me.getNickname() + (reassign ? " 改派给 " : " 派单给 ")
                            + d.getNickname() + (plate.isEmpty() ? "" : "（" + plate + "）"),
                    now, me.getId());
            action = reassign ? "REASSIGN" : "ASSIGN";
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("waybillNo", w.getWaybillNo());
        out.put("driverId", req.getDriverId());
        out.put("action", action);
        out.put("statusText", "待揽收");

        // 派单/改派给货主推一条订单状态通知（收回派单还没司机，不推）
        if (!"UNASSIGN".equals(action)) {
            wxPush.pushOrderStatusAsync(w.getId(),
                    "REASSIGN".equals(action) ? "已改派司机，等待接单" : "已派单，等待司机接单");
        }
        return out;
    }

    private long countDriverBills(Long driverId, String status) {
        return waybillMapper.selectCount(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getDriverId, driverId)
                .eq(Waybill::getStatus, status));
    }

    private String waybillStatus(String status) {
        // 与 WaybillService / CarrierService 共用一张表，别再各写一份 switch
        return WaybillStatus.text(status);
    }

    /** 管理员接口统一在这里拦一道，省得每个方法各写一遍角色判断 */
    private void requireAdmin() {
        LoginUser me = UserContext.required();
        if (!"ADMIN".equals(me.getRole())) {
            throw new BizException(403, "仅管理员可以访问");
        }
    }

    /* ------------------------------ 看板取数 ------------------------------ */

    /** 最近 7 天的下单量，按日期分桶（数据量小，放内存里分组比写一条 GROUP BY 更省事） */
    private List<Map<String, Object>> trend7Days() {
        LocalDate today = LocalDate.now();
        LocalDateTime from = today.minusDays(6).atStartOfDay();
        List<Waybill> recent = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                .ge(Waybill::getCreatedAt, from)
                .select(Waybill::getId, Waybill::getCreatedAt));
        Map<LocalDate, Integer> bucket = recent.stream()
                .filter(w -> w.getCreatedAt() != null)
                .collect(Collectors.groupingBy(w -> w.getCreatedAt().toLocalDate(),
                        Collectors.summingInt(w -> 1)));

        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", d.format(DAY));
            m.put("value", bucket.getOrDefault(d, 0));
            out.add(m);
        }
        return out;
    }

    /** 承运排名：按司机的实际运单数排序，准时率同口径计算 */
    private List<Map<String, Object>> carrierRank() {
        List<SysUser> drivers = sysUserMapper.selectList(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getRoleCode, "DRIVER")
                .eq(SysUser::getBindStatus, true));
        List<Map<String, Object>> out = new ArrayList<>();
        for (SysUser d : drivers) {
            List<Waybill> bills = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                    .eq(Waybill::getDriverId, d.getId())
                    .select(Waybill::getId, Waybill::getStatus,
                            Waybill::getEstimateTime, Waybill::getDeliveredTime));
            if (bills.isEmpty()) {
                continue;
            }
            long done = bills.stream().filter(b -> WaybillStatus.DELIVERED.equals(b.getStatus())).count();
            long onTime = bills.stream()
                    .filter(b -> WaybillStatus.DELIVERED.equals(b.getStatus()))
                    .filter(b -> b.getEstimateTime() == null || b.getDeliveredTime() == null
                            || !b.getDeliveredTime().isAfter(b.getEstimateTime()))
                    .count();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", d.getNickname());
            m.put("orders", bills.size());
            m.put("rate", done == 0 ? 100.0
                    : Math.round(onTime * 1000.0 / done) / 10.0);
            out.add(m);
        }
        out.sort((a, b) -> Integer.compare((int) b.get("orders"), (int) a.get("orders")));
        return out.size() > 4 ? out.subList(0, 4) : out;
    }

    /** 四端人数分布，颜色与前端角色标签保持一致 */
    private List<Map<String, Object>> roleDist() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String role : new String[]{"OWNER", "DRIVER", "CS", "ADMIN"}) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", ROLE_NAMES.get(role));
            m.put("count", sysUserMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                    .eq(SysUser::getRoleCode, role)));
            m.put("color", ROLE_COLORS.get(role));
            out.add(m);
        }
        return out;
    }

    /** 运行状态：接口本身能进来就说明 API 活着；MySQL 用一次 count 探活；没接的能力如实标注 */
    private List<Map<String, Object>> systemStatus() {
        List<Map<String, Object>> out = new ArrayList<>();
        out.add(status("API 服务", true, "接口响应正常"));
        try {
            sysUserMapper.selectCount(null);
            out.add(status("MySQL 主库", true, "连接正常"));
        } catch (Exception e) {
            out.add(status("MySQL 主库", false, "连接异常"));
        }
        out.add(status("Redis 缓存", false, "未接入（单机部署无会话缓存）"));
        out.add(status("定位上报链路", false, "模拟器上报，未接真实 GPS 网关"));
        return out;
    }

    private Map<String, Object> status(String name, boolean ok, String desc) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("ok", ok);
        m.put("desc", desc);
        return m;
    }

    private long countActiveAdmins() {
        return sysUserMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getRoleCode, "ADMIN")
                .eq(SysUser::getStatus, "ACTIVE"));
    }

    /** 6 位数字绑定码；撞码就重摇，20 次还撞基本只能说明库里有几万个员工 */
    private String randomBindCode() {
        for (int i = 0; i < 20; i++) {
            String code = String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
            Long n = sysUserMapper.selectCount(Wrappers.<SysUser>lambdaQuery()
                    .eq(SysUser::getBindCode, code));
            if (n == null || n == 0) {
                return code;
            }
        }
        throw new BizException("生成绑定码失败，请手动指定");
    }

    private String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone == null ? "--" : phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    private boolean contains(String s, String kw) {
        return s != null && s.contains(kw);
    }
}
