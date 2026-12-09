package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * alarm_rule 告警规则。
 * 规则表驱动扫描器：新增一条规则只要插一行数据（并实现对应的判定分支），
 * 不用改调度代码；enabled=0 可以临时停用某条规则而不删历史。
 */
@Data
@TableName("alarm_rule")
public class AlarmRule {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String code;

    private String name;

    private String level;

    private String expression;

    private BigDecimal thresholdValue;

    private String thresholdUnit;

    /** 持续窗口（秒），0 表示单点触发 */
    private Integer durationSec;

    private Boolean enabled;

    private String remark;

    private LocalDateTime updatedAt;
}
