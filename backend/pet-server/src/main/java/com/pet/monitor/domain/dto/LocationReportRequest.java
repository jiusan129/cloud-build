package com.pet.monitor.domain.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

/** 司机上报位置：经纬度必填，速度与方向可缺省（模拟器只给坐标） */
@Data
public class LocationReportRequest {

    @NotBlank(message = "缺少运单号")
    private String waybillNo;

    @NotNull(message = "缺少纬度")
    @DecimalMin(value = "-90.0", message = "纬度范围 -90~90")
    @DecimalMax(value = "90.0", message = "纬度范围 -90~90")
    private BigDecimal latitude;

    @NotNull(message = "缺少经度")
    @DecimalMin(value = "-180.0", message = "经度范围 -180~180")
    @DecimalMax(value = "180.0", message = "经度范围 -180~180")
    private BigDecimal longitude;

    private Integer speed;

    private Integer direction;

    /**
     * 坐标来源，由客户端如实上报：GPS / MOCK。
     *
     * 定位权限被拒、模拟器无信号时，客户端会退化成固定坐标（北京天安门）保演示不中断。
     * 这种点必须标成 MOCK —— 否则它和真实轨迹躺在同一张表里，
     * 既会污染停留点识别与偏离判定，也会让「司机在天津」的运单突然出现在北京。
     * 服务端对 MOCK 的处置：照常入库（留审计痕迹），但不计里程、不推进度、
     * 不参与 DBSCAN / 偏离 / 静止 / ETA 提速。
     */
    private String source;
}
