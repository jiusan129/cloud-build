package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.common.BizException;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.domain.dto.WaybillCancelRequest;
import com.pet.monitor.domain.dto.WaybillCreateRequest;
import com.pet.monitor.domain.dto.WaybillFlat;
import com.pet.monitor.domain.entity.PetProfile;
import com.pet.monitor.domain.entity.ServiceItem;
import com.pet.monitor.domain.entity.SysConfig;
import com.pet.monitor.domain.entity.TrackPoint;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.domain.entity.WaybillEvent;
import com.pet.monitor.domain.entity.WaybillServiceItem;
import com.pet.monitor.domain.vo.WaybillCreateVO;
import com.pet.monitor.domain.vo.WaybillDetailVO;
import com.pet.monitor.domain.vo.WaybillListItemVO;
import com.pet.monitor.domain.vo.WaybillListVO;
import com.pet.monitor.mapper.PetProfileMapper;
import com.pet.monitor.mapper.ServiceItemMapper;
import com.pet.monitor.mapper.SysConfigMapper;
import com.pet.monitor.mapper.TrackPointMapper;
import com.pet.monitor.mapper.WaybillEventMapper;
import com.pet.monitor.mapper.WaybillMapper;
import com.pet.monitor.mapper.WaybillServiceMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 运单查询与写操作。
 * 权限按角色收口：客户端只看自己的单，司机只看派给自己的单，客服/管理员看全量。
 * 这层判断放在 service 而不是 SQL，是因为后面新增角色只要改一处 switch。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WaybillService {

    /** 基础运费含 200 km，超出部分按 sys_config 的 fee.per_km 另计 */
    private static final int BASIC_INCLUDED_KM = 200;

    /** 干线平均速度（米/分钟）≈100km/h，用于把里程折算成送达时间 */
    private static final int AVG_SPEED_M_PER_MIN = 1667;

    /** 揽收 + 装卸 + 出城的固定耗时（分钟） */
    private static final int HANDLING_MIN = 30;

    private static final DateTimeFormatter DAY_SEQ = DateTimeFormatter.ofPattern("yyyyMMdd");

    /** 上表下发的送达时段是「今天 14:00-16:00」这种标签，这里只认几种明确的日期时间写法 */
    private static final DateTimeFormatter[] DATETIME_PATTERNS = {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm"),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    };

    private final WaybillMapper waybillMapper;
    private final WaybillServiceMapper waybillServiceMapper;
    private final WaybillEventMapper waybillEventMapper;
    private final WaybillEventWriter eventWriter;
    private final TrackPointMapper trackPointMapper;
    private final PetProfileMapper petProfileMapper;
    private final ServiceItemMapper serviceItemMapper;
    private final SysConfigMapper sysConfigMapper;
    private final RouteService routeService;

    /**
     * 列表：分页 + 关键字 + 角色隔离。
     * 「ALL」是小程序 tab 的写法，落到 SQL 就是不加条件，不用为它造一个状态值。
     */
    public WaybillListVO list(String status, Integer page, Integer pageSize, String keyword) {
        LoginUser me = UserContext.required();
        Long ownerId = "OWNER".equals(me.getRole()) ? me.getId() : null;
        Long driverId = "DRIVER".equals(me.getRole()) ? me.getId() : null;

        int p = (page == null || page < 1) ? 1 : page;
        int size = (pageSize == null || pageSize < 1) ? 10 : Math.min(pageSize, 100);
        String st = (status == null || status.isBlank() || "ALL".equalsIgnoreCase(status)) ? null : status;
        String kw = (keyword == null || keyword.isBlank()) ? null : keyword.trim();

        Page<WaybillFlat> pg = new Page<>(p, size);
        List<WaybillListItemVO> rows = waybillMapper.selectFlat(pg, ownerId, driverId, st, null, kw).stream()
                .map(this::toListItem)
                .collect(Collectors.toList());
        return WaybillListVO.of(rows, pg.getTotal(), p, size);
    }

    public WaybillDetailVO detail(String key) {
        List<WaybillFlat> flats = waybillMapper.selectFlat(null, null, null, null, key, null);
        if (flats.isEmpty()) {
            throw new BizException(404, "运单不存在");
        }
        WaybillFlat f = flats.get(0);
        checkPermission(f);
        return toDetail(f);
    }

    /** 规划路径：地图页画「应该走的线」，与 track_point 的「实际走的线」对照 */
    public Map<String, Object> route(String key) {
        List<WaybillFlat> flats = waybillMapper.selectFlat(null, null, null, null, key, null);
        if (flats.isEmpty()) {
            throw new BizException(404, "运单不存在");
        }
        WaybillFlat f = flats.get(0);
        checkPermission(f);
        return routeService.detail(waybillMapper.selectById(f.getId()));
    }

    /* ==================== 写操作：下单 / 取消 ==================== */

    /**
     * 下单。
     *
     * 三件事必须由服务端定，不能听客户端的：
     *   1) 运单号——按天取号，撞号就明确报错，不静默改成重复单；
     *   2) 运费——基础费与单价都从 sys_config / service_item 现取，客户端传的 fee 直接忽略；
     *   3) 宠物归属——只能给自己的宠物下单，否则改个 petId 就能把别人的猫发走。
     */
    @Transactional(rollbackFor = Exception.class)
    public WaybillCreateVO create(WaybillCreateRequest req) {
        LoginUser me = UserContext.required();
        if (!"OWNER".equals(me.getRole())) {
            throw new BizException(403, "只有客户端账号可以下单");
        }
        PetProfile pet = petProfileMapper.selectById(req.getPetId());
        if (pet == null || !me.getId().equals(pet.getOwnerId())) {
            throw new BizException(403, "宠物档案不存在，或不属于当前账号");
        }

        List<ServiceItem> chosen = matchServices(req.getServices());
        BigDecimal baseFee = feeConfig().getOrDefault("fee.base", new BigDecimal("158"));
        BigDecimal fee = baseFee
                .add(extraFee(req.getDistanceTotal()))
                .add(chosen.stream().map(ServiceItem::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add));

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime estimate = resolveEstimate(req.getEstimateTime(), req.getDistanceTotal(), now);

        Waybill w = new Waybill();
        w.setWaybillNo(nextWaybillNo(now));
        w.setOwnerId(me.getId());
        w.setPetId(pet.getId());
        w.setStatus(WaybillStatus.PENDING_PICKUP);
        w.setFromCity(req.getFrom().getCity());
        w.setFromDetail(req.getFrom().getDetail());
        w.setFromContact(req.getFrom().getContact());
        w.setFromPhone(req.getFrom().getPhone());
        w.setToCity(req.getTo().getCity());
        w.setToDetail(req.getTo().getDetail());
        w.setToContact(req.getTo().getContact());
        w.setToPhone(req.getTo().getPhone());
        w.setFee(fee);
        w.setBaseFee(baseFee);
        w.setDistanceTotal(req.getDistanceTotal() == null ? 0 : Math.max(0, req.getDistanceTotal()));
        w.setDistanceDone(0);
        w.setProgress(0);
        w.setEstimateTime(estimate);
        w.setRemark(buildRemark(req));
        w.setCreatedAt(now);
        try {
            waybillMapper.insert(w);
        } catch (DuplicateKeyException e) {
            // 并发下单时后到的那一单会撞 uk_waybill_no，重试交给用户，比悄悄生成重单好
            throw new BizException("运单号生成冲突，请重新提交");
        }

        for (ServiceItem s : chosen) {
            WaybillServiceItem item = new WaybillServiceItem();
            item.setWaybillId(w.getId());
            item.setServiceCode(s.getCode());
            item.setServiceName(s.getName());
            item.setPrice(s.getPrice());
            waybillServiceMapper.insert(item);
        }

        addEvent(w.getId(), "CREATE", "提交订单",
                "运费 ¥" + fee.setScale(2, RoundingMode.HALF_UP) + (chosen.isEmpty() ? "" : "，含 " + chosen.size() + " 项增值服务"),
                now, me.getId());

        WaybillCreateVO vo = new WaybillCreateVO();
        vo.setId(w.getId());
        vo.setWaybillNo(w.getWaybillNo());
        vo.setStatus(w.getStatus());
        vo.setStatusText(statusText(w.getStatus()));
        vo.setFee(fee);
        vo.setEstimateTime(estimate);
        vo.setEtaMinutes(Duration.between(now, estimate).toMinutes());
        log.info("下单成功: waybillNo={}, ownerId={}, petId={}, fee={}", w.getWaybillNo(), me.getId(), pet.getId(), fee);
        return vo;
    }

    /**
     * 取消运单：只有「待揽收」能取消。
     * 已经揽收的单要取消得走客服的异常件流程（退款、宠物中途安置都不是一句 DELETE 能收场的），
     * 所以这里直接按状态机挡住，而不是给个万能取消。
     */
    @Transactional(rollbackFor = Exception.class)
    public void cancel(WaybillCancelRequest req) {
        LoginUser me = UserContext.required();
        Waybill w = findByKey(req.getId());
        if ("OWNER".equals(me.getRole()) && !me.getId().equals(w.getOwnerId())) {
            throw new BizException(403, "无权取消该运单");
        }
        if ("DRIVER".equals(me.getRole())) {
            throw new BizException(403, "司机不能取消运单，请联系客服处理");
        }
        if (!WaybillStatus.canTransit(w.getStatus(), WaybillStatus.CANCELLED)) {
            // 流转表说不能取消，就不必再写一遍「哪些状态能取消」——
            // 以后加状态只改 WaybillStatus 一处，这里自动跟着变
            throw new BizException(WaybillStatus.rejectMessage(w.getStatus(), "取消"));
        }

        LocalDateTime now = LocalDateTime.now();
        String reason = (req.getReason() == null || req.getReason().isBlank())
                ? "用户主动取消" : req.getReason().trim();

        Waybill patch = new Waybill();
        patch.setId(w.getId());
        patch.setStatus(WaybillStatus.CANCELLED);
        patch.setCancelTime(now);
        patch.setCancelReason(reason);
        waybillMapper.updateById(patch);

        addEvent(w.getId(), "CANCEL", "运单已取消", reason, now, me.getId());
        log.info("运单取消: waybillNo={}, operator={}", w.getWaybillNo(), me.getId());
    }

    /* ==================== 查询内部实现 ==================== */

    private void checkPermission(WaybillFlat f) {
        LoginUser me = UserContext.required();
        if ("OWNER".equals(me.getRole()) && !me.getId().equals(f.getOwnerId())) {
            throw new BizException(403, "无权查看该运单");
        }
        if ("DRIVER".equals(me.getRole()) && !me.getId().equals(f.getDriverId())) {
            throw new BizException(403, "该运单未派给你");
        }
    }

    /** 按运单号或数字 id 找单，写操作共用 */
    private Waybill findByKey(String key) {
        if (key == null || key.isBlank()) {
            throw new BizException("请指定运单");
        }
        Waybill w = null;
        if (key.matches("\\d+")) {
            w = waybillMapper.selectById(Long.valueOf(key));
        }
        if (w == null) {
            w = waybillMapper.selectOne(Wrappers.<Waybill>lambdaQuery()
                    .eq(Waybill::getWaybillNo, key));
        }
        if (w == null) {
            throw new BizException(404, "运单不存在");
        }
        return w;
    }

    private String statusText(String status) {
        // 文案收在 WaybillStatus 里，别在这儿维护第二份
        return WaybillStatus.text(status);
    }

    /* ==================== 费用与时间计算 ==================== */

    /** 读 sys_config 的 fee.* 参数；库读不到就退回代码默认值，不让下单流程因为少一条配置挂掉 */
    private Map<String, BigDecimal> feeConfig() {
        Map<String, BigDecimal> m = new HashMap<>();
        List<SysConfig> rows = sysConfigMapper.selectList(
                Wrappers.<SysConfig>lambdaQuery().likeRight(SysConfig::getCfgKey, "fee."));
        for (SysConfig c : rows) {
            try {
                m.put(c.getCfgKey(), new BigDecimal(c.getCfgValue()));
            } catch (NumberFormatException ignored) {
                // 配了非数字就跳过，避免一条脏配置把下单打挂
            }
        }
        m.putIfAbsent("fee.base", new BigDecimal("158"));
        m.putIfAbsent("fee.per_km", new BigDecimal("0.6"));
        return m;
    }

    /** 超出基础里程的部分按公里单价加收 */
    private BigDecimal extraFee(Integer distanceMeters) {
        if (distanceMeters == null || distanceMeters <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal km = BigDecimal.valueOf(distanceMeters)
                .divide(BigDecimal.valueOf(1000), 2, RoundingMode.HALF_UP);
        BigDecimal beyond = km.subtract(BigDecimal.valueOf(BASIC_INCLUDED_KM));
        if (beyond.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return beyond.multiply(feeConfig().get("fee.per_km")).setScale(2, RoundingMode.HALF_UP);
    }

    /** 服务名或服务代码都能匹配；库里没上架的直接拒绝，避免下单页与后台价目表不同步时算错钱 */
    private List<ServiceItem> matchServices(List<String> wanted) {
        if (wanted == null || wanted.isEmpty()) {
            return Collections.emptyList();
        }
        List<ServiceItem> all = serviceItemMapper.selectList(
                Wrappers.<ServiceItem>lambdaQuery()
                        .eq(ServiceItem::getEnabled, true)
                        .orderByAsc(ServiceItem::getSortNo));
        Map<String, ServiceItem> byName = new HashMap<>();
        Map<String, ServiceItem> byCode = new HashMap<>();
        for (ServiceItem s : all) {
            byName.put(s.getName(), s);
            byCode.put(s.getCode(), s);
        }
        List<ServiceItem> picked = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String raw : wanted) {
            String key = raw == null ? "" : raw.trim();
            ServiceItem hit = byCode.get(key) != null ? byCode.get(key) : byName.get(key);
            if (hit == null) {
                throw new BizException("增值服务「" + key + "」不存在或已下架");
            }
            if (seen.add(hit.getCode())) {
                picked.add(hit);
            }
        }
        return picked;
    }

    /**
     * 送达时间：
     *   能解析成 datetime 就用客户给的时间点；
     *   解析不出（多半是「今天 14:00-16:00」这种时段标签）就按里程估算，
     *   原始标签留在 remark 里，客服仍能看到客户选的哪个时段。
     */
    private LocalDateTime resolveEstimate(String raw, Integer distanceMeters, LocalDateTime now) {
        if (raw != null && !raw.isBlank()) {
            String text = raw.trim();
            for (DateTimeFormatter f : DATETIME_PATTERNS) {
                try {
                    return LocalDateTime.parse(text, f);
                } catch (DateTimeParseException ignored) {
                    // 换下一种写法继续试
                }
            }
        }
        int distance = distanceMeters == null ? 0 : Math.max(0, distanceMeters);
        int minutes = HANDLING_MIN + (distance <= 0 ? 60 : (int) Math.ceil(distance / (double) AVG_SPEED_M_PER_MIN));
        return now.plusMinutes(minutes);
    }

    /** 时段标签与用户备注都写进 remark，运单详情页的「备注」一栏能直接看到 */
    private String buildRemark(WaybillCreateRequest req) {
        List<String> parts = new ArrayList<>();
        String slot = req.getEstimateTime();
        if (slot != null && !slot.isBlank() && !isDateTime(slot.trim())) {
            parts.add("期望时段：" + slot.trim());
        }
        if (req.getRemark() != null && !req.getRemark().isBlank()) {
            parts.add(req.getRemark().trim());
        }
        String text = String.join("；", parts);
        if (text.length() > 255) {
            text = text.substring(0, 255);
        }
        return text.isEmpty() ? null : text;
    }

    private boolean isDateTime(String text) {
        for (DateTimeFormatter f : DATETIME_PATTERNS) {
            try {
                LocalDateTime.parse(text, f);
                return true;
            } catch (DateTimeParseException ignored) {
                // 继续试
            }
        }
        return false;
    }

    /** 运单号：PT + 下单日期 + 4 位日内序号，如 PT202611290001 */
    private String nextWaybillNo(LocalDateTime now) {
        String prefix = "PT" + now.format(DAY_SEQ);
        Waybill last = waybillMapper.selectOne(Wrappers.<Waybill>lambdaQuery()
                .likeRight(Waybill::getWaybillNo, prefix)
                .orderByDesc(Waybill::getWaybillNo)
                .last("LIMIT 1"));
        int seq = 1;
        if (last != null) {
            String tail = last.getWaybillNo().substring(prefix.length());
            try {
                seq = Integer.parseInt(tail) + 1;
            } catch (NumberFormatException ignored) {
                // 历史脏数据（如 PT20261026A001）就当没取过号
            }
        }
        return prefix + String.format("%04d", seq);
    }

    /** 事件流水：统一交给 WaybillEventWriter，sort_no 口径只维护一处 */
    private void addEvent(Long waybillId, String type, String title, String desc,
                          LocalDateTime time, Long operatorId) {
        eventWriter.add(waybillId, type, title, desc, time, operatorId);
    }

    /* ==================== VO 组装 ==================== */

    private WaybillListItemVO toListItem(WaybillFlat f) {
        WaybillListItemVO vo = new WaybillListItemVO();
        vo.setId(f.getId());
        vo.setWaybillNo(f.getWaybillNo());
        vo.setStatus(f.getStatus());
        vo.setStatusText(statusText(f.getStatus()));
        vo.setFrom(f.getFromCity());
        vo.setTo(f.getToCity());
        vo.setFromDetail(f.getFromDetail());
        vo.setToDetail(f.getToDetail());
        vo.setCreatedAt(f.getCreatedAt());
        vo.setEstimateTime(f.getEstimateTime());
        vo.setFee(f.getFee());
        vo.setProgress(f.getProgress());

        WaybillListItemVO.Pet pet = new WaybillListItemVO.Pet();
        pet.setName(f.getPetName());
        pet.setBreed(f.getPetBreed());
        pet.setSpecies(f.getPetSpecies());
        pet.setWeight(f.getPetWeight());
        pet.setColor(f.getPetColor());
        vo.setPet(pet);

        WaybillListItemVO.Distance distance = new WaybillListItemVO.Distance();
        int total = f.getDistanceTotal() == null ? 0 : f.getDistanceTotal();
        int done = f.getDistanceDone() == null ? 0 : f.getDistanceDone();
        distance.setTotal(total);
        distance.setDone(done);
        distance.setRemain(Math.max(0, total - done));
        vo.setDistance(distance);

        // 没有采样记录就留 null，不要兜成 0：0℃ 是个合法读数，
        // 用 0 表示「没数据」会让已完成/未开始监测的单看起来像舱内结冰，前端也分不清两种情形。
        WaybillListItemVO.Env env = new WaybillListItemVO.Env();
        env.setTemp(f.getTemperature());
        env.setHumidity(f.getHumidity());
        env.setShock(f.getShock());
        env.setOxygen(f.getOxygen());
        vo.setEnv(env);
        return vo;
    }

    private WaybillDetailVO toDetail(WaybillFlat f) {
        WaybillDetailVO vo = new WaybillDetailVO();
        vo.setId(f.getId());
        vo.setWaybillNo(f.getWaybillNo());
        vo.setStatus(f.getStatus());
        vo.setStatusText(statusText(f.getStatus()));
        vo.setPetId(f.getPetId());
        vo.setCreatedAt(f.getCreatedAt());
        vo.setPickupTime(f.getPickupTime());
        vo.setEstimateTime(f.getEstimateTime());
        vo.setDeliveredTime(f.getDeliveredTime());
        vo.setHandoverTime(f.getHandoverTime());
        // 交付与签收是两个主体：司机只做交付，签收只有客户本人能做。
        // 前端不再自己按状态猜按钮，由后端给出「你能做什么」，避免又出现司机端显示「签收」。
        LoginUser me = UserContext.required();
        boolean active = WaybillStatus.ARRIVED.equals(f.getStatus()) || WaybillStatus.IN_TRANSIT.equals(f.getStatus());
        boolean driverSelf = "DRIVER".equals(me.getRole()) && me.getId().equals(f.getDriverId());
        boolean ownerSelf = "OWNER".equals(me.getRole()) && me.getId().equals(f.getOwnerId());
        // 交付只在「已到站」之后可点：没到站就交付，站点会等一张不存在的货
        vo.setCanHandover(WaybillStatus.ARRIVED.equals(f.getStatus()) && driverSelf && f.getHandoverTime() == null);
        // 签收仅限货主本人：司机交付、客户签收，客服管理员都不代签
        vo.setCanSign(active && ownerSelf);
        vo.setFee(f.getFee());
        vo.setProgress(f.getProgress());

        WaybillDetailVO.Pet pet = new WaybillDetailVO.Pet();
        pet.setName(f.getPetName());
        pet.setBreed(f.getPetBreed());
        pet.setSpecies(f.getPetSpecies());
        pet.setWeight(f.getPetWeight());
        pet.setColor(f.getPetColor());
        vo.setPet(pet);

        vo.setFrom(addr(f.getFromCity(), f.getFromDetail(), f.getFromContact(), f.getFromPhone()));
        vo.setTo(addr(f.getToCity(), f.getToDetail(), f.getToContact(), f.getToPhone()));

        // 车辆信息：车牌、车型、温区都挂在司机账号上。
        // 没有单独建 vehicle 表是有意的 —— 一辆车固定由一个司机开，
        // 建表只会多一次 join 而换不来查询能力；真要「一人多车 / 一车多人」再拆表。
        WaybillDetailVO.Vehicle vehicle = new WaybillDetailVO.Vehicle();
        boolean assigned = f.getDriverId() != null;
        vehicle.setPlateNo(assigned ? f.getPlateNo() : "待分配");
        vehicle.setDriver(assigned ? f.getDriverName() : "待分配");
        vehicle.setPhone(assigned ? maskPhone(f.getDriverPhone()) : "");
        vehicle.setModel(assigned && f.getVehicleModel() != null ? f.getVehicleModel() : "待分配");
        vehicle.setTempControl(assigned && f.getTempControl() != null ? f.getTempControl() : "待分配");
        vo.setVehicle(vehicle);

        WaybillDetailVO.Distance distance = new WaybillDetailVO.Distance();
        int total = f.getDistanceTotal() == null ? 0 : f.getDistanceTotal();
        int done = f.getDistanceDone() == null ? 0 : f.getDistanceDone();
        distance.setTotal(total);
        distance.setDone(done);
        distance.setRemain(Math.max(0, total - done));
        vo.setDistance(distance);

        // 同列表：无采样留 null，由前端渲染「已停止监测」或「--」
        WaybillDetailVO.Env env = new WaybillDetailVO.Env();
        env.setTemp(f.getTemperature());
        env.setHumidity(f.getHumidity());
        env.setShock(f.getShock());
        env.setOxygen(f.getOxygen());
        vo.setEnv(env);

        List<WaybillServiceItem> services = waybillServiceMapper.selectList(
                Wrappers.<WaybillServiceItem>lambdaQuery()
                        .eq(WaybillServiceItem::getWaybillId, f.getId())
                        // 按下单时的勾选顺序展示，避免每次刷新服务项顺序乱跳
                        .orderByAsc(WaybillServiceItem::getId));
        vo.setServices(services.stream().map(WaybillServiceItem::getServiceName).collect(Collectors.toList()));

        // 轨迹点：既给地图 polyline，也给当前速度与进度下标。
        // 模拟坐标（source=MOCK）不画进 polyline —— 它是个固定占位点，
        // 画上去就会出现「车从天津瞬间跳到北京」的折线，看起来像轨迹数据坏了。
        List<TrackPoint> points = trackPointMapper.selectList(
                Wrappers.<TrackPoint>lambdaQuery()
                        .eq(TrackPoint::getWaybillId, f.getId())
                        .orderByAsc(TrackPoint::getSeq));
        List<double[]> route = new ArrayList<>();
        TrackPoint lastReal = null;
        TrackPoint lastAny = null;
        LocalDateTime degradedSince = null;
        for (TrackPoint p : points) {
            lastAny = p;
            if ("MOCK".equals(p.getSource())) {
                if (degradedSince == null) {
                    degradedSince = p.getReportedAt();
                }
                continue;
            }
            degradedSince = null;
            lastReal = p;
            route.add(new double[]{p.getLng().doubleValue(), p.getLat().doubleValue()});
        }
        vo.setRoute(route);
        vo.setCurrentIndex(lastReal == null ? 0 : lastReal.getSeq());
        vo.setSpeed(lastReal == null ? 0 : (lastReal.getSpeed() == null ? 0 : lastReal.getSpeed()));
        boolean degraded = lastAny != null && "MOCK".equals(lastAny.getSource());
        vo.setPositionDegraded(degraded);
        vo.setPositionSource(lastReal == null ? null : lastReal.getSource());
        vo.setPositionTime(lastReal == null ? null : lastReal.getReportedAt());
        // 降级的起点：最后一次真实点之后的第一条模拟点；
        // 一条真实点上报后自动清零（上面的 degradedSince = null）
        vo.setDegradedSince(degraded ? degradedSince : null);

        vo.setTimeline(buildTimeline(f.getId()));
        return vo;
    }

    private WaybillDetailVO.Addr addr(String city, String detail, String contact, String phone) {
        WaybillDetailVO.Addr a = new WaybillDetailVO.Addr();
        a.setCity(city);
        a.setDetail(detail);
        a.setContact(contact);
        a.setPhone(maskPhone(phone));
        return a;
    }

    /** 时间线：已完成的事件标 done，最后一条标 active（对应页面上的高亮节点） */
    private List<WaybillDetailVO.Timeline> buildTimeline(Long waybillId) {
        List<WaybillEvent> events = waybillEventMapper.selectList(
                Wrappers.<WaybillEvent>lambdaQuery()
                        .eq(WaybillEvent::getWaybillId, waybillId)
                        .orderByAsc(WaybillEvent::getSortNo));
        if (events.isEmpty()) {
            return Collections.emptyList();
        }
        List<WaybillDetailVO.Timeline> list = new ArrayList<>();
        for (int i = 0; i < events.size(); i++) {
            WaybillEvent e = events.get(i);
            WaybillDetailVO.Timeline t = new WaybillDetailVO.Timeline();
            t.setTitle(e.getTitle());
            t.setTime(e.getEventTime());
            t.setDesc(e.getDescription());
            t.setDone(true);
            t.setActive(i == events.size() - 1);
            list.add(t);
        }
        return list;
    }

    /** 手机号脱敏：138****6688，与前端展示口径一致 */
    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return phone == null ? "" : phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
