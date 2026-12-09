package com.pet.monitor.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** 环境曲线：labels 为 HH:mm，前端直接丢给 canvas 画折线 */
@Data
public class EnvSeriesVO {

    private String waybillNo;
    private List<String> labels;
    private List<BigDecimal> temp;
    private List<BigDecimal> humidity;
    private List<BigDecimal> shock;
    private List<BigDecimal> oxygen;
    private Latest latest;
    private Threshold threshold;

    @Data
    public static class Latest {
        private BigDecimal temp;
        private BigDecimal humidity;
        private BigDecimal shock;
        private BigDecimal oxygen;
        private String time;
    }

    @Data
    public static class Threshold {
        private BigDecimal tempMin;
        private BigDecimal tempMax;
        private BigDecimal humidityMin;
        private BigDecimal humidityMax;
        private BigDecimal shockMax;
        private BigDecimal oxygenMin;
    }
}
