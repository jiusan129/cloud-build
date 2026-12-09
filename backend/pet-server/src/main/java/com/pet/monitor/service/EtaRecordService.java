package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.algorithm.eta.EtaResult;
import com.pet.monitor.domain.dto.WaybillFlat;
import com.pet.monitor.domain.entity.EtaPrediction;
import com.pet.monitor.domain.entity.TrackPoint;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.mapper.EtaPredictionMapper;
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

/**
 * ETA 预测落表：让「预测」从接口里的即时计算变成可追溯的历史序列。
 *
 * 为什么必须落表：
 *   1) 论文第 4 章的误差对比需要「每次预测 vs 实际到达」，只在内存里算就永远拿不到 MAE；
 *   2) 货主看到的到达时间应该是稳定的，不能刷新一次变一次；
 *   3) 签收时用 backfillMae 回填误差，形成闭环，模型迭代才有依据。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EtaRecordService {

    /** 同一运单两次落表的间隔（分钟）：采样 3 分钟一次，预测也按同一节奏，避免把表写爆 */
    private static final int RECORD_INTERVAL_MIN = 3;

    private final WaybillMapper waybillMapper;
    private final TrackPointMapper trackPointMapper;
    private final EtaPredictionMapper etaPredictionMapper;
    private final EtaService etaService;

    @Transactional
    public int record() {
        LocalDateTime now = LocalDateTime.now();
        List<Waybill> running = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getStatus, WaybillStatus.IN_TRANSIT));
        int saved = 0;
        for (Waybill w : running) {
            try {
                saved += recordOne(w, now);
            } catch (Exception e) {
                log.warn("运单 {} ETA 落表失败：{}", w.getWaybillNo(), e.getMessage(), e);
            }
        }
        return saved;
    }

    private int recordOne(Waybill w, LocalDateTime now) {
        Long recent = etaPredictionMapper.selectCount(Wrappers.<EtaPrediction>lambdaQuery()
                .eq(EtaPrediction::getWaybillId, w.getId())
                .eq(EtaPrediction::getIsFusion, true)
                .ge(EtaPrediction::getPredictedAt, now.minusMinutes(RECORD_INTERVAL_MIN)));
        if (recent != null && recent > 0) {
            log.debug("运单 {} 3 分钟内已有融合预测，本轮跳过", w.getWaybillNo());
            return 0;
        }

        List<TrackPoint> points = trackPointMapper.selectList(Wrappers.<TrackPoint>lambdaQuery()
                .eq(TrackPoint::getWaybillId, w.getId())
                .orderByAsc(TrackPoint::getSeq));
        if (points.size() < 3) {
            log.debug("运单 {} 轨迹点不足（{} 个），暂不预测", w.getWaybillNo(), points.size());
            return 0;
        }

        WaybillFlat flat = new WaybillFlat();
        flat.setDistanceTotal(w.getDistanceTotal());
        flat.setDistanceDone(w.getDistanceDone());
        flat.setEstimateTime(w.getEstimateTime());
        flat.setPickupTime(w.getPickupTime());

        List<EtaResult> results = etaService.predict(flat, points);
        EtaResult fusion = etaService.fusionOf(results);

        double totalKm = w.getDistanceTotal() == null ? 0 : w.getDistanceTotal() / 1000.0;
        double doneKm = w.getDistanceDone() == null ? 0 : w.getDistanceDone() / 1000.0;
        double remainKm = Math.max(0, totalKm - doneKm);

        int saved = 0;
        for (EtaResult r : results) {
            saved += insert(w.getId(), r, remainKm, now, false);
        }
        saved += insert(w.getId(), fusion, remainKm, now, true);
        return saved;
    }

    private int insert(Long waybillId, EtaResult r, double remainKm, LocalDateTime now, boolean fusion) {
        EtaPrediction p = new EtaPrediction();
        p.setWaybillId(waybillId);
        p.setModelKey(r.getModelKey());
        p.setPredictedAt(now);
        p.setEtaTime(now.plusMinutes(Math.round(r.getRemainMin())));
        p.setRemainMin((int) Math.round(r.getRemainMin()));
        p.setRemainKm(BigDecimal.valueOf(remainKm).setScale(2, RoundingMode.HALF_UP));
        p.setConfidence(BigDecimal.valueOf(r.getConfidence()).setScale(2, RoundingMode.HALF_UP));
        p.setIsFusion(fusion);
        etaPredictionMapper.insert(p);
        return 1;
    }

    /**
     * 已签收运单回填预测误差。
     * 放在同一个任务里：签收与回填之间没有别的触发点，凭这个任务扫一遍最省事。
     */
    @Transactional
    public int backfill() {
        List<Waybill> done = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getStatus, WaybillStatus.DELIVERED)
                .isNotNull(Waybill::getDeliveredTime)
                .ge(Waybill::getDeliveredTime, LocalDateTime.now().minusDays(7)));
        int filled = 0;
        for (Waybill w : done) {
            filled += etaPredictionMapper.backfillMae(w.getId(), w.getDeliveredTime());
        }
        if (filled > 0) {
            log.info("ETA 误差回填：{} 条", filled);
        }
        return filled;
    }

    /** 供接口用：某单最近的融合预测（没有就跑一次即时预测） */
    public EtaPrediction latestFusion(Long waybillId) {
        return etaPredictionMapper.selectOne(Wrappers.<EtaPrediction>lambdaQuery()
                .eq(EtaPrediction::getWaybillId, waybillId)
                .eq(EtaPrediction::getIsFusion, true)
                .orderByDesc(EtaPrediction::getPredictedAt)
                .last("LIMIT 1"));
    }

    /** 朴素平均绝对误差：给论文实验章节取数用 */
    public double maeOf(Long waybillId) {
        List<EtaPrediction> rows = etaPredictionMapper.selectList(Wrappers.<EtaPrediction>lambdaQuery()
                .eq(EtaPrediction::getWaybillId, waybillId)
                .isNotNull(EtaPrediction::getMaeMin));
        if (rows.isEmpty()) {
            return 0;
        }
        return rows.stream()
                .mapToDouble(r -> r.getMaeMin().doubleValue())
                .average().orElse(0);
    }
}
