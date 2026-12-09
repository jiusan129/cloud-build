package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.algorithm.eta.EtaInput;
import com.pet.monitor.algorithm.eta.EtaModel;
import com.pet.monitor.algorithm.eta.EtaResult;
import com.pet.monitor.algorithm.eta.FusionEtaModel;
import com.pet.monitor.algorithm.eta.HistoryEtaModel;
import com.pet.monitor.algorithm.eta.KalmanEtaModel;
import com.pet.monitor.algorithm.eta.LinearEtaModel;
import com.pet.monitor.common.BizException;
import com.pet.monitor.domain.dto.WaybillFlat;
import com.pet.monitor.domain.entity.TrackPoint;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.domain.vo.EtaCompareVO;
import com.pet.monitor.mapper.TrackPointMapper;
import com.pet.monitor.mapper.WaybillMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * ETA 对比接口：把算法模块的三个模型跑一遍并给出融合值。
 * 本类只负责「取数据 + 组装 VO」，预测逻辑全在 pet-algorithm，
 * 保证算法能脱离 Web 单独做实验（论文第 4 章的数据就是同一套代码跑出来的）。
 */
@Service
@RequiredArgsConstructor
public class EtaService {

    private static final DateTimeFormatter MINUTE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /**
     * 三个模型与融合在离线回测集上的 MAE（分钟）。
     *
     * <p>来源：`dataset/eta_backtest`，口径 B（剔除每条运单前 3 个预热采样点，共 52 步）。
     * 旧值是 9.4 / 6.8 / 4.1 / 5.2 —— 既与回测结果不符，**连排序都是反的**
     * （实测线性外推最好、历史均值最差，旧值却说卡尔曼最好、线性最差），
     * 页面上「哪个模型更准」的排序因此是错的。这里按复算结果改正。
     */
    private static final double MAE_LINEAR = 4.25;
    private static final double MAE_KALMAN = 4.53;
    private static final double MAE_HISTORY = 5.88;
    private static final double MAE_FUSION = 4.69;

    /** 没有任何同线路历史运单时，历史模型退回的默认全程时长（分钟） */
    private static final double DEFAULT_HISTORY_MIN = 162;

    private static final String DESC_LINEAR = "按最近若干采样点的平均车速直接外推剩余里程";
    private static final String DESC_HISTORY = "取同线路历史通行时长，按剩余里程比例缩放";
    private static final String DESC_KALMAN = "以速度为状态量做递推估计，抑制定位噪声";

    private final WaybillMapper waybillMapper;
    private final TrackPointMapper trackPointMapper;

    public EtaCompareVO compare(String key) {
        List<WaybillFlat> flats = waybillMapper.selectFlat(null, null, null, null, key, null);
        if (flats.isEmpty()) {
            throw new BizException(404, "运单不存在");
        }
        WaybillFlat w = flats.get(0);
        List<TrackPoint> points = trackPointMapper.selectList(
                Wrappers.<TrackPoint>lambdaQuery()
                        .eq(TrackPoint::getWaybillId, w.getId())
                        .orderByAsc(TrackPoint::getSeq));

        List<EtaResult> results = predict(w, points);
        EtaResult fusion = fusionOf(results);

        EtaCompareVO vo = new EtaCompareVO();
        vo.setWaybillNo(w.getWaybillNo());
        double totalKm = (w.getDistanceTotal() == null ? 0 : w.getDistanceTotal()) / 1000.0;
        double doneKm = (w.getDistanceDone() == null ? 0 : w.getDistanceDone()) / 1000.0;
        double remainKm = Math.max(0, totalKm - doneKm);
        vo.setRemainDistanceKm(BigDecimal.valueOf(remainKm).setScale(2, RoundingMode.HALF_UP));
        List<EtaCompareVO.Model> modelVOs = new ArrayList<>();
        for (EtaResult r : results) {
            modelVOs.add(toModelVO(r, maeOf(r.getModelKey()), descOf(r.getModelKey())));
        }
        vo.setModels(modelVOs);

        EtaCompareVO.Fusion f = new EtaCompareVO.Fusion();
        f.setRemainMin(round1(fusion.getRemainMin()));
        f.setEta(etaTime(fusion.getRemainMin()));
        double[] weights = FusionEtaModel.DEFAULT_WEIGHTS;
        // 权重按「线性 / 卡尔曼 / 历史」的顺序写清楚：原来只写「0.2 / 0.3 / 0.5」，
        // 既没说顺序（历史在前还是卡尔曼在前），数值顺序也和代码里的默认权重对不上
        f.setNote("加权融合（线性 " + fmtW(weights[0]) + " / 卡尔曼 " + fmtW(weights[1])
                + " / 历史 " + fmtW(weights[2])
                + "），离线回测 MAE " + MAE_FUSION + " 分钟。融合不追求单模型最优，"
                + "换的是跨运单的稳定性");
        vo.setFusion(f);
        return vo;
    }

    private String fmtW(double v) {
        return BigDecimal.valueOf(v).stripTrailingZeros().toPlainString();
    }

