package com.pet.monitor.algorithm.eta;

import java.util.List;

/**
 * ETA 三个模型的统一输入。
 * 把「运单还剩多少公里、最近车速、同线路历史用时」抽出来，
 * 三个模型各取所需，避免每个模型自己去查库。
 */
public class EtaInput {

    /** 剩余里程（公里） */
    private final double remainKm;
    /** 已行驶里程（公里），用于历史模型按比例缩放 */
    private final double doneKm;
    /** 最近若干采样点的平均车速（km/h） */
    private final double avgSpeedKmh;
    /** 同线路历史平均全程用时（分钟） */
    private final double historyTotalMin;
    /** 最近若干采样点的原始车速序列，卡尔曼滤波用 */
    private final List<Double> speedSeries;

    public EtaInput(double remainKm, double doneKm, double avgSpeedKmh,
                    double historyTotalMin, List<Double> speedSeries) {
        this.remainKm = remainKm;
        this.doneKm = doneKm;
        this.avgSpeedKmh = avgSpeedKmh;
        this.historyTotalMin = historyTotalMin;
        this.speedSeries = speedSeries;
    }

    public double getRemainKm() {
        return remainKm;
    }

    public double getDoneKm() {
        return doneKm;
    }

    public double getAvgSpeedKmh() {
        return avgSpeedKmh;
    }

    public double getHistoryTotalMin() {
        return historyTotalMin;
    }

    public List<Double> getSpeedSeries() {
        return speedSeries;
    }

    public double totalKm() {
        return remainKm + doneKm;
    }
}
