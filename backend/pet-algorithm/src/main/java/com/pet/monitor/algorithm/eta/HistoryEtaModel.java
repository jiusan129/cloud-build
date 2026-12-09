package com.pet.monitor.algorithm.eta;

/**
 * 历史均值：取同线路历史平均全程用时，按「剩余里程 / 全程里程」缩放。
 * 它把路况的季节性、时段性带进来了，但粒度粗，遇到临时管制会失灵。
 */
public class HistoryEtaModel implements EtaModel {

    @Override
    public String key() {
        return "history";
    }

    @Override
    public String name() {
        return "历史均值";
    }

    @Override
    public EtaResult predict(EtaInput input) {
        double total = input.totalKm();
        double ratio = total <= 0 ? 1.0 : Math.min(1.0, input.getRemainKm() / total);
        return new EtaResult(key(), name(), input.getHistoryTotalMin() * ratio, 0.81);
    }
}
