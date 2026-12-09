package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** stop_point 停留点（DBSCAN 产出） */
@Data
@TableName("stop_point")
public class StopPoint {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long waybillId;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private Integer durationSec;

    private BigDecimal lng;

    private BigDecimal lat;

    private BigDecimal radiusM;

    private Integer pointCount;

    private String stopType;

    private Boolean isAnomaly;

    private String algorithm;

    private BigDecimal epsilonM;

    private Integer minPts;

    private LocalDateTime createdAt;
}
