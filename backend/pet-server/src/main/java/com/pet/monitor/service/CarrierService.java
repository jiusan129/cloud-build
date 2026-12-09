package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.algorithm.geo.Haversine;
import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.common.BizException;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.domain.dto.LocationReportRequest;
import com.pet.monitor.domain.entity.AlarmRecord;
import com.pet.monitor.domain.entity.PetProfile;
import com.pet.monitor.domain.entity.SysUser;
import com.pet.monitor.domain.entity.TrackPoint;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.mapper.AlarmRecordMapper;
import com.pet.monitor.mapper.PetProfileMapper;
import com.pet.monitor.mapper.SysUserMapper;
import com.pet.monitor.mapper.TrackPointMapper;
import com.pet.monitor.mapper.WaybillMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 司机端任务。
 *
 * 没有单独的 carrier_task 表：派单就是给 waybill.driver_id 赋值，
 * 接单/拒单记成 waybill_event，任务状态由运单状态派生。
 * 两张表各存一份状态迟早会打架，宁可少一张表。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CarrierService {

    private static final Pattern DISTRICT = Pattern.compile("^([^\\s]{2,8}?[区县])");

    /** 定位漂移判定用的速度上限（km/h）：干线货车跑不到更快，超过就当异常点丢弃 */
    private static final double MAX_SPEED_KMH = 200.0;

    /** 计里程的最小位移（米）：小于它的上报视为 GPS 抖动，记录坐标但不累计里程 */
    private static final double MIN_SEGMENT_METERS = 10.0;

    /** 心跳间隔上限（秒）：超过这个间隔说明人已离开，不把这段空白补记成在线 */
    private static final long HEARTBEAT_MAX_GAP_SEC = 300;

    private final WaybillMapper waybillMapper;
    private final PetProfileMapper petProfileMapper;
    private final TrackPointMapper trackPointMapper;
    private final WaybillEventWriter eventWriter;
    private final AlarmRecordMapper alarmRecordMapper;
    private final WxSubscribeService wxPush;
    private final SysUserMapper sysUserMapper;

    /** 任务列表 + 今日统计 */
    public Map<String, Object> tasks(String status) {
        LoginUser me = requireDriver();
        String tab = (status == null || status.isBlank() || "ALL".equalsIgnoreCase(status)) ? null : status;

        List<Waybill> bills = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getDriverId, me.getId())
                .in(Waybill::getStatus, WaybillStatus.PENDING_PICKUP, WaybillStatus.IN_TRANSIT, WaybillStatus.ARRIVED)
                .orderByAsc(Waybill::getEstimateTime));
        List<Map<String, Object>> list = new ArrayList<>();
        for (Waybill w : bills) {
            String taskStatus = switch (w.getStatus()) {
                case WaybillStatus.PENDING_PICKUP -> "PENDING";
                case WaybillStatus.ARRIVED -> WaybillStatus.ARRIVED;
                default -> "RUNNING";
            };
            // 待签收仍归在「进行中」页签下：单子还没结束，司机得能在同一个列表里找到它去签收，
            // 单独开一个页签反而会让「进行中」看起来像清空了
            String tabKey = WaybillStatus.ARRIVED.equals(taskStatus) ? "RUNNING" : taskStatus;
            if (tab != null && !tab.equals(tabKey)) {
                continue;
            }
            list.add(toTask(w, taskStatus));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("list", list);
        out.put("todayStats", todayStats(me.getId()));
        return out;
    }

    /**
     * 抢单池：还没派司机的待揽收运单。
     *
     * 管理员来不及派单时，司机可以自己认领。认领只写 driver_id，
     * 运单进入「我的任务 → 待接单」；真正转「运输中」还得再点一次接单 ——
     * 两步分开是因为司机会先看一眼地址和里程，再决定这一单走不走。
     */
    public Map<String, Object> pool() {
        LoginUser me = requireDriver();
        List<Waybill> bills = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getStatus, WaybillStatus.PENDING_PICKUP)
                .isNull(Waybill::getDriverId)
                .orderByAsc(Waybill::getCreatedAt));
        List<Map<String, Object>> list = new ArrayList<>();
        for (Waybill w : bills) {
            list.add(toTask(w, "POOL"));
        }
        long running = waybillMapper.selectCount(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getDriverId, me.getId())
                .in(Waybill::getStatus, WaybillStatus.IN_TRANSIT, WaybillStatus.ARRIVED));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("list", list);
        out.put("count", list.size());
        out.put("myRunning", running);
        return out;
    }

    /**
     * 抢单：把无主运单认领到自己名下。
     * 用「driver_id IS NULL」写进 where，两个司机同时点只有一个能成功，不需要加锁。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> grab(String waybillNo) {
        LoginUser me = requireDriver();
        Waybill w = waybillMapper.selectOne(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getWaybillNo, waybillNo));
        if (w == null) {
            throw new BizException(404, "运单不存在");
        }
        if (!WaybillStatus.PENDING_PICKUP.equals(w.getStatus())) {
            throw new BizException("该运单当前为「" + statusText(w.getStatus()) + "」，已不可认领");
        }
        if (w.getDriverId() != null) {
            throw new BizException("这单已经派给其他司机了");
        }
        int rows = waybillMapper.update(null, Wrappers.<Waybill>lambdaUpdate()
                .eq(Waybill::getId, w.getId())
                .eq(Waybill::getStatus, WaybillStatus.PENDING_PICKUP)
                .isNull(Waybill::getDriverId)
                .set(Waybill::getDriverId, me.getId()));
        if (rows == 0) {
            throw new BizException("手慢了，这单刚被其他司机领走");
        }
        addEvent(w.getId(), "ASSIGN", "司机认领",
                "司机 " + me.getNickname() + " 在抢单池自取任务", LocalDateTime.now(), me.getId());
        log.info("司机抢单: waybillNo={}, driverId={}", w.getWaybillNo(), me.getId());
        wxPush.pushOrderStatusAsync(w.getId(), "司机已认领，等待出发");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("waybillNo", w.getWaybillNo());
        out.put("status", "PENDING");
        out.put("statusText", "待接单");
        return out;
    }

    /**
     * 接单：待揽收 → 运输中。
     * 用带状态条件的 update 兜住"两个端同时点接单"，第二个会收到明确提示。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> pickup(String waybillNo) {
        LoginUser me = requireDriver();
        Waybill w = mustOwn(waybillNo, me.getId());
        if (!WaybillStatus.canTransit(w.getStatus(), WaybillStatus.IN_TRANSIT)) {
            throw new BizException("该运单当前为「" + statusText(w.getStatus()) + "」，无需接单");
        }
        LocalDateTime now = LocalDateTime.now();

        Waybill patch = new Waybill();
        patch.setStatus(WaybillStatus.IN_TRANSIT);
        patch.setPickupTime(now);
        int rows = waybillMapper.update(patch, Wrappers.<Waybill>lambdaUpdate()
                .eq(Waybill::getId, w.getId())
                .eq(Waybill::getStatus, WaybillStatus.PENDING_PICKUP));
        if (rows == 0) {
            throw new BizException("运单状态已被其他操作改变，请刷新后重试");
        }
        addEvent(w.getId(), "ACCEPT", "司机接单", "司机 " + me.getNickname() + " 已接单，前往揽收", now, me.getId());
        log.info("司机接单: waybillNo={}, driverId={}", w.getWaybillNo(), me.getId());
        wxPush.pushOrderStatusAsync(w.getId(), "运输中，司机已发车");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("waybillNo", w.getWaybillNo());
        out.put("accepted", true);
        return out;
    }

    /**
     * 到站交付：司机把宠物交到站点/客户手里，确认「我的运输任务已完成」。
     *
     * 这是**交付**，不是**签收**。签收只有客户本人能做，是对宠物状态的确认，
     * 司机既不是收货方也不该替客户签字，所以两个动作彻底分开：
     * - 司机：ARRIVED → 点「确认到站交付」→ 写 handover_time + DELIVER 事件，状态仍是 ARRIVED，
     *   等客户签收；再点一次会被告知已交付
     * - 客户本人：签收 → DELIVERED（见 SignService）
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> handover(String waybillNo) {
        LoginUser me = requireDriver();
        Waybill w = mustOwn(waybillNo, me.getId());
        if (WaybillStatus.DELIVERED.equals(w.getStatus())) {
            throw new BizException("该运单已完成签收，无需再交付");
        }
        // 只有真正跑满全程、系统已标记到站，才允许点交付；
        // 否则成了「还没到就点交付」，站点那边会等一张根本不存在的货
        if (!WaybillStatus.ARRIVED.equals(w.getStatus())) {
            throw new BizException("运单当前为「" + statusText(w.getStatus()) + "」，到站后才能确认交付");
        }
        if (w.getHandoverTime() != null) {
            throw new BizException("已确认交付，等待客户签收，请勿重复提交");
        }
        LocalDateTime now = LocalDateTime.now();

        Waybill patch = new Waybill();
        patch.setId(w.getId());
        patch.setHandoverTime(now);
        waybillMapper.updateById(patch);

        addEvent(w.getId(), "DELIVER", "司机已到站交付",
                "司机 " + me.getNickname() + " 已将宠物交付至" + w.getToCity() + "，等待客户签收",
                now, me.getId());
        log.info("到站交付: waybillNo={}, driverId={}", w.getWaybillNo(), me.getId());
        wxPush.pushOrderStatusAsync(w.getId(), "已到站交付，等待签收");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("waybillNo", w.getWaybillNo());
        out.put("handoverTime", now);
        out.put("handedOver", true);
        return out;
    }

    /**
     * 位置上报。
     * 累计里程用 Haversine 逐段累加（不用平面近似），并回写 waybill.distance_done 与 progress，
     * 这样详情页的进度条、列表页的剩余里程都跟着真实上报走，不再依赖 mock 里的固定百分比。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> reportLocation(LocationReportRequest req) {
        LoginUser me = requireDriver();
        Waybill w = mustOwn(req.getWaybillNo(), me.getId());
        if (WaybillStatus.ARRIVED.equals(w.getStatus())) {
            throw new BizException("运单已到站，等待交接签收，无需再上报位置");
        }
        if (!WaybillStatus.IN_TRANSIT.equals(w.getStatus())) {
            throw new BizException("运单未在运输中，无法上报位置");
        }

        // 坐标来源：显式 MOCK 才算模拟。没传按真实上报处理（老版本小程序不带这个字段）
        boolean mock = "MOCK".equalsIgnoreCase(req.getSource() == null ? "" : req.getSource().trim());

        TrackPoint lastAny = trackPointMapper.selectOne(Wrappers.<TrackPoint>lambdaQuery()
                .eq(TrackPoint::getWaybillId, w.getId())
                .orderByDesc(TrackPoint::getSeq)
                .last("LIMIT 1"));
        int nextSeq = lastAny == null ? 1 : lastAny.getSeq() + 1;

        // 里程与漂移判定只认「真实点」：上一次上报若是 MOCK，不能拿它当基线，
        // 否则从北京模拟点跳回天津真实位置会被判成「时速几万公里」，真实上报反而被拒
        TrackPoint base = lastAny;
        if (base != null && isMock(base)) {
            base = trackPointMapper.selectOne(Wrappers.<TrackPoint>lambdaQuery()
                    .eq(TrackPoint::getWaybillId, w.getId())
                    .ne(TrackPoint::getSource, "MOCK")
                    .orderByDesc(TrackPoint::getSeq)
                    .last("LIMIT 1"));
        }
        int mileage = base == null ? 0 : (base.getMileage() == null ? 0 : base.getMileage());
        LocalDateTime now = LocalDateTime.now();

        if (mock) {
            // 模拟点是「占位记录」，不是轨迹：入库留痕（谁在什么时候降级上报了），
            // 但不计里程、不推进度、不改 waybill 的任何字段 ——
            // 进度条、停留点、ETA 全部按最后一次真实定位继续算。
            TrackPoint p = new TrackPoint();
            p.setWaybillId(w.getId());
            p.setSeq(nextSeq);
            p.setLng(req.getLongitude());
            p.setLat(req.getLatitude());
            p.setSpeed(0);
            p.setMileage(mileage);
            p.setDirection(req.getDirection());
            p.setSource("MOCK");
            p.setReportedAt(now);
            trackPointMapper.insert(p);

            log.info("运单 {} 收到模拟坐标上报（定位不可用），已留痕但不计里程", w.getWaybillNo());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("waybillNo", w.getWaybillNo());
            out.put("seq", nextSeq);
            out.put("mileage", mileage);
            out.put("progress", w.getProgress());
            out.put("reportedAt", now);
            out.put("source", "MOCK");
            out.put("degraded", true);
            out.put("notice", "定位权限不可用，本次为模拟坐标：仅记录、不计里程，进度与告警仍按最后一次真实定位计算");
            return out;
        }

        if (base != null) {
            double seg = Haversine.distanceMeters(
                    base.getLat().doubleValue(), base.getLng().doubleValue(),
                    req.getLatitude().doubleValue(), req.getLongitude().doubleValue());
            // 漂移兜底：按「物理上不可能的速度」拦一道。
            // 不拦的话，一个错位的定位点能把累计里程一次顶到 20 万米、进度条直接跳 100%。
            long seconds = Math.max(1, Duration.between(base.getReportedAt(), now).getSeconds());
            double maxMeters = MAX_SPEED_KMH * 1000.0 / 3600.0 * seconds;
            if (seg > maxMeters) {
                // 提示语要能自查：只写「相距 0km，超出合理范围」，司机看到的是一个自相矛盾的句子
                // （0 公里怎么会超范围），运维也没法判断是漂移还是客户端算错了。
                // 这里把「距离 / 间隔 / 隐含时速」三个数都摆出来，一眼能看出是哪种情况。
                throw new BizException("定位点与上一次上报相距 " + humanDistance(seg)
                        + "，仅间隔 " + seconds + " 秒（隐含时速 " + Math.round(seg / seconds * 3.6)
                        + "km/h，超过 " + Math.round(MAX_SPEED_KMH) + "km/h 上限），"
                        + "疑似定位漂移，本次上报已忽略。请重新上报一次");
            }
            // 静止抖动死区：停车等灯、装卸时 GPS 会有几米级漂移，
            // 若逐点累加，车停一小时里程能凭空涨两三公里，进度条自己往上走。
            // 10 米以下的位移不计数（点仍然记录，停留点识别要用），
            // 这是最简单的一阶「轨迹平滑」，比上卡尔曼更适合上报点稀疏的场景。
            if (seg >= MIN_SEGMENT_METERS) {
                mileage += (int) Math.round(seg);
            }
        }

        TrackPoint p = new TrackPoint();
        p.setWaybillId(w.getId());
        p.setSeq(nextSeq);
        p.setLng(req.getLongitude());
        p.setLat(req.getLatitude());
        p.setSpeed(req.getSpeed() == null ? 0 : Math.max(0, req.getSpeed()));
        p.setMileage(mileage);
        p.setDirection(req.getDirection());
        p.setSource("REPORT");
        p.setReportedAt(now);
        trackPointMapper.insert(p);

        Waybill patch = new Waybill();
        patch.setId(w.getId());
        patch.setDistanceDone(mileage);
        int total = w.getDistanceTotal() == null ? 0 : w.getDistanceTotal();
        patch.setProgress(total <= 0 ? w.getProgress()
                : Math.min(100, new BigDecimal(mileage * 100.0 / total).setScale(0, RoundingMode.HALF_UP).intValue()));
        waybillMapper.updateById(patch);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("waybillNo", w.getWaybillNo());
        out.put("seq", nextSeq);
        out.put("mileage", mileage);
        out.put("progress", patch.getProgress());
        out.put("reportedAt", now);
        out.put("source", "REPORT");
        out.put("degraded", false);
        return out;
    }

    /** source 为 MOCK 的点不参与任何算法口径 */
    public static boolean isMock(TrackPoint p) {
        return p != null && "MOCK".equals(p.getSource());
    }

    /* ------------------------------ 内部 ------------------------------ */

    /** 距离的人话写法：不到 1 公里按米，避免出现「相距 0km」这种自相矛盾的提示 */
    private static String humanDistance(double meters) {
        if (meters < 1000) {
            return Math.round(meters) + " 米";
        }
        return new BigDecimal(meters / 1000).setScale(1, RoundingMode.HALF_UP) + " 公里";
    }

    private LoginUser requireDriver() {
        LoginUser me = UserContext.required();
        if (!"DRIVER".equals(me.getRole())) {
            throw new BizException(403, "仅司机账号可以操作承运任务");
        }
        return me;
    }

    private Waybill mustOwn(String waybillNo, Long driverId) {
        Waybill w = waybillMapper.selectOne(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getWaybillNo, waybillNo));
        if (w == null) {
            throw new BizException(404, "运单不存在");
        }
        if (!driverId.equals(w.getDriverId())) {
            throw new BizException(403, "该运单未派给你");
        }
        return w;
    }

    private Map<String, Object> toTask(Waybill w, String taskStatus) {
        PetProfile pet = petProfileMapper.selectById(w.getPetId());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", w.getId());
        m.put("waybillNo", w.getWaybillNo());
        m.put("petName", pet == null ? "—" : pet.getName());
        m.put("petBreed", pet == null ? "" : pet.getBreed());
        m.put("from", shortAddr(w.getFromCity(), w.getFromDetail()));
        m.put("to", shortAddr(w.getToCity(), w.getToDetail()));
        m.put("status", taskStatus);
        m.put("statusText", switch (taskStatus) {
            case "POOL" -> "待抢单";
            case "PENDING" -> "待接单";
            // 司机视角：到站后他要做的是「交付」而不是「签收」，
            // 已经点过交付的单只剩等客户签字，所以两个措辞必须分开
            case WaybillStatus.ARRIVED -> w.getHandoverTime() == null ? "待交付" : "已交付 · 待客户签收";
            default -> "进行中";
        });
        m.put("handoverTime", w.getHandoverTime());
        m.put("expectTime", w.getEstimateTime());
        m.put("fee", w.getFee());
        m.put("distanceKm", w.getDistanceTotal() == null ? 0 : Math.round(w.getDistanceTotal() / 1000.0));
        return m;
    }

    /** 「北京市」+「朝阳区望京 SOHO…」→「北京市朝阳区」：卡片一行放得下，又不丢是哪个区 */
    private String shortAddr(String city, String detail) {
        if (detail == null || detail.isBlank()) {
            return city;
        }
        Matcher m = DISTRICT.matcher(detail);
        return m.find() ? city + m.group(1) : city;
    }

    private Map<String, Object> todayStats(Long driverId) {
        LocalDateTime dayStart = LocalDate.now().atStartOfDay();
        List<Waybill> done = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getDriverId, driverId)
                .eq(Waybill::getStatus, WaybillStatus.DELIVERED)
                .ge(Waybill::getDeliveredTime, dayStart));
        BigDecimal revenue = done.stream()
                .map(w -> w.getFee() == null ? BigDecimal.ZERO : w.getFee())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long running = waybillMapper.selectCount(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getDriverId, driverId)
                .eq(Waybill::getStatus, WaybillStatus.IN_TRANSIT));
        long alarms = alarmRecordMapper.selectCount(Wrappers.<AlarmRecord>lambdaQuery()
                .eq(AlarmRecord::getHandlerId, driverId)
                .ge(AlarmRecord::getHandleTime, dayStart));

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("finished", done.size());
        stats.put("running", running);
        stats.put("revenue", revenue);
        stats.put("alarmHandled", alarms);
        return stats;
    }

    private String statusText(String status) {
        return WaybillStatus.text(status);
    }

    /**
     * 司机端在线心跳：App 在前台时每 60 秒上报一次。
     *
     * 服务端把「上一次心跳到现在」的间隔累加进当日在线秒数，只认 ≤5 分钟的间隔 ——
     * 司机把小程序切后台过夜，第二天打开时不会凭空多出几小时在线；
     * 跨天则从 0 重新计。这比原来「今天第一条运单事件到现在」的口径准得多：
     * 后者只要早上接过一单，晚上看还是十几个小时。
     */
    public Map<String, Object> heartbeat() {
        LoginUser me = requireDriver();
        SysUser u = sysUserMapper.selectById(me.getId());
        if (u == null) {
            throw new BizException(404, "账号不存在");
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();

        int base = 0;
        if (today.equals(u.getOnlineDate())) {
            base = u.getOnlineSeconds() == null ? 0 : u.getOnlineSeconds();
            if (u.getLastHeartbeatAt() != null) {
                long gap = Duration.between(u.getLastHeartbeatAt(), now).getSeconds();
                if (gap > 0 && gap <= HEARTBEAT_MAX_GAP_SEC) {
                    base += (int) gap;
                }
            }
        }
        sysUserMapper.update(null, Wrappers.<SysUser>lambdaUpdate()
                .eq(SysUser::getId, me.getId())
                .set(SysUser::getOnlineSeconds, base)
                .set(SysUser::getOnlineDate, today)
                .set(SysUser::getLastHeartbeatAt, now));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("onlineSeconds", base);
        out.put("onlineMinutes", base / 60);
        out.put("onlineHours", BigDecimal.valueOf(base)
                .divide(BigDecimal.valueOf(3600), 1, RoundingMode.HALF_UP));
        out.put("heartbeatAt", now);
        return out;
    }

    private void addEvent(Long waybillId, String type, String title, String desc,
                          LocalDateTime time, Long operatorId) {
        eventWriter.add(waybillId, type, title, desc, time, operatorId);
    }
}