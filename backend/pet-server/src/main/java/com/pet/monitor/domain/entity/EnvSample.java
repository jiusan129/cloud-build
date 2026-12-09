package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** env_sample 环境采样（温湿度、震动、含氧量），3 分钟一条 */
@Data
@TableName("env_sample")
public class EnvSample {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long waybillId;

    private LocalDateTime sampledAt;

    private BigDecimal temperature;

    private BigDecimal humidity;

    private BigDecimal shock;

    private BigDecimal oxygen;
}
