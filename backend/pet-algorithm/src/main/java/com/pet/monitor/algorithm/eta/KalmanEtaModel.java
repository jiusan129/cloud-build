package com.pet.monitor.algorithm.eta;

import com.pet.monitor.algorithm.filter.KalmanFilter1D;

/**
 * 卡尔曼滤波：先把车速序列滤一遍再外推。
 * 直接拿单点速度外推，噪声会被放大成分钟级的误差；
 * 滤波后速度更平滑，对「刚上高速还在提速」这种过渡段更稳。
 */
public class KalmanEtaModel implements EtaModel {

    @Override
    public String key() {
        return "kalman";
    }

    @Override
    public String name() {
        return "卡尔曼滤波";
    }

    @Override
    public EtaResult predict(EtaInput input) {
        double filtered = KalmanFilter1D.filter(input.getSpeedSeries(), 3.0, 25.0);
        // 序列为空（刚揽收还没上报）时退回平均车速
        double speed = SpeedFloor.of(filtered > 0 ? filtered : input.getAvgSpeedKmh());
        return new EtaResult(key(), name(), input.getRemainKm() / speed * 60.0, 0.89);
    }
}
