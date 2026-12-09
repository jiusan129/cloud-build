package com.pet.monitor.common;

import java.util.Map;

/**
 * 运单状态码与中文名的唯一来源。
 *
 * <p>原来 WaybillService、AdminService、CarrierService 各写了一份一模一样的
 * switch/map（待揽收 / 运输中 / 已到站 / 已完成 / 已取消），SignService 则是
 * 直接把枚举拼进提示语。三份重复的结果是必然漏一处：未到站就点签收时，
 * 用户看到的是「运单当前为「PENDING_PICKUP」，不能签收」—— 同一句话在别处
 * 都是中文，只有这里漏了翻译。收成一张表之后，新增状态只改这一处。
 *
 * <p>状态机的全貌（交付与签收是两个动作，别混）：
 * <pre>
 *   PENDING_PICKUP --接单--> IN_TRANSIT --到站--> ARRIVED --客户签收--> DELIVERED
 *        |                     |                   |
 *        +-----------取消-------+                   +--司机「确认到站交付」只写 handover_time，不改状态
 * </pre>
 */
public final class WaybillStatus {

    public static final String PENDING_PICKUP = "PENDING_PICKUP";
    public static final String IN_TRANSIT = "IN_TRANSIT";
    public static final String ARRIVED = "ARRIVED";
    public static final String DELIVERED = "DELIVERED";
    public static final String CANCELLED = "CANCELLED";

    private static final Map<String, String> TEXT = Map.of(
            PENDING_PICKUP, "待揽收",
            IN_TRANSIT, "运输中",
            ARRIVED, "已到站",
            DELIVERED, "已完成",
            CANCELLED, "已取消");

    private WaybillStatus() {
    }

    /**
     * 状态码 → 中文。认不出的值原样返回：
     * 显示一个陌生英文码虽然不好看，但比统一显示「未知」更容易定位是哪条数据脏了。
     */
    public static String text(String code) {
        return code == null ? "" : TEXT.getOrDefault(code, code);
    }

    /** 兜底：只有这一个状态允许取消 */
    public static boolean cancellable(String code) {
        return PENDING_PICKUP.equals(code);
    }
}
