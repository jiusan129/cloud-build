package com.pet.monitor.common;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 运单状态码、中文名与流转规则的唯一来源。
 *
 * <p>原来 WaybillService、AdminService、CarrierService 各写了一份一模一样的
 * switch/map（待揽收 / 运输中 / 已到站 / 已完成 / 已取消），SignService 则是
 * 直接把枚举拼进提示语。三份重复的结果是必然漏一处：未到站就点签收时，
 * 用户看到的是「运单当前为「PENDING_PICKUP」，不能签收」—— 同一句话在别处
 * 都是中文，只有这里漏了翻译。收成一张表之后，新增状态只改这一处。
 *
 * <p>第二版把「哪些状态能变成哪些状态」也收进来。原来合法流转散在 15 个文件的
 * 72 处字面量里，每处各自写 if 判断，当下不会错，但加一个状态（比如「已退回」）
 * 就得靠人把这 15 个文件全找一遍，漏一处就是线上 bug；论文里也画不出状态转换图，
 * 因为规则不在一处，写不出完整转移表。
 *
 * <p>状态机全貌（交付与签收是两个动作，别混）：
 * <pre>
 *   PENDING_PICKUP --接单--> IN_TRANSIT --到站--> ARRIVED --客户签收--> DELIVERED
 *        |                     |                    |
 *        |                     +-------签收---------+   （司机忘等到站标记，人已在现场）
 *        +-----------取消------+                    |
 *                                                  +--司机「确认到站交付」只写 handover_time，不改状态
 * </pre>
 *
 * <p>两条容易被合并错的边界：
 * <ul>
 *   <li><b>交付不是签收</b>：司机点「确认到站交付」后状态仍是 ARRIVED，
 *       只有客户本人签收才变 DELIVERED。司机不是收货方，不该替客户签字。</li>
 *   <li><b>已揽收的单不能取消</b>：退款、宠物中途安置都不是一句 DELETE 能收场的，
 *       要走客服的异常件流程。</li>
 * </ul>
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

    /**
     * 合法流转表：from → 允许到达的 to 集合。
     *
     * <p>用 LinkedHashMap 是为了 {@link #all()} 与论文里的状态图顺序一致，
     * 不然 HashMap 的遍历顺序会让「待揽收 → 运输中 → 已到站」看起来像随机排列。
     *
     * <p>两个终态保留空集合而不是不写键：{@link #nextOf(String)} 对任何状态都返回非 null，
     * 调用方不必区分「终态」和「状态码写错了」—— 那是两种不同的问题，
     * 不该由一个 null 同时表达。
     */
    private static final Map<String, Set<String>> TRANSITIONS;

    static {
        Map<String, Set<String>> m = new LinkedHashMap<>();
        m.put(PENDING_PICKUP, Set.of(IN_TRANSIT, CANCELLED));
        m.put(IN_TRANSIT, Set.of(ARRIVED, DELIVERED));
        m.put(ARRIVED, Set.of(DELIVERED));
        m.put(DELIVERED, Set.of());
        m.put(CANCELLED, Set.of());
        TRANSITIONS = Collections.unmodifiableMap(m);
    }

    private WaybillStatus() {
    }

    /**
     * 状态码 → 中文。认不出的值原样返回：
     * 显示一个陌生英文码虽然不好看，但比统一显示「未知」更容易定位是哪条数据脏了。
     */
    public static String text(String code) {
        return code == null ? "" : TEXT.getOrDefault(code, code);
    }

    /** 全部状态码，顺序与状态机图一致 */
    public static List<String> all() {
        return List.copyOf(TRANSITIONS.keySet());
    }

    /** 某状态允许到达的状态集合；未知状态返回空集（不是 null） */
    public static Set<String> nextOf(String code) {
        return TRANSITIONS.getOrDefault(code, Set.of());
    }

    /**
     * 能否从 from 流转到 to。
     *
     * <p>只做「表里有没有这条边」的判断，不做业务语义判断（比如「这单是不是你的」）。
     * 权限与归属仍由各 service 负责，这里只管状态机本身。
     *
     * <p>from 为 null / 空 / 未知码时一律返回 false：不做「猜它想表达什么」的兜底，
     * 脏数据就该在流转这一步被挡住，而不是被默默放过去。
     */
    public static boolean canTransit(String from, String to) {
        if (from == null || to == null) {
            return false;
        }
        return nextOf(from).contains(to);
    }

    /** 终态：没有任何出边。签收完成与取消之后，运单不该再被任何操作改状态 */
    public static boolean isTerminal(String code) {
        return TRANSITIONS.containsKey(code) && TRANSITIONS.get(code).isEmpty();
    }

    /** 兜底：只有待揽收允许取消 */
    public static boolean cancellable(String code) {
        return canTransit(code, CANCELLED);
    }

    /**
     * 流转被拒时给用户看的话。
     *
     * <p>统一在这里生成，是为了让「运单当前为「运输中」，不能签收」这类提示
     * 在所有入口措辞一致，且永远显示中文名而不是英文枚举。
     *
     * @param action 动作名，如「签收」「取消」「交付」
     */
    public static String rejectMessage(String from, String action) {
        return "运单当前为「" + text(from) + "」，不能" + action;
    }
}
