package com.pet.monitor.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 运单列表项：字段与前端 waybill 列表页一一对应 */
@Data
public class WaybillListItemVO {

    private Long id;
    private String waybillNo;
    private String status;
    private String statusText;
    private Pet pet;
    private String from;
    private String to;
    private String fromDetail;
    private String toDetail;
    private LocalDateTime createdAt;
    private LocalDateTime estimateTime;
    private BigDecimal fee;
    private Integer progress;
    private Distance distance;
    private Env env;

    @Data
    public static class Pet {
        private String name;
        private String breed;
        private String species;
        private BigDecimal weight;
        private String color;
    }

    @Data
    public static class Distance {
        private Integer total;
        private Integer done;
        private Integer remain;
    }

    @Data
    public static class Env {
        private BigDecimal temp;
        private BigDecimal humidity;
        private BigDecimal shock;
        private BigDecimal oxygen;
    }
}
