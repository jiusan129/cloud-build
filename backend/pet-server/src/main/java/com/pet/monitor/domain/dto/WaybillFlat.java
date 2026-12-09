package com.pet.monitor.domain.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 运单平铺查询结果：一单一行，宠物/司机/最新环境都 join 进来。
 * 由 service 组装成前端要的嵌套结构（pet / from / to / vehicle / distance / env），
 * 这样 SQL 保持简单，JSON 结构又不用在数据库层硬凑。
 */
@Data
public class WaybillFlat {

    private Long id;
    private String waybillNo;
    private Long ownerId;
    private Long petId;
    private Long driverId;
    private String status;
    private String fromCity;
    private String fromDetail;
    private String fromContact;
    private String fromPhone;
    private String toCity;
    private String toDetail;
    private String toContact;
    private String toPhone;
    private BigDecimal fee;
    private BigDecimal baseFee;
    private Integer distanceTotal;
    private Integer distanceDone;
    private Integer progress;
    private LocalDateTime estimateTime;
    private LocalDateTime pickupTime;
    private LocalDateTime handoverTime;
    private LocalDateTime deliveredTime;
    private LocalDateTime cancelTime;
    private String cancelReason;
    private LocalDateTime createdAt;

    private String petName;
    private String petBreed;
    private String petSpecies;
    private BigDecimal petWeight;
    private String petColor;

    private String driverName;
    private String driverPhone;
    private String plateNo;
    private String vehicleModel;
    private String tempControl;

    private BigDecimal temperature;
    private BigDecimal humidity;
    private BigDecimal shock;
    private BigDecimal oxygen;
    private LocalDateTime sampledAt;
}
