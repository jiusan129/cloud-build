package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * message 站内消息。
 * link_page / link_id 让消息能被点开：告警类跳告警详情，运单类跳运单详情，
 * 这样「消息」不是一个孤立的列表，而是各业务页面的入口。
 */
@Data
@TableName("message")
public class Message {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String msgType;

    private String title;

    private String content;

    private Boolean isRead;

    private String linkPage;

    private String linkId;

    private LocalDateTime createdAt;
}
