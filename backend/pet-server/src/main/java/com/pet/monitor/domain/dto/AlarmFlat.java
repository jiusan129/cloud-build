package com.pet.monitor.domain.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 告警平铺查询结果：告警 + 运单号 + 宠物名 + 规则名，一次查完 */
@Data
public class AlarmFlat {

    private Long id;
    private Long waybillId;
    private String waybillNo;
    private String petName;
    private String ruleCode;
    private String ruleName;
    private String level;
    private String title;
    private String description;
    private String ruleExpression;
    private BigDecimal thresholdValue;
    private String actualValue;
    private LocalDateTime alarmTime;
    private Boolean handled;
    private String handlerName;
    private String handleNote;
    private LocalDateTime handleTime;
}
