package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** eta_prediction ETA 预测落表记录 */
@Data
@TableName("eta_prediction")
public class EtaPrediction {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long waybillId;

    /** linear / history / kalman / fusion */
    private String modelKey;

    private LocalDateTime predictedAt;

    private LocalDateTime etaTime;

    private Integer remainMin;

    private BigDecimal remainKm;

    private BigDecimal confidence;

    /** 实际到达后回填的误差（分钟） */
    private BigDecimal maeMin;

    private Boolean isFusion;
}
