package com.pet.monitor.algorithm.eta;

/**
 * 线性外推：剩余里程 ÷ 最近平均车速。
 * 最简单也最容易被老师追问「为什么不准」——它默认车速不变，
 * 遇到堵车或服务区停留会明显高估通行效率，所以只给 0.72 的可信度。
 */
public class LinearEtaModel implements EtaModel {

    @Override
    public String key() {
        return "linear";
    }

    @Override
    public String name() {
        return "线性外推";
    }

    @Override
    public EtaResult predict(EtaInput input) {
        double speed = SpeedFloor.of(input.getAvgSpeedKmh());
        return new EtaResult(key(), name(), input.getRemainKm() / speed * 60.0, 0.72);
    }
}
