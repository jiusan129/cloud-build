package com.pet.monitor.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 运单状态机的规则测试。
 *
 * <p>这张表是「什么状态能变成什么状态」的唯一依据，论文里的状态转换图直接照它画。
 * 每条用例都对应一个真实的错法，不是为了凑覆盖率：
 * 未到站就交付、已签收再交付、待揽收直接签收，都是司机端和客户端真实会点出来的操作。
 */
class WaybillStatusTest {

    @Nested
    @DisplayName("中文名映射")
    class TextMapping {

        @ParameterizedTest
        @CsvSource({
                "PENDING_PICKUP, 待揽收",
                "IN_TRANSIT,     运输中",
                "ARRIVED,        已到站",
                "DELIVERED,      已完成",
                "CANCELLED,      已取消"
        })
        @DisplayName("五个状态码各有中文名，用户不该看到英文枚举")
        void shouldMapCodeToChinese(String code, String expected) {
            assertEquals(expected, WaybillStatus.text(code));
        }

        @Test
        @DisplayName("认不出的码原样返回：显示英文比统一显示「未知」更容易定位脏数据")
        void shouldReturnUnknownCodeAsIs() {
            assertEquals("RETURNED", WaybillStatus.text("RETURNED"));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @DisplayName("null 与空串返回空串，不抛 NPE")
        void shouldHandleBlank(String code) {
            assertEquals("", WaybillStatus.text(code));
        }
    }

    @Nested
    @DisplayName("合法流转")
    class Transition {

        @ParameterizedTest
        @CsvSource({
                // 接单
                "PENDING_PICKUP, IN_TRANSIT",
                // 到站
                "IN_TRANSIT,     ARRIVED",
                // 客户签收：在途直接签也允许（司机忘了等到站标记，人已在现场）
                "IN_TRANSIT,     DELIVERED",
                "ARRIVED,        DELIVERED",
                // 取消：只允许从待揽收取消
                "PENDING_PICKUP, CANCELLED"
        })
        @DisplayName("状态机里画了箭头的流转全部放行")
        void shouldAllowDeclaredTransitions(String from, String to) {
            assertTrue(WaybillStatus.canTransit(from, to),
                    () -> from + " → " + to + " 应当允许");
        }

        @ParameterizedTest
        @CsvSource({
                // 没接单就跑到站
                "PENDING_PICKUP, ARRIVED",
                // 待揽收直接签收
                "PENDING_PICKUP, DELIVERED",
                // 已到站又回到在途
                "ARRIVED,        IN_TRANSIT",
                // 签收是终态，任何流转都不该再改它
                "DELIVERED,      IN_TRANSIT",
                "DELIVERED,      ARRIVED",
                "DELIVERED,      CANCELLED",
                // 取消也是终态
                "CANCELLED,      IN_TRANSIT",
                "CANCELLED,      DELIVERED",
                // 已揽收的单不能取消（要退款、要安置宠物，不是 DELETE 能收场的）
                "IN_TRANSIT,     CANCELLED",
                "ARRIVED,        CANCELLED"
        })
        @DisplayName("状态机里没画箭头的流转一律拦住")
        void shouldRejectUndeclaredTransitions(String from, String to) {
            assertFalse(WaybillStatus.canTransit(from, to),
                    () -> from + " → " + to + " 不应允许");
        }

        @Test
        @DisplayName("终态没有出边：DELIVERED / CANCELLED 之后不能再变")
        void terminalStatesHaveNoOutgoingEdges() {
            for (String to : WaybillStatus.all()) {
                assertFalse(WaybillStatus.canTransit(WaybillStatus.DELIVERED, to));
                assertFalse(WaybillStatus.canTransit(WaybillStatus.CANCELLED, to));
            }
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"RETURNED", "pending_pickup"})
        @DisplayName("非法或未知的起点状态一律拒绝，不做「猜它想表达什么」的兜底")
        void shouldRejectUnknownFromState(String from) {
            assertFalse(WaybillStatus.canTransit(from, WaybillStatus.IN_TRANSIT));
        }

        @Test
        @DisplayName("流转表与状态全集一致：每个状态在表里都能找到键，不会漏配")
        void everyStateHasEntryInTransitionTable() {
            for (String s : WaybillStatus.all()) {
                assertTrue(WaybillStatus.nextOf(s) != null,
                        () -> "状态 " + s + " 在流转表里没有条目");
            }
        }
    }

    @Nested
    @DisplayName("取消与终态判断")
    class Cancellable {

        @Test
        @DisplayName("只有待揽收可取消")
        void onlyPendingPickupIsCancellable() {
            assertTrue(WaybillStatus.cancellable(WaybillStatus.PENDING_PICKUP));
            for (String s : WaybillStatus.all()) {
                if (!WaybillStatus.PENDING_PICKUP.equals(s)) {
                    assertFalse(WaybillStatus.cancellable(s), () -> s + " 不应可取消");
                }
            }
        }

        @ParameterizedTest
        @ValueSource(strings = {"DELIVERED", "CANCELLED"})
        @DisplayName("终态判断与流转表自洽")
        void terminalStatesAreMarked(String code) {
            assertTrue(WaybillStatus.isTerminal(code));
        }

        @ParameterizedTest
        @ValueSource(strings = {"PENDING_PICKUP", "IN_TRANSIT", "ARRIVED"})
        @DisplayName("非终态不算终态")
        void nonTerminalStates(String code) {
            assertFalse(WaybillStatus.isTerminal(code));
        }
    }

    @Nested
    @DisplayName("动作归属")
    class ActionOwnership {

        @Test
        @DisplayName("交付与签收是两个动作：交付不改状态，只写 handover_time")
        void handoverDoesNotChangeStatus() {
            // 司机点「确认到站交付」后状态仍是 ARRIVED，等客户本人签收才变 DELIVERED。
            // 这条断言把「交付不是签收」钉死，防止以后有人图省事把两者合并。
            assertTrue(WaybillStatus.canTransit(WaybillStatus.ARRIVED, WaybillStatus.DELIVERED));
            assertFalse(WaybillStatus.canTransit(WaybillStatus.ARRIVED, WaybillStatus.ARRIVED),
                    "交付不应被建模成一次状态流转");
        }

        @Test
        @DisplayName("签收的前置状态只有两个：在途与已到站")
        void signableStatesAreExactlyTwo() {
            for (String s : WaybillStatus.all()) {
                boolean signable = WaybillStatus.canTransit(s, WaybillStatus.DELIVERED);
                boolean expected = WaybillStatus.IN_TRANSIT.equals(s) || WaybillStatus.ARRIVED.equals(s);
                assertEquals(expected, signable, () -> "状态 " + s + " 的可签收性不对");
            }
        }
    }
}
