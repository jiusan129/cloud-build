package com.pet.monitor.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 运单详情：地图路线、时间线、车辆信息全给前端 */
@Data
public class WaybillDetailVO {

    private Long id;
    private String waybillNo;
    private String status;
    private String statusText;
    private Long petId;
    private Pet pet;
    private Addr from;
    private Addr to;
    private LocalDateTime createdAt;
    private LocalDateTime pickupTime;
    private LocalDateTime estimateTime;
    private LocalDateTime deliveredTime;
    /** 到站交付时间：司机确认交接的时刻，早于（或不等于）客户签收 */
    private LocalDateTime handoverTime;
    /** 当前登录者能做什么：前端据此决定显示「确认到站交付」还是「确认签收」 */
    private Boolean canHandover;
    private Boolean canSign;
    private Vehicle vehicle;
    private List<String> services;
    private BigDecimal fee;
    private Distance distance;
    private Integer speed;
    private Integer progress;
    /** [[lng,lat], ...] 直接喂给小程序 map 组件的 polyline（只含真实点） */
    private List<double[]> route;
    private Integer currentIndex;
    /** 最近一次上报是否为模拟坐标（定位权限未开）：前端据此挂「信号中断」提示条 */
    private Boolean positionDegraded;
    /** 最近一次真实定位的时间与来源，降级时告诉用户「最后一次有效位置是什么时候」 */
    private LocalDateTime positionTime;
    private String positionSource;
    /** 降级开始时间：连续几条 MOCK 点里最早的那条 */
    private LocalDateTime degradedSince;
    private Env env;
    private List<Timeline> timeline;

    @Data
    public static class Pet {
        private String name;
        private String breed;
        private String species;
        private BigDecimal weight;
        private String color;
    }

    @Data
    public static class Addr {
        private String city;
        private String detail;
        private String contact;
        private String phone;
    }

    @Data
    public static class Vehicle {
        private String plateNo;
        private String driver;
        private String phone;
        private String model;
        private String tempControl;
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

    @Data
    public static class Timeline {
        private String title;
        private LocalDateTime time;
        private String desc;
        private Boolean done;
        private Boolean active;
    }
}
