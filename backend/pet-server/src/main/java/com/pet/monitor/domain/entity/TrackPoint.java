package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** track_point 轨迹点，seq 为运单内序号，mileage 为累计里程（米） */
@Data
@TableName("track_point")
public class TrackPoint {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long waybillId;

    private Integer seq;

    private BigDecimal lng;

    private BigDecimal lat;

    private Integer speed;

    private Integer mileage;

    private Integer direction;

    private String source;

    private LocalDateTime reportedAt;
}
