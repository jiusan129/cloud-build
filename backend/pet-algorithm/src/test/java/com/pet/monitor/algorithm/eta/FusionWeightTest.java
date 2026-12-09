package com.pet.monitor.algorithm.eta;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 融合层的权重与边界。这几条对应的都是实打实踩过的坑：
 * 缺一个基模型时结果被当 0 拉低、权重顺序说不清、置信度写死。
 */
class FusionWeightTest {

    private EtaResult r(String key, double min, double conf) {
        return new EtaResult(key, key, min, conf);
    }

    private List<EtaResult> three() {
        return Arrays.asList(r("linear", 10, 0.72), r("kalman", 20, 0.89), r("history", 60, 0.81));
    }

    @Test
    @DisplayName("默认权重 0.2/0.5/0.3：线性10 卡尔曼20 历史60 → 27.8")
    void defaultWeights() {
        EtaResult f = new FusionEtaModel().fuse(three());
        // 0.2*10 + 0.5*20 + 0.3*60 = 2 + 10 + 18 = 30
        assertEquals(30.0, f.getRemainMin(), 1e-6);
        assertEquals("fusion", f.getModelKey());
    }

    @Test
    @DisplayName("外部注入权重：只给线性 → 结果等于线性")
    void externalWeights() {
        EtaResult f = new FusionEtaModel().fuse(three(), new double[]{1, 0, 0});
        assertEquals(10.0, f.getRemainMin(), 1e-6);
    }

    @Test
    @DisplayName("缺一个基模型时按剩余权重归一化，不被当成 0 拉低")
    void missingModelShouldNormalize() {
        // 只有线性(10)与历史(60)，权重 0.2/0.3 归一化后为 0.4/0.6 → 10*0.4+60*0.6 = 40
        List<EtaResult> two = Arrays.asList(r("linear", 10, 0.72), r("history", 60, 0.81));
        EtaResult f = new FusionEtaModel().fuse(two);
        assertEquals(40.0, f.getRemainMin(), 1e-6);
        // 旧实现会把卡尔曼当 0：0.2*10 + 0*20 + 0.3*60 = 20，低估一半
        assertTrue(f.getRemainMin() > 20, "不能把缺失模型算成 0 剩余分钟");
    }

    @Test
    @DisplayName("权重全为 0 或模型全不匹配时退化为等权，不返回 0")
    void allZeroWeightsShouldFallback() {
        EtaResult f = new FusionEtaModel().fuse(three(), new double[]{0, 0, 0});
        assertEquals(30.0, f.getRemainMin(), 1e-6, "等权平均 (10+20+60)/3 = 30");
    }

    @Test
    @DisplayName("融合置信度按权重加权，不再写死 0.87")
    void confidenceShouldBeWeighted() {
        EtaResult f = new FusionEtaModel().fuse(three());
        // 0.2*0.72 + 0.5*0.89 + 0.3*0.81 = 0.832
        assertEquals(0.832, f.getConfidence(), 1e-3);
    }

    @Test
    @DisplayName("逆误差加权：误差小的权重大，权重和为 1")
    void inverseErrorWeights() {
        double[] w = FusionEtaModel.inverseErrorWeights(4.25, 4.53, 5.88);
        assertEquals(1.0, w[0] + w[1] + w[2], 1e-9);
        assertTrue(w[0] > w[1] && w[1] > w[2],
                "线性误差最小应得最大权重，实际=" + Arrays.toString(w));
    }

    @Test
    @DisplayName("逆误差加权：某模型误差极大时权重趋近 0 但不为负")
    void inverseErrorWeightsExtreme() {
        double[] w = FusionEtaModel.inverseErrorWeights(1.0, 1.0, 1000.0);
        assertTrue(w[2] < 0.01, "误差 1000 分钟的模型权重应接近 0，实际=" + w[2]);
        assertTrue(w[2] >= 0, "权重不能为负");
        assertEquals(1.0, w[0] + w[1] + w[2], 1e-9);
    }

    @Test
    @DisplayName("逆误差加权：入参不足时退回默认权重")
    void inverseErrorWeightsBadInput() {
        double[] w = FusionEtaModel.inverseErrorWeights(1.0);
        assertEquals(FusionEtaModel.DEFAULT_WEIGHTS[0], w[0], 1e-9);
    }
}
