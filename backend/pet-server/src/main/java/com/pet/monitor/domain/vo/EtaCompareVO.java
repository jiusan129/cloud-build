package com.pet.monitor.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** ETA 三模型 + 融合结果，前端对比页与论文实验章节共用 */
@Data
public class EtaCompareVO {

    private String waybillNo;
    private BigDecimal remainDistanceKm;
    private List<Model> models;
    private Fusion fusion;

    @Data
    public static class Model {
        private String key;
        private String name;
        private String eta;
        private Double remainMin;
        private Double maeMin;
        private Double confidence;
        private String desc;
    }

    @Data
    public static class Fusion {
        private String eta;
        private Double remainMin;
        private String note;
    }
}
