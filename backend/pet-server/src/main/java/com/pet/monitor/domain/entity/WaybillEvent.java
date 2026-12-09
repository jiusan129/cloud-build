package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** waybill_event 运单事件，前端详情页的时间线直接由它渲染 */
@Data
@TableName("waybill_event")
public class WaybillEvent {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long waybillId;

    private String eventType;

    private String title;

    private String description;

    private LocalDateTime eventTime;

    private Long operatorId;

    private Integer sortNo;
}
