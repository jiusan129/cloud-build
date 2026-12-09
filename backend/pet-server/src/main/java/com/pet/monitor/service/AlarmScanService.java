package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.algorithm.eta.EtaResult;
import com.pet.monitor.algorithm.geo.Haversine;
import com.pet.monitor.algorithm.geo.Polyline;
import com.pet.monitor.domain.dto.WaybillFlat;
import com.pet.monitor.domain.entity.AlarmRecord;
import com.pet.monitor.domain.entity.AlarmRule;
import com.pet.monitor.domain.entity.EnvSample;
import com.pet.monitor.domain.entity.Message;
import com.pet.monitor.domain.entity.PetProfile;
import com.pet.monitor.domain.entity.TrackPoint;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.domain.entity.WaybillRoute;
import com.pet.monitor.mapper.AlarmRecordMapper;
import com.pet.monitor.mapper.AlarmRuleMapper;
import com.pet.monitor.mapper.EnvSampleMapper;
import com.pet.monitor.mapper.MessageMapper;
import com.pet.monitor.mapper.PetProfileMapper;
import com.pet.monitor.mapper.TrackPointMapper;
import com.pet.monitor.mapper.WaybillMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 告警规则扫描器。
 *
 * 设计上分两层：
 *   规则参数来自 alarm_rule（阈值、持续窗口、级别），判定逻辑写在代码里；
 *   触发时把「当时的表达式与阈值」快照进 alarm_record，
 *   这样管理员事后改阈值，历史告警仍然能解释当时为什么报。
 *
 * 冷却（cooldown）是必须的：3 分钟一采意味着同一异常会连续命中很多次，
 * 没有冷却期的话一次超温能刷出上百条告警，工单池直接废掉。
 *
 * OFF_ROUTE 依赖 waybill_route 规划路径：拿「起点到终点的直线」当基线，
 * 跨城高速的弯道天然偏离几十公里，判出来全是误报。现在路径由 RouteService
 * 按「起点—途经城市—终点」生成，偏离判定才有意义（见 scanOffRoute）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AlarmScanService {

    private static final Map<String, String> TITLES = Map.of(
            "TEMP_HIGH", "舱内温度持续高于阈值",
            "TEMP_WARN", "舱内温度接近上限",
            "SHOCK", "检测到剧烈颠簸",
            "STILL", "车辆长时间静止",
            "OFF_ROUTE", "车辆偏离规划路线",
            "TIMEOUT", "预计送达时间超时");

    private final WaybillMapper waybillMapper;
    private final TrackPointMapper trackPointMapper;
    private final EnvSampleMapper envSampleMapper;
    private final AlarmRecordMapper alarmRecordMapper;
    private final AlarmRuleMapper alarmRuleMapper;
    private final MessageMapper messageMapper;
    private final PetProfileMapper petProfileMapper;
    private final SysConfigService config;
    private final EtaService etaService;
    private final WxSubscribeService wxPush;
    private final RouteService routeService;

    /** @return 本轮新产生的告警条数 */
    @Transactional
    public int scan() {
        LocalDateTime now = LocalDateTime.now();
        // 只扫「运输中」：到站（ARRIVED）的车已经停在目的地，静止、偏航、超时
        // 这几条路上规则对着一个停着的车跑只会产假告警；到站后的责任在司机现场交接
        List<Waybill> running = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getStatus, WaybillStatus.IN_TRANSIT));
        if (running.isEmpty()) {
            return 0;
        }
        Map<String, AlarmRule> rules = loadRules();
        if (rules.isEmpty()) {
            log.debug("没有启用的告警规则，跳过扫描");
            return 0;
        }

        int raised = 0;
        for (Waybill w : running) {
            try {
                raised += scanTemperature(w, rules, now);
                raised += scanShock(w, rules, now);
                raised += scanStill(w, rules, now);
                raised += scanOffRoute(w, rules, now);
                raised += scanTimeout(w, rules, now);
            } catch (Exception e) {
                log.warn("运单 {} 告警扫描失败：{}", w.getWaybillNo(), e.getMessage());
            }
        }
        if (raised > 0) {
            log.info("告警扫描：新增 {} 条", raised);
        }
        return raised;
    }

    private Map<String, AlarmRule> loadRules() {
        Map<String, AlarmRule> m = new HashMap<>();
        for (AlarmRule r : alarmRuleMapper.selectList(Wrappers.<AlarmRule>lambdaQuery()
                .eq(AlarmRule::getEnabled, true))) {
            m.put(r.getCode(), r);
        }
        return m;
    }

    /* ------------------------------ 温度 ------------------------------ */

    private int scanTemperature(Waybill w, Map<String, AlarmRule> rules, LocalDateTime now) {
        AlarmRule high = rules.get("TEMP_HIGH");
        AlarmRule warn = rules.get("TEMP_WARN");
        if (high == null) {
            return 0;
        }
        int windowSec = high.getDurationSec() == null ? 1800 : high.getDurationSec();
        List<EnvSample> win = envSampleMapper.selectList(Wrappers.<EnvSample>lambdaQuery()
                .eq(EnvSample::getWaybillId, w.getId())
                .ge(EnvSample::getSampledAt, now.minusSeconds(windowSec))
                .orderByAsc(EnvSample::getSampledAt));
        // 窗口里至少要 3 个点，"持续超标"才有统计意义；刚发车的单不参与
        if (win.size() < 3) {
            return 0;
        }

        double max = high.getThresholdValue() == null ? 28.0 : high.getThresholdValue().doubleValue();
        // 「持续超标」按占比判定，而不是 allMatch。
        // 原来要求窗口内每个点都 > 28℃：温度在 28℃ 上下抖动时（28.1、27.9、28.0…）一条都不满足；
        // 而 TEMP_WARN 又把 > 上限的点排除掉了 —— 两个分支同时不成立，整段抖动期一条告警都不出。
        // 改成「窗口内超标点占比 ≥ 80%」既符合「持续」的语义，也留出了传感器噪声的余量。
        long over = win.stream()
                .filter(s -> s.getTemperature() != null && s.getTemperature().doubleValue() > max)
                .count();
        double overRatio = over * 1.0 / win.size();
        double needRatio = config.doubleVal("alarm.temp_high_ratio", 0.8);
        if (overRatio < needRatio) {
            return scanTempWarn(w, warn, win, max, overRatio, now);
        }
        if (cooling(w.getId(), "TEMP_HIGH", now)) {
            return 0;
        }

        double peak = win.stream()
                .map(EnvSample::getTemperature)
                .filter(java.util.Objects::nonNull)
                .mapToDouble(java.math.BigDecimal::doubleValue)
                .max().orElse(max);
        long minutes = Math.max(1, Duration.between(win.get(0).getSampledAt(),
                win.get(win.size() - 1).getSampledAt()).toMinutes());
        String desc = String.format("运单 %s（%s）近 %d 分钟 %d 个采样点中有 %d 个高于 %.0f℃（占比 %.0f%%），"
                        + "最高达 %.1f℃，已构成持续超标，请及时联系承运方。",
                w.getWaybillNo(), petName(w), minutes, win.size(), over, max, overRatio * 100, peak);
        return raise(w, high, desc, String.format("%.1f℃", peak), now);
    }

    private int scanTempWarn(Waybill w, AlarmRule warn, List<EnvSample> win, double highMax,
                             double overRatio, LocalDateTime now) {
        if (warn == null) {
            return 0;
        }
        EnvSample latest = win.get(win.size() - 1);
        if (latest.getTemperature() == null) {
            return 0;
        }
        double t = latest.getTemperature().doubleValue();
        double warnMax = warn.getThresholdValue() == null ? 26.0 : warn.getThresholdValue().doubleValue();
        // 只要超过预警线就报；不再因为「已越过上限」而让位给 TEMP_HIGH ——
        // 走到这里说明占比没达到持续超标的标准，此时不报就等于彻底漏报（原来的灰区）。
        if (t <= warnMax) {
            return 0;
        }
        if (cooling(w.getId(), "TEMP_WARN", now)) {
            return 0;
        }
        String desc = t > highMax
                ? String.format("运单 %s（%s）舱内温度 %.1f℃，已越过上限 %.0f℃，但窗口内超标点仅占 %.0f%%"
                                + "（未达持续标准），先按预警上报，请留意后续走势。",
                        w.getWaybillNo(), petName(w), t, highMax, overRatio * 100)
                : String.format("运单 %s（%s）舱内温度 %.1f℃，已超过预警值 %.0f℃，"
                                + "距上限 %.0f℃ 还剩 %.1f℃。",
                        w.getWaybillNo(), petName(w), t, warnMax, highMax, highMax - t);
        return raise(w, warn, desc, String.format("%.1f℃", t), now);
    }

    /* ------------------------------ 震动 ------------------------------ */

    private int scanShock(Waybill w, Map<String, AlarmRule> rules, LocalDateTime now) {
        AlarmRule rule = rules.get("SHOCK");
        if (rule == null) {
            return 0;
        }
        double threshold = rule.getThresholdValue() == null ? 3.0 : rule.getThresholdValue().doubleValue();
        List<EnvSample> recent = envSampleMapper.selectList(Wrappers.<EnvSample>lambdaQuery()
                .eq(EnvSample::getWaybillId, w.getId())
                .ge(EnvSample::getSampledAt, now.minusMinutes(30))
                .orderByDesc(EnvSample::getSampledAt)
                .last("LIMIT 20"));
        EnvSample hit = null;
        for (EnvSample s : recent) {
            if (s.getShock() != null && s.getShock().doubleValue() > threshold) {
                hit = s;
                break;
            }
        }
        if (hit == null || cooling(w.getId(), "SHOCK", now)) {
            return 0;
        }
        String desc = String.format("运单 %s（%s）在 %s 检测到震动峰值 %.1fg，超过 %.1fg 阈值，"
                        + "可能因路面颠簸或急刹导致。",
                w.getWaybillNo(), petName(w),
                hit.getSampledAt().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")),
                hit.getShock().doubleValue(), threshold);
        return raise(w, rule, desc, String.format("%.1fg", hit.getShock().doubleValue()), now);
    }

    /* ------------------------------ 静止 ------------------------------ */

    private int scanStill(Waybill w, Map<String, AlarmRule> rules, LocalDateTime now) {
        AlarmRule rule = rules.get("STILL");
        if (rule == null) {
            return 0;
        }
        int windowMin = config.intVal("alarm.still_duration_min", 30);
        // 定位降级期间（MOCK 点）不判静止：模拟坐标本来就是固定值，
        // 「连续 30 分钟位移为 0」只能说明定位没开，不能说明车停了
        List<TrackPoint> pts = trackPointMapper.selectList(Wrappers.<TrackPoint>lambdaQuery()
                .eq(TrackPoint::getWaybillId, w.getId())
                .ne(TrackPoint::getSource, "MOCK")
                .ge(TrackPoint::getReportedAt, now.minusMinutes(windowMin))
                .orderByAsc(TrackPoint::getSeq));
        if (pts.size() < 3) {
            return 0;
        }
        TrackPoint first = pts.get(0);
        TrackPoint last = pts.get(pts.size() - 1);
        double span = Duration.between(first.getReportedAt(), last.getReportedAt()).toMinutes();
        // 时间跨度不够就不判：刚到服务区 5 分钟不叫「长时间静止」
        if (span < windowMin * 0.8) {
            return 0;
        }
        double moved = Haversine.distanceMeters(first.getLat().doubleValue(), first.getLng().doubleValue(),
                last.getLat().doubleValue(), last.getLng().doubleValue());
        if (moved > 200) {
            return 0;
        }
        if (cooling(w.getId(), "STILL", now)) {
            return 0;
        }
        String desc = String.format("运单 %s（%s）已连续 %.0f 分钟位移不足 200 米，"
                        + "当前位置附近。服务区正常休息也会触发，需人工甄别。",
                w.getWaybillNo(), petName(w), span);
        return raise(w, rule, desc, String.format("静止 %.0f 分钟", span), now);
    }

    /* ------------------------------ 偏离路线 ------------------------------ */

    /**
     * 偏离规划路线。
     *
     * 判定口径：最近 duration_sec 秒内 ≥80% 的轨迹点离规划折线超过阈值，
     * 并且最后一个点仍然偏离，才报。三个条件缺一不可：
     *   - 只看最新点：隧道、高架下的 GPS 单点漂移会立刻误报；
     *   - 只看占比不看最新点：车已经绕回路线了还在报，属于滞后；
     *   - 不设最小点数：窗口里只有 1 个点时「占比 100%」没有统计意义。
     */
    private int scanOffRoute(Waybill w, Map<String, AlarmRule> rules, LocalDateTime now) {
        AlarmRule rule = rules.get("OFF_ROUTE");
        if (rule == null) {
            return 0;
        }
        // 没有规划路径就不判：宁可不报，也不要拿直线当基线制造误报
        List<WaybillRoute> route = routeService.ensure(w);
        if (route.size() < 2) {
            return 0;
        }
        double[][] path = new double[route.size()][2];
        for (int i = 0; i < route.size(); i++) {
            path[i][0] = route.get(i).getLat().doubleValue();
            path[i][1] = route.get(i).getLng().doubleValue();
        }

        int winSec = rule.getDurationSec() == null ? 300 : rule.getDurationSec();
        // 偏离判定只用真实点：把模拟坐标算进来，车会被判成「在北京偏离京津线 100 公里」
        List<TrackPoint> pts = trackPointMapper.selectList(Wrappers.<TrackPoint>lambdaQuery()
                .eq(TrackPoint::getWaybillId, w.getId())
                .ne(TrackPoint::getSource, "MOCK")
                .ge(TrackPoint::getReportedAt, now.minusSeconds(winSec))
                .orderByAsc(TrackPoint::getSeq));
        if (pts.size() < 2) {
            return 0;
        }

        double limitM = config.doubleVal("alarm.off_route_km", 1.0) * 1000;
        int off = 0;
        for (TrackPoint p : pts) {
            double d = Polyline.distanceToPathMeters(
                    p.getLat().doubleValue(), p.getLng().doubleValue(), path);
            if (d > limitM) {
                off++;
            }
        }
        TrackPoint last = pts.get(pts.size() - 1);
        double lastDist = Polyline.distanceToPathMeters(
                last.getLat().doubleValue(), last.getLng().doubleValue(), path);
        if (off * 1.0 / pts.size() < 0.8 || lastDist <= limitM) {
            return 0;
        }
        if (cooling(w.getId(), "OFF_ROUTE", now)) {
            return 0;
        }

        long minutes = Math.max(1,
                Duration.between(pts.get(0).getReportedAt(), last.getReportedAt()).toMinutes());
        String desc = String.format("运单 %s（%s）近 %d 分钟持续偏离规划路线，当前距路线约 %.1f 公里，"
                        + "最近途经点 %s，请核实司机是否绕行或走错路线。",
                w.getWaybillNo(), petName(w), minutes, lastDist / 1000,
                routeService.nearestName(path, route,
                        last.getLat().doubleValue(), last.getLng().doubleValue()));
        return raise(w, rule, desc, String.format("偏离 %.1f km", lastDist / 1000), now);
    }

    /* ------------------------------ 超时 ------------------------------ */

    private int scanTimeout(Waybill w, Map<String, AlarmRule> rules, LocalDateTime now) {
        AlarmRule rule = rules.get("TIMEOUT");
        if (rule == null || w.getEstimateTime() == null) {
            return 0;
        }
        List<TrackPoint> pts = trackPointMapper.selectList(Wrappers.<TrackPoint>lambdaQuery()
                .eq(TrackPoint::getWaybillId, w.getId())
                .ne(TrackPoint::getSource, "MOCK")
                .orderByAsc(TrackPoint::getSeq));
        if (pts.size() < 3) {
            return 0;
        }

        // 只填预测模型真正用到的四个字段，省掉一次 join 全表的 selectFlat
        WaybillFlat flat = new WaybillFlat();
        flat.setDistanceTotal(w.getDistanceTotal());
        flat.setDistanceDone(w.getDistanceDone());
        flat.setEstimateTime(w.getEstimateTime());
        flat.setPickupTime(w.getPickupTime());

        EtaResult fusion = etaService.fusionOf(etaService.predict(flat, pts));
        long remainMin = Math.round(fusion.getRemainMin());
        LocalDateTime eta = now.plusMinutes(remainMin);
        int tolerance = rule.getThresholdValue() == null ? 10 : rule.getThresholdValue().intValue();

        if (!eta.isAfter(w.getEstimateTime().plusMinutes(tolerance)) || cooling(w.getId(), "TIMEOUT", now)) {
            return 0;
        }
        long late = Duration.between(w.getEstimateTime(), eta).toMinutes();
        String desc = String.format("运单 %s（%s）按融合模型预测将于 %s 到达，"
                        + "比承诺时间 %s 晚约 %d 分钟。",
                w.getWaybillNo(), petName(w),
                eta.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")),
                w.getEstimateTime().format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm")),
                late);
        return raise(w, rule, desc, String.format("晚 %d 分钟", late), now);
    }

    /* ------------------------------ 落库 ------------------------------ */

    private boolean cooling(Long waybillId, String ruleCode, LocalDateTime now) {
        int minutes = config.intVal("alarm.cooldown_min", 30);
        Long c = alarmRecordMapper.selectCount(Wrappers.<AlarmRecord>lambdaQuery()
                .eq(AlarmRecord::getWaybillId, waybillId)
                .eq(AlarmRecord::getRuleCode, ruleCode)
                .ge(AlarmRecord::getAlarmTime, now.minusMinutes(minutes)));
        return c != null && c > 0;
    }

    private int raise(Waybill w, AlarmRule rule, String desc, String actual, LocalDateTime now) {
        String title = TITLES.getOrDefault(rule.getCode(), rule.getName());

        AlarmRecord a = new AlarmRecord();
        a.setWaybillId(w.getId());
        a.setRuleCode(rule.getCode());
        a.setLevel(rule.getLevel());
        a.setTitle(title);
        a.setDescription(desc);
        a.setRuleExpression(rule.getExpression());
        a.setThresholdValue(rule.getThresholdValue());
        a.setActualValue(actual);
        a.setAlarmTime(now);
        a.setHandled(false);
        alarmRecordMapper.insert(a);

        // 告警同时给货主发一条站内消息：消息是告警的入口，不是另一份数据
        Message m = new Message();
        m.setUserId(w.getOwnerId());
        m.setMsgType("ALARM");
        m.setTitle(title);
        m.setContent(desc);
        m.setIsRead(false);
        m.setLinkPage("/pages/alarm/detail/detail");
        m.setLinkId(String.valueOf(a.getId()));
        m.setCreatedAt(now);
        messageMapper.insert(m);

        // 站内消息已落库，再尝试一次微信订阅推送：
        // 没配模板 / 没额度 / 伪 openid 都会被内部拦下，这里不需要判断
        wxPush.pushAlarmAsync(new WxSubscribeService.AlarmPush(
                w.getOwnerId(), w.getWaybillNo(), rule.getCode(), title, actual, a.getId()));

        log.info("告警 #{} [{}] {}：{}", a.getId(), rule.getCode(), w.getWaybillNo(), desc);
        return 1;
    }

    private String petName(Waybill w) {
        if (w.getPetId() == null) {
            return "宠物";
        }
        PetProfile p = petProfileMapper.selectById(w.getPetId());
        return p == null || p.getName() == null ? "宠物" : p.getName();
    }
}
