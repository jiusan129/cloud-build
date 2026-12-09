package com.pet.monitor.algorithm.eta;

/**
 * 单个模型的预测结果。
 * confidence 是模型自评的可信度，融合时按固定权重加权（权重写在论文 4.3 节）。
 */
public class EtaResult {

    private final String modelKey;
    private final String modelName;
    private final double remainMin;
    private final double confidence;

    public EtaResult(String modelKey, String modelName, double remainMin, double confidence) {
        this.modelKey = modelKey;
        this.modelName = modelName;
        this.remainMin = remainMin;
        this.confidence = confidence;
    }

    public String getModelKey() {
        return modelKey;
    }

    public String getModelName() {
        return modelName;
    }

    public double getRemainMin() {
        return remainMin;
    }

    public double getConfidence() {
        return confidence;
    }
}
