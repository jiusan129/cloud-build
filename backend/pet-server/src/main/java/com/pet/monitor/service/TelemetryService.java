package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.algorithm.geo.Haversine;
import com.pet.monitor.algorithm.geo.Polyline;
import com.pet.monitor.domain.entity.EnvSample;
import com.pet.monitor.domain.entity.TrackPoint;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.job.CityGeo;
import com.pet.monitor.mapper.EnvSampleMapper;
import com.pet.monitor.mapper.TrackPointMapper;
import com.pet.monitor.mapper.WaybillMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 车载终端遥测的仿真源。
 *
 * 毕设没有真实温控箱与 GPS 终端，这一层替代「MQTT 上报 → 入库」的接入层：
 * 每调用一次 tick()，给每个「运输中」运单补一个轨迹点 + 一条环境采样，
 * 时间戳就是当前时间，等价于终端按 3 分钟周期上报。
 *
 * 后面接真设备时，只要把 tick() 的实现换成 MQTT 消费者，
 * 下游的告警扫描 / 停留点识别 / ETA 落表全都不用改 —— 它们只认表里的数据。
 *
 * 温度不是随机数：按「目标温度 + 均值回归 + 噪声」走，
 * 目标温度由运单 ID 派生，保证同一单的曲线连续可解释，
 * 也让「持续超温」这种需要时间累积的规则真的能被触发。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TelemetryService {

    /** 采样周期（分钟）：与论文 3.1 节的「3 分钟一采」一致 */
    private static final double PERIOD_MIN = 3.0;

    /** 干线车速区间（km/h），随机取值让轨迹看起来不是匀速机器 */
    private static final int SPEED_MIN = 58;
    private static final int SPEED_MAX = 72;

    private final WaybillMapper waybillMapper;
    private final TrackPointMapper trackPointMapper;
    private final EnvSampleMapper envSampleMapper;
    private final SysConfigService config;
    private final RouteService routeService;
    private final WaybillEventWriter eventWriter;
    private final WxSubscribeService wxPush;

    /**
     * 到站后最多再留多少个静止点（含对应环境采样），默认 30 个。
     *
     * 车停着但终端不关机，真实世界里每分钟都会上报，库会无限变长；
     * 演示环境周期被压到几十秒，一晚上就能写出十几万行。
     * 静止点的用途只有两个 —— DBSCAN 停留点识别与静止告警，
     * 而告警扫描只扫 `IN_TRANSIT`，停留点只需要「一段够长的时间窗」，
     * 30 个点按 3 分钟采样就是 90 分钟，足够任何窗口用。
     * 到站后的责任转移给司机现场交接，不再靠遥测值判断异常。
     */
    private static final int ARRIVED_EXTRA_DEFAULT = 30;

    /**
     * 一轮采样：轨迹推进 + 环境采样。
     *
     * 到站（ARRIVED）的单也在扫描范围里：车虽然不动了，但终端还在上报，
     * 温湿度和静止点仍然是算法侧的输入。真正从「在途」变「待签收」这一步
     * 也是在这里完成的（见 markArrived）。
     *
     * @return 本轮产生轨迹点的运单数（到终点等签收的运单只采样、不推进）
     */
    @Transactional
    public int tick() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        List<Waybill> running = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                .in(Waybill::getStatus, WaybillStatus.IN_TRANSIT, WaybillStatus.ARRIVED));
        int moved = 0;
        for (Waybill w : running) {
            try {
                // 到站的单留够静止点后就不再上报：签收前的责任在司机手上，
                // 继续写只会让 track_point / env_sample 无限增长，对算法没有增量信息
                long staticPts = WaybillStatus.ARRIVED.equals(w.getStatus()) ? staticPoints(w) : 0;
                if (staticPts >= arrivedExtraLimit()) {
                    // 只在「刚好写满」这一轮打一条 info，后面每轮都是 debug，
                    // 否则到站的单会每个周期刷一行日志
                    if (staticPts == arrivedExtraLimit()) {
                        log.info("运单 {} 到站后静止点已达上限 {}，停止上报（待司机交付/客户签收）",
                                w.getWaybillNo(), arrivedExtraLimit());
                    } else {
                        log.debug("运单 {} 已停止上报，跳过本轮", w.getWaybillNo());
                    }
                    continue;
                }
                if (advance(w, now)) {
                    moved++;
                }
                sampleEnv(w, now);
            } catch (Exception e) {
                // 单个运单算错不该拖垮整轮：其余运单照常上报
                log.warn("运单 {} 遥测入库失败：{}", w.getWaybillNo(), e.getMessage());
            }
        }
        if (!running.isEmpty()) {
            log.debug("遥测 tick：在途/待签收 {} 单，推进 {} 单", running.size(), moved);
        }
        return moved;
    }

    /** 到站后静止点的上限：配置可调，演示时想看得久一点就调大 */
    private int arrivedExtraLimit() {
        return Math.max(1, config.intVal("telemetry.arrived_extra_points", ARRIVED_EXTRA_DEFAULT));
    }

    /**
     * 已经写了多少个「到站静止点」。
     *
     * 静止点的特征是「里程等于全程 + 速度为 0」，正好可以走 (waybill_id, mileage) 的条件计数，
     * 不用为了判断上限再存一个 arrived_at 字段 —— 到站时间本来就只在 ARRIVE 事件里。
     */
    private long staticPoints(Waybill w) {
        int total = w.getDistanceTotal() == null ? 0 : w.getDistanceTotal();
        if (total <= 0) {
            return 0;
        }
        return trackPointMapper.selectCount(Wrappers.<TrackPoint>lambdaQuery()
                .eq(TrackPoint::getWaybillId, w.getId())
                .eq(TrackPoint::getMileage, total)
                .eq(TrackPoint::getSpeed, 0));
    }

    /* ------------------------------ 轨迹推进 ------------------------------ */

    private boolean advance(Waybill w, LocalDateTime now) {
        TrackPoint last = trackPointMapper.selectOne(Wrappers.<TrackPoint>lambdaQuery()
                .eq(TrackPoint::getWaybillId, w.getId())
                .orderByDesc(TrackPoint::getSeq)
                .last("LIMIT 1"));

        int total = w.getDistanceTotal() == null ? 0 : w.getDistanceTotal();
        int done = last != null ? (last.getMileage() == null ? 0 : last.getMileage())
                : (w.getDistanceDone() == null ? 0 : w.getDistanceDone());

        // 到终点后不再推进，但仍然上报：车停着、终端没关，坐标不变、速度归零。
        // 这些「原地重复点」正是停留点识别（DBSCAN）与静止告警的输入，
        // 直接 return 会让到站的单在算法侧完全消失。
        if (total > 0 && done >= total) {
            // 本功能上线前就跑到 100% 的老单，状态还挂在「运输中」，这里补一次转换；
            // 新单在 persist() 里到达终点的那一刻就已经转好了，这里的判断不会命中
            if (WaybillStatus.IN_TRANSIT.equals(w.getStatus())) {
                markArrived(w, now);
            }
            if (last == null) {
                // 只有里程没有轨迹（历史数据不完整），没有坐标可复制，本轮不动
                return false;
            }
            // 到站后的落点以「规划路径终点」为准：早期用直线推进跑完的单，
            // 终点坐标会落在直线末端而不是路径终点，不吸附的话它会永远被判成「偏离路线」
            double endLat = last.getLat().doubleValue();
            double endLng = last.getLng().doubleValue();
            double[][] route = routeService.pathOf(w);
            if (route.length >= 2) {
                endLat = route[route.length - 1][0];
                endLng = route[route.length - 1][1];
            }
            TrackPoint p = new TrackPoint();
            p.setWaybillId(w.getId());
            p.setSeq(last.getSeq() + 1);
            // 静止时终端仍会有几米级的 GPS 漂移。坐标完全复制会让 DBSCAN 的簇半径算成 0，
            // 停留点看起来像「精度无限」的假数据，加一点漂移更接近真实车载终端的表现
            p.setLng(BigDecimal.valueOf(endLng).add(BigDecimal.valueOf(gauss(0.00004)))
                    .setScale(6, RoundingMode.HALF_UP));
            p.setLat(BigDecimal.valueOf(endLat).add(BigDecimal.valueOf(gauss(0.00004)))
                    .setScale(6, RoundingMode.HALF_UP));
            p.setSpeed(0);
            p.setMileage(done);
            p.setDirection(last.getDirection());
            p.setSource("SIM");
            p.setReportedAt(now);
            trackPointMapper.insert(p);
            return false;
        }

        int speed = ThreadLocalRandom.current().nextInt(SPEED_MIN, SPEED_MAX + 1);
        double stepM = speed / 60.0 * PERIOD_MIN * 1000;
        if (total > 0) {
            stepM = Math.min(stepM, total - done);
        }

        // 优先沿规划路径走：有 waybill_route 就按里程在折线上插值取点，
        // 车才会顺着「起点—途经城市—终点」开；否则直接飞过去，
        // OFF_ROUTE 判定会天天报「偏离路线几十公里」。
        double[][] path = routeService.pathOf(w);
        if (path.length >= 2 && total > 0) {
            double routeLen = Polyline.lengthMeters(path);
            int mileage = Math.min(total, done + (int) Math.round(stepM));
            // distance_total 是报价里程，路径实际长度按途经点会略有出入，
            // 用比例映射而不是直接拿米数比，保证起点和终点都对得上
            double[] pos = Polyline.pointAtMeters(path, routeLen * mileage / total);
            double prevLat = last != null ? last.getLat().doubleValue() : path[0][0];
            double prevLng = last != null ? last.getLng().doubleValue() : path[0][1];
            int direction = (int) Math.round(CityGeo.bearing(prevLat, prevLng, pos[0], pos[1])) % 360;
            persist(w, last, pos[0], pos[1], speed, mileage, direction, total, now);
            return true;
        }

        double[] to = CityGeo.of(w.getToCity());
        double[] from = CityGeo.of(w.getFromCity());

        double lat;
        double lng;
        double bearing;
        if (last != null) {
            lat = last.getLat().doubleValue();
            lng = last.getLng().doubleValue();
            if (to != null) {
                bearing = CityGeo.bearing(lat, lng, to[0], to[1]);
            } else {
                // 终点不在字典里：沿用上一段方位角，轨迹保持直线，不会原地打转
                bearing = last.getDirection() == null ? 90 : last.getDirection();
            }
        } else if (from != null) {
            lat = from[0];
            lng = from[1];
            bearing = to == null ? 90 : CityGeo.bearing(from[0], from[1], to[0], to[1]);
        } else {
            // 起终点都没坐标（自定义地址），没有地理基线可依，本轮只采样不画轨迹
            return false;
        }

        double[] next = CityGeo.destination(lat, lng, bearing, stepM);

        double seg = Haversine.distanceMeters(lat, lng, next[0], next[1]);
        int mileage = done + (int) Math.round(seg);
        persist(w, last, next[0], next[1], speed, mileage, (int) Math.round(bearing) % 360, total, now);
        return true;
    }

    /** 落一条轨迹点并回写运单进度：两种推进方式（沿路 / 直飞）共用 */
    private void persist(Waybill w, TrackPoint last, double lat, double lng,
                         int speed, int mileage, int direction, int total, LocalDateTime now) {
        TrackPoint p = new TrackPoint();
        p.setWaybillId(w.getId());
        p.setSeq(last == null ? 1 : last.getSeq() + 1);
        p.setLng(BigDecimal.valueOf(lng).setScale(6, RoundingMode.HALF_UP));
        p.setLat(BigDecimal.valueOf(lat).setScale(6, RoundingMode.HALF_UP));
        p.setSpeed(speed);
        p.setMileage(mileage);
        p.setDirection(direction);
        p.setSource("SIM");
        p.setReportedAt(now);
        trackPointMapper.insert(p);

        int progress = total > 0 ? (int) Math.min(100, Math.round(mileage * 100.0 / total)) : 0;
        waybillMapper.update(null, Wrappers.<Waybill>lambdaUpdate()
                .eq(Waybill::getId, w.getId())
                .set(Waybill::getDistanceDone, mileage)
                .set(Waybill::getProgress, progress));

        // 跑满里程当场转「待签收」：早先要等司机点签收，库里一直挂着「运输中 100%」，
        // 客户端看到的是「明明到了还说在运输」，ETA 也会继续往已到站的单上算。
        if (total > 0 && mileage >= total
                && WaybillStatus.canTransit(w.getStatus(), WaybillStatus.ARRIVED)) {
            markArrived(w, now);
        }
    }

    /**
     * 到站：运输中 → 待签收。
     *
     * 用带状态条件的 update，重复触发（并发 tick、人工补偿）只有一次能改到行，
     * 事件与推送都挂在「确实改到了」之后，不会出现同一单两条「车辆到站」。
     *
     * 没加 arrive_time 字段是有意的：到站时间就是这条 ARRIVE 事件的 event_time，
     * 时间线里能直接看到，为一个时间点再加一列并不划算。
     */
    private void markArrived(Waybill w, LocalDateTime now) {
        int rows = waybillMapper.update(null, Wrappers.<Waybill>lambdaUpdate()
                .eq(Waybill::getId, w.getId())
                .eq(Waybill::getStatus, WaybillStatus.IN_TRANSIT)
                .set(Waybill::getStatus, WaybillStatus.ARRIVED)
                .set(Waybill::getProgress, 100));
        if (rows == 0) {
            return;
        }
        eventWriter.add(w.getId(), "ARRIVE", "车辆到站",
                "车辆已抵达" + (w.getToCity() == null ? "目的地" : w.getToCity()) + "，等待司机确认交付",
                now, w.getDriverId());
        wxPush.pushOrderStatusAsync(w.getId(), "已到站，等待交付");
        log.info("运单 {} 已到站，等待司机交付与客户签收", w.getWaybillNo());
    }

    /* ------------------------------ 环境采样 ------------------------------ */

    private void sampleEnv(Waybill w, LocalDateTime now) {
        EnvSample last = envSampleMapper.selectOne(Wrappers.<EnvSample>lambdaQuery()
                .eq(EnvSample::getWaybillId, w.getId())
                .orderByDesc(EnvSample::getSampledAt)
                .last("LIMIT 1"));

        // 目标温度按运单轮转：一单持续超标（演示 CRITICAL）、一单擦着预警线（演示 WARNING）、
        // 一单常温（对照）。同一个库里三种情形都有，规则扫描才有比对的意义。
        double targetTemp = switch ((int) (w.getId() % 3)) {
            case 1 -> 29.0;
            case 2 -> 26.8;
            default -> 24.0;
        };
        double targetHumidity = 56.0 + (w.getId() % 4) * 2.5;

        double t = last == null || last.getTemperature() == null
                ? targetTemp - 1.5 : last.getTemperature().doubleValue();
        double h = last == null || last.getHumidity() == null
                ? targetHumidity - 3 : last.getHumidity().doubleValue();
        double o = last == null || last.getOxygen() == null
                ? 20.8 : last.getOxygen().doubleValue();

        // 一阶惯性逼近目标值 + 小噪声：曲线连续，不会出现相邻两点跳 5℃ 的假象
        t = clamp(t + 0.30 * (targetTemp - t) + gauss(0.13), 12.0, 36.0);
        h = clamp(h + 0.25 * (targetHumidity - h) + gauss(0.45), 30.0, 85.0);
        o = clamp(o + gauss(0.04), 20.2, 21.2);

        // 震动是脉冲事件：大部分时间只有路面微振，小概率出现一次急刹/坑洼
        double shock = ThreadLocalRandom.current().nextDouble() < 0.06
                ? 3.2 + ThreadLocalRandom.current().nextDouble() * 1.6
                : 0.15 + ThreadLocalRandom.current().nextDouble() * 0.55;

        EnvSample s = new EnvSample();
        s.setWaybillId(w.getId());
        s.setSampledAt(now);
        s.setTemperature(scale1(t));
        s.setHumidity(scale1(h));
        s.setShock(scale1(shock));
        s.setOxygen(scale1(o));
        envSampleMapper.insert(s);
    }

    private double gauss(double sigma) {
        return ThreadLocalRandom.current().nextGaussian() * sigma;
    }

    private double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private BigDecimal scale1(double v) {
        return BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP);
    }
}
