package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** sys_user 账号主表（四端共用） */
@Data
@TableName("sys_user")
public class SysUser {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String account;

    /** 绝不返回给前端 */
    @JsonIgnore
    private String password;

    private String openid;

    private String roleCode;

    private String nickname;

    private String realName;

    private String phone;

    private String avatar;

    private String idCard;

    private String memberLevel;

    private Integer points;

    private String workNo;

    private String dept;

    private String plateNo;

    /** 车型：详情页「承运信息」展示，没有单独建 vehicle 表时挂在司机账号上 */
    private String vehicleModel;

    /** 温区：如「10~28℃ 恒温」，与运单增值服务里的恒温舱对应 */
    private String tempControl;

    private String title;

    private BigDecimal rating;

    private String status;

    private LocalDateTime lastLoginAt;

    /** 当日累计在线秒数，由客户端心跳累加；跨天由服务端归零 */
    private Integer onlineSeconds;

    /** onlineSeconds 归属日期，用于判断是否跨天 */
    private LocalDate onlineDate;

    /** 最后一次心跳时间，超过 5 分钟视为已离线，不再补记区间 */
    private LocalDateTime lastHeartbeatAt;

    /* --------------------- 员工身份（原 sys_staff 并入） --------------------- */

    /** 首次绑定码（6 位数字），员工用工号 + 绑定码认领后置空 */
    private String bindCode;

    /** 1 已认领 / 无需认领；0 待员工认领（此时 openid 为空，任何登录入口都拒绝） */
    private Boolean bindStatus;

    private LocalDateTime bindAt;

    /** 认领所用 openid，便于解绑与审计 */
    private String bindOpenid;

    private String staffRemark;

    /* ------------------- 订阅消息额度（原 message_subscribe 并入） ------------------- */

    private Integer subAlarmQuota;

    private Integer subAlarmTotal;

    private Boolean subAlarmBanned;

    private Integer subEtaQuota;

    private Integer subEtaTotal;

    private Boolean subEtaBanned;

    private LocalDateTime subUpdatedAt;

    private LocalDateTime createdAt;
}
