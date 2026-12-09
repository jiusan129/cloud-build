package com.pet.monitor.algorithm.filter;

import java.util.List;

/**
 * 一维卡尔曼滤波，用来抑制 GPS 测速的抖动。
 *
 * 状态量：速度 v（一维），观测：每个轨迹点上报的速度。
 * 没有控制输入（加速度）时，状态转移矩阵就是 1，过程噪声 Q 表示车速变化的剧烈程度。
 * Q 取大 → 更信观测（跟得快、抖）；Q 取小 → 更信模型（平滑、滞后）。
 */
public class KalmanFilter1D {

    private double estimate;
    private double errorCovariance = 1.0;
    private final double processNoise;
    private final double measurementNoise;
    private boolean initialized = false;

    /**
     * @param processNoise      过程噪声 Q，车速可突变取 3.0 左右
     * @param measurementNoise  观测噪声 R，GPS 测速误差方差，取 25（≈5km/h 标准差）
     */
    public KalmanFilter1D(double processNoise, double measurementNoise) {
        this.processNoise = processNoise;
        this.measurementNoise = measurementNoise;
    }

    public double update(double measurement) {
        if (!initialized) {
            estimate = measurement;
            initialized = true;
            return estimate;
        }
        // 预测
        errorCovariance += processNoise;
        // 更新
        double gain = errorCovariance / (errorCovariance + measurementNoise);
        estimate += gain * (measurement - estimate);
        errorCovariance *= (1 - gain);
        return estimate;
    }

    public double getEstimate() {
        return estimate;
    }

    public static double filter(List<Double> measurements, double q, double r) {
        KalmanFilter1D kf = new KalmanFilter1D(q, r);
        double last = 0;
        for (Double m : measurements) {
            if (m == null || m <= 0) {
                continue;
            }
            last = kf.update(m);
        }
        return last;
    }
}
