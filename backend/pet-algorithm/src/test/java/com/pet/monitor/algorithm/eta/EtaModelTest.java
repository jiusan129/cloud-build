package com.pet.monitor.algorithm.eta;

import com.pet.monitor.algorithm.filter.KalmanFilter1D;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EtaModelTest {

    /** 与演示运单 PT202610260001 同量级：剩 46km，已走 90.6km，均速 91km/h */
    private EtaInput sampleInput() {
        List<Double> speeds = Arrays.asList(88.0, 95.0, 90.0, 91.0, 93.0, 89.0, 92.0);
        return new EtaInput(46.0, 90.6, 91.0, 162.0, speeds);
    }

    @Test
    @DisplayName("三个模型都能给出分钟级预测，且量级合理")
    void allModelsShouldProduceReasonableEta() {
        EtaInput in = sampleInput();
        EtaResult linear = new LinearEtaModel().predict(in);
        EtaResult history = new HistoryEtaModel().predict(in);
        EtaResult kalman = new KalmanEtaModel().predict(in);

        // 46km / 91km/h ≈ 30 分钟
        assertTrue(linear.getRemainMin() > 25 && linear.getRemainMin() < 35,
                "线性外推应在 30 分钟附近，实际=" + linear.getRemainMin());
        // 162 分钟 × (46 / 136.6) ≈ 55 分钟
        assertTrue(history.getRemainMin() > 45 && history.getRemainMin() < 65,
                "历史均值应在 55 分钟附近，实际=" + history.getRemainMin());
        assertTrue(kalman.getRemainMin() > 25 && kalman.getRemainMin() < 35,
                "卡尔曼应在 30 分钟附近，实际=" + kalman.getRemainMin());
    }

    @Test
    @DisplayName("融合结果落在基模型的取值区间内，权重可外部注入")
    void fusionShouldStayInsideRange() {
        EtaInput in = sampleInput();
        List<EtaResult> base = Arrays.asList(
                new LinearEtaModel().predict(in),
                new HistoryEtaModel().predict(in),
                new KalmanEtaModel().predict(in));
        EtaResult fused = new FusionEtaModel().fuse(base);

        double min = base.stream().mapToDouble(EtaResult::getRemainMin).min().orElse(0);
        double max = base.stream().mapToDouble(EtaResult::getRemainMin).max().orElse(0);
        assertTrue(fused.getRemainMin() >= min - 1e-6 && fused.getRemainMin() <= max + 1e-6,
                "融合值必须落在 min/max 之间");
        assertEquals("fusion", fused.getModelKey());
    }

    @Test
    @DisplayName("停车导致的 0 速不会把 ETA 算成无穷大")
    void zeroSpeedShouldNotExplode() {
        EtaInput in = new EtaInput(46.0, 90.6, 0.0, 162.0, Arrays.asList(0.0, 0.0, 0.0));
        EtaResult r = new KalmanEtaModel().predict(in);
        assertTrue(r.getRemainMin() < 200, "应回退到车速下限，实际=" + r.getRemainMin());
    }

    @Test
    @DisplayName("拥堵低速不再被抬高到 20km/h：10km/h 时就该按 10 算")
    void jamSpeedShouldNotBeRaised() {
        // 46km 按 10km/h 走是 276 分钟；旧实现把速度抬到 20，算成 138 分钟，误差一倍
        EtaInput in = new EtaInput(46.0, 90.6, 10.0, 162.0, Arrays.asList(12.0, 9.0, 10.0));
        EtaResult linear = new LinearEtaModel().predict(in);
        EtaResult kalman = new KalmanEtaModel().predict(in);
        assertTrue(linear.getRemainMin() > 250 && linear.getRemainMin() < 300,
                "线性应约 276 分钟，实际=" + linear.getRemainMin());
        // 卡尔曼在 9~12km/h 的观测上收敛到约 11km/h（滤波本身有惯性），
        // 对应 245 分钟左右；关键是它已远大于旧实现按 20km/h 算出的 138 分钟
        assertTrue(kalman.getRemainMin() > 220 && kalman.getRemainMin() < 300,
                "卡尔曼应在 245 分钟附近（不再被抬到 20km/h），实际=" + kalman.getRemainMin());
    }

    @Test
    @DisplayName("无测量（全程 0 速）按巡航速度估，不算成几小时")
    void noMeasurementShouldUseCruiseSpeed() {
        EtaInput in = new EtaInput(100.0, 36.0, 0.0, 162.0, Arrays.asList(0.0, 0.0));
        EtaResult r = new LinearEtaModel().predict(in);
        // 100km / 30km/h ≈ 200 分钟
        assertTrue(r.getRemainMin() > 190 && r.getRemainMin() < 210,
                "应按假定巡航速度 30km/h 估，实际=" + r.getRemainMin());
    }

    @Test
    @DisplayName("卡尔曼滤波把带噪测速收敛到真值附近")
    void kalmanShouldConverge() {
        double v = KalmanFilter1D.filter(Arrays.asList(70.0, 120.0, 85.0, 100.0, 88.0, 95.0, 90.0, 92.0), 3.0, 25.0);
        assertTrue(Math.abs(v - 90.0) < 8.0, "滤波后应接近 90km/h，实际=" + v);
    }
}
