package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * alarm_record 告警记录。
 * rule_expression / threshold_value 是触发时的快照：
 * 之后管理员把阈值从 28℃ 改成 30℃，历史告警仍然显示当时的 28℃，否则复盘时会失真。
 */
@Data
@TableName("alarm_record")
public class AlarmRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long waybillId;

    private String ruleCode;

    private String level;

    private String title;

    private String description;

    private String ruleExpression;

    private BigDecimal thresholdValue;

    private String actualValue;

    private LocalDateTime alarmTime;

    private Boolean handled;

    private Long handlerId;

    private String handlerName;

    private String handleNote;

    private LocalDateTime handleTime;
}
