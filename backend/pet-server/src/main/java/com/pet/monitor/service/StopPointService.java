package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.algorithm.cluster.Dbscan;
import com.pet.monitor.algorithm.cluster.GeoCluster;
import com.pet.monitor.algorithm.geo.GeoPoint;
import com.pet.monitor.domain.entity.StopPoint;
import com.pet.monitor.domain.entity.TrackPoint;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.mapper.StopPointMapper;
import com.pet.monitor.mapper.TrackPointMapper;
import com.pet.monitor.mapper.WaybillMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * 停留点识别：把轨迹喂给 DBSCAN，簇就是「车停在那儿没动」。
 *
 * 三个参数都有物理含义，不是拍脑袋的魔数：
 *   ε=250m   略大于城市道路 GPS 漂移量级，避免同一停车点被拆成多个簇
 *   MinPts=3 少于 3 个点的簇不足以判定「停住」，可能只是信号抖动
 *   300s     短于 5 分钟的簇是等红灯/收费站，对业务没有解释价值
 *
 * 幂等策略：同一个运单、开始时间相差 10 分钟以内视为同一个停留点，
 * 否则每轮扫描都会把同一段停留再写一遍，表会无限膨胀。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StopPointService {

    private static final double EPSILON_M = 250.0;
    private static final int MIN_PTS = 3;
    private static final int MIN_DURATION_SEC = 300;
    /** 超过 2 小时算异常停留，正常服务区休息不会这么久 */
    private static final int ANOMALY_SEC = 7200;

    private final WaybillMapper waybillMapper;
    private final TrackPointMapper trackPointMapper;
    private final StopPointMapper stopPointMapper;

    /** @return 本轮新写入的停留点数 */
    @Transactional
    public int recognize() {
        List<Waybill> running = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getStatus, WaybillStatus.IN_TRANSIT));
        if (running.isEmpty()) {
            return 0;
        }
        int saved = 0;
        LocalDateTime now = LocalDateTime.now();
        for (Waybill w : running) {
            try {
                saved += recognizeOne(w, now);
            } catch (Exception e) {
                log.warn("运单 {} 停留点识别失败：{}", w.getWaybillNo(), e.getMessage());
            }
        }
        if (saved > 0) {
            log.info("停留点识别：新增 {} 个", saved);
        }
        return saved;
    }

    private int recognizeOne(Waybill w, LocalDateTime now) {
        // 只看最近 4 小时：再往前的轨迹已经判定过，重复喂进去纯属浪费
        // 只喂真实坐标：模拟点是固定占位坐标，重复上报会在 DBSCAN 里聚成一个
        // 「车在原地停了 3 小时」的假停留点，进而触发假异常告警。
        // 它连里程都不计，自然也不该成为停留点识别的输入。
        List<TrackPoint> pts = trackPointMapper.selectList(Wrappers.<TrackPoint>lambdaQuery()
                .eq(TrackPoint::getWaybillId, w.getId())
                .ne(TrackPoint::getSource, "MOCK")
                .ge(TrackPoint::getReportedAt, now.minusHours(4))
                .orderByAsc(TrackPoint::getSeq));
        if (pts.size() < MIN_PTS) {
            return 0;
        }

        List<GeoPoint> geo = new ArrayList<>(pts.size());
        for (TrackPoint p : pts) {
            geo.add(new GeoPoint(p.getSeq(), p.getLng().doubleValue(), p.getLat().doubleValue(),
                    p.getReportedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()));
        }

        int saved = 0;
        for (GeoCluster c : Dbscan.cluster(geo, EPSILON_M, MIN_PTS)) {
            if (c.durationSeconds() < MIN_DURATION_SEC) {
                continue;
            }
            LocalDateTime start = toTime(c.getStartMilli());
            LocalDateTime end = toTime(c.getEndMilli());

            // 与已有停留点按「时间区间重叠」判定，而不是「起点相距 10 分钟」：
            // 车在服务区停一小时，4 小时滑动窗口每轮都会把同一段聚出来，
            // 用起点距离判会让它每隔一会儿新增一条；按重叠判则是把同一条的 end_time 往前推。
            StopPoint exist = findOverlapping(w.getId(), start, end);
            if (exist != null) {
                if (!end.isAfter(exist.getEndTime())) {
                    continue;
                }
                StopPoint patch = new StopPoint();
                patch.setId(exist.getId());
                patch.setEndTime(end);
                patch.setDurationSec((int) java.time.Duration.between(exist.getStartTime(), end).toSeconds());
                patch.setPointCount(c.size());
                patch.setRadiusM(BigDecimal.valueOf(c.getRadiusM()).setScale(1, RoundingMode.HALF_UP));
                // 停留超过 2 小时后升级为异常，防止「本来就是长途休息」被当成正常
                boolean longStop = patch.getDurationSec() >= ANOMALY_SEC;
                patch.setStopType(longStop ? "ANOMALY" : "SERVICE_AREA");
                patch.setIsAnomaly(longStop);
                stopPointMapper.updateById(patch);
                saved++;
                continue;
            }

            StopPoint sp = new StopPoint();
            sp.setWaybillId(w.getId());
            sp.setStartTime(start);
            sp.setEndTime(end);
            sp.setDurationSec((int) c.durationSeconds());
            sp.setLng(BigDecimal.valueOf(c.getCenterLng()).setScale(6, RoundingMode.HALF_UP));
            sp.setLat(BigDecimal.valueOf(c.getCenterLat()).setScale(6, RoundingMode.HALF_UP));
            sp.setRadiusM(BigDecimal.valueOf(c.getRadiusM()).setScale(1, RoundingMode.HALF_UP));
            sp.setPointCount(c.size());
            boolean anomaly = c.durationSeconds() >= ANOMALY_SEC;
            sp.setStopType(anomaly ? "ANOMALY" : "SERVICE_AREA");
            sp.setIsAnomaly(anomaly);
            sp.setAlgorithm("DBSCAN");
            sp.setEpsilonM(BigDecimal.valueOf(EPSILON_M).setScale(1, RoundingMode.HALF_UP));
            sp.setMinPts(MIN_PTS);
            stopPointMapper.insert(sp);
            saved++;
        }
        return saved;
    }

    /** 与 [start, end] 有交集的停留点（同一运单最多一条，取最新） */
    private StopPoint findOverlapping(Long waybillId, LocalDateTime start, LocalDateTime end) {
        return stopPointMapper.selectOne(Wrappers.<StopPoint>lambdaQuery()
                .eq(StopPoint::getWaybillId, waybillId)
                .le(StopPoint::getStartTime, end)
                .ge(StopPoint::getEndTime, start)
                .orderByDesc(StopPoint::getId)
                .last("LIMIT 1"));
    }

    private LocalDateTime toTime(long epochMilli) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMilli), ZoneId.systemDefault());
    }
}