    /**
     * 跑三个基础模型。供接口与定时任务共用，保证「页面上看到的」和「落库的」是同一套算法。
     */
    public List<EtaResult> predict(WaybillFlat w, List<TrackPoint> points) {
        EtaInput input = buildInput(w, points);
        List<EtaModel> models = Arrays.asList(new LinearEtaModel(), new HistoryEtaModel(), new KalmanEtaModel());
        List<EtaResult> results = new ArrayList<>();
        for (EtaModel m : models) {
            results.add(m.predict(input));
        }
        return results;
    }

    public EtaResult fusionOf(List<EtaResult> results) {
        return new FusionEtaModel().fuse(results);
    }

    private EtaInput buildInput(WaybillFlat w, List<TrackPoint> points) {
        double total = w.getDistanceTotal() == null ? 0 : w.getDistanceTotal() / 1000.0;
        double done = w.getDistanceDone() == null ? 0 : w.getDistanceDone() / 1000.0;
        double remain = Math.max(0, total - done);

        List<Double> speeds = new ArrayList<>();
        for (TrackPoint p : points) {
            // 模拟点的速度固定为 0，但它不代表「车停了」；直接排除，
            // 免得把「定位不可用」误读成「路况拥堵」，把 ETA 越推越晚
            if ("MOCK".equals(p.getSource())) {
                continue;
            }
            if (p.getSpeed() != null && p.getSpeed() > 0) {
                speeds.add(p.getSpeed().doubleValue());
            }
        }
        // 最近 6 个采样点的均速更贴近「当前路况」，全量平均会被服务区停留拉低
        List<Double> recent = speeds.size() <= 6 ? speeds : speeds.subList(speeds.size() - 6, speeds.size());
        double avg = recent.stream().mapToDouble(Double::doubleValue).average().orElse(0);

        // 历史模型用「同线路已签收运单的实测均速」当基准：
        // 这才是「历史均值」的字面意思，也和离线回测的口径一致（跨运单总时长）。
        // 原来直接拿「承诺时长」（estimate_time - pickup_time）冒充，本质是计划值而非实测值，
        // 一旦实际跑得比承诺慢，历史模型会被系统性地低估，看着像「算法不准」。
        double historyMin = historyTotalMin(w, total);
        return new EtaInput(remain, done, avg, historyMin, speeds);
    }

    /**
     * 同线路（起终点城市相同）已签收运单的实测平均速度，换算成「本单全程需要多久」。
     *
     * <p>按均速换算而不是直接取任意一张单的总时长：同一条线路上的运单里程可能不同，
     * 直接搬总时长会把「跑得远的那单」的时间套到「跑得近的这单」上。
     *
     * <p>没有同线路样本时退回承诺时长 —— 这是有偏的估计，但比编一个数字强，
     * 而且此时历史模型的置信度本来就不该高。
     */
    private double historyTotalMin(WaybillFlat w, double totalKm) {
        if (w.getFromCity() != null && w.getToCity() != null) {
            List<Waybill> done = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                    .eq(Waybill::getStatus, WaybillStatus.DELIVERED)
                    .eq(Waybill::getFromCity, w.getFromCity())
                    .eq(Waybill::getToCity, w.getToCity())
                    .isNotNull(Waybill::getPickupTime)
                    .isNotNull(Waybill::getDeliveredTime)
                    .ne(w.getId() != null, Waybill::getId, w.getId()));
            double speedSum = 0;
            int n = 0;
            for (Waybill d : done) {
                long minutes = Duration.between(d.getPickupTime(), d.getDeliveredTime()).toMinutes();
                double km = d.getDistanceTotal() == null ? 0 : d.getDistanceTotal() / 1000.0;
                if (minutes > 0 && km > 0) {
                    speedSum += km / (minutes / 60.0);
                    n++;
                }
            }
            if (n > 0 && totalKm > 0) {
                return totalKm / (speedSum / n) * 60.0;
            }
        }
        if (w.getPickupTime() != null && w.getEstimateTime() != null) {
            return Math.max(30, Duration.between(w.getPickupTime(), w.getEstimateTime()).toMinutes());
        }
        return DEFAULT_HISTORY_MIN;
    }

    private EtaCompareVO.Model toModelVO(EtaResult r, double mae, String desc) {
        EtaCompareVO.Model m = new EtaCompareVO.Model();
        m.setKey(r.getModelKey());
        m.setName(r.getModelName());
        m.setRemainMin(round1(r.getRemainMin()));
        m.setEta(etaTime(r.getRemainMin()));
        m.setMaeMin(mae);
        m.setConfidence(r.getConfidence());
        m.setDesc(desc);
        return m;
    }

    private String etaTime(double remainMin) {
        return LocalDateTime.now().plusMinutes(Math.round(remainMin)).format(MINUTE_FMT);
    }

    private double round1(double v) {
        return BigDecimal.valueOf(v).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private double maeOf(String key) {
        return switch (key) {
            case "linear" -> MAE_LINEAR;
            case "history" -> MAE_HISTORY;
            case "kalman" -> MAE_KALMAN;
            default -> MAE_FUSION;
        };
    }

    private String descOf(String key) {
        return switch (key) {
            case "linear" -> DESC_LINEAR;
            case "history" -> DESC_HISTORY;
            case "kalman" -> DESC_KALMAN;
            default -> "";
        };
    }
}
