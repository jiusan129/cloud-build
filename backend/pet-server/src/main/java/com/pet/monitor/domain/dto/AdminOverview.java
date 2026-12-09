package com.pet.monitor.domain.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 管理端看板指标：一行装完 stats 里那 8 个数字。
 *
 * <p>来源是视图 {@code v_admin_overview}（见 sql/01_schema.sql）。
 * 原来这 8 个数字要发 7 条 count 语句，看板首屏就是 7 次数据库往返；
 * 收进视图后固定 1 条，且口径写死在 SQL 里，不会出现「页面改了 Java 忘了改」。
 *
 * <p>字段名与视图列名靠 map-underscore-to-camel-case 自动对应，
 * 所以视图加列不必改这里，删列会在这里变成 null —— 这是有意留的松耦合。
 */
@Data
public class AdminOverview {

    /** 运单总数 */
    private Long totalWaybill;
    /** 在途（含已到站待签收） */
    private Long inTransit;
    /** 待揽收 */
    private Long pendingPickup;
    /** 已签收 */
    private Long delivered;
    /** 未处理告警 */
    private Long unhandledAlarm;
    /** 账号总数（含尚未认领的员工档案） */
    private Long userCount;
    /** 司机账号数 */
    private Long carrierCount;
    /** 全平台准时率，百分比；无已签收单时为 100.0 */
    private BigDecimal onTimeRate;
}
