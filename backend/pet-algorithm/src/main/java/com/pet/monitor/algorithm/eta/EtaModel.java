package com.pet.monitor.algorithm.eta;

/** ETA 预测模型统一接口：新增模型只要实现它，融合层不用改 */
public interface EtaModel {

    String key();

    String name();

    EtaResult predict(EtaInput input);
}
