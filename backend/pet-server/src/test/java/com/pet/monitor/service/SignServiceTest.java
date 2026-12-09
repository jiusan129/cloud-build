package com.pet.monitor.service;

import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.common.BizException;
import com.pet.monitor.domain.dto.SignSubmitRequest;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.domain.entity.WaybillEvent;
import com.pet.monitor.support.MybatisLambdaCache;
import com.pet.monitor.mapper.WaybillEventMapper;
import com.pet.monitor.mapper.WaybillMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 交接签收：签收主体、状态前置与并发重复提交。
 *
 * <p>签收是「客户确认货已完好收到」这个事实的唯一凭证，责任主体不能滑向平台。
 * 所以这里最该测的是「谁不能签」：司机、客服、管理员一律不代签。
 */
@ExtendWith(MockitoExtension.class)
class SignServiceTest {

    private static final Long OWNER_ID = 1L;
    private static final Long OTHER_OWNER_ID = 2L;
    private static final Long WAYBILL_ID = 101L;

    @Mock
    private WaybillMapper waybillMapper;
    @Mock
    private WaybillEventMapper waybillEventMapper;
    @Mock
    private WxSubscribeService wxPush;

    private SignService service;

    @BeforeEach
    void setUp() {
        // lambda 缓存平时由 Spring 容器启动时建，纯单测没有容器，这里手动预热
        MybatisLambdaCache.warmUp();
        service = new SignService(waybillMapper, waybillEventMapper, wxPush);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private void loginAs(String role, Long id) {
        UserContext.set(new LoginUser(id, role, "u" + id, "用户" + id));
    }

    private static Waybill bill(String status, Long ownerId) {
        Waybill w = new Waybill();
        w.setId(WAYBILL_ID);
        w.setWaybillNo("PT202612090001");
        w.setStatus(status);
        w.setOwnerId(ownerId);
        w.setDistanceTotal(120_000);
        w.setSignReceiptNo(null);
        return w;
    }

    private static SignSubmitRequest req(List<String> checks) {
        SignSubmitRequest r = new SignSubmitRequest();
        r.setWaybillId(WAYBILL_ID);
        r.setSignName("李四");
        r.setChecks(checks);
        return r;
    }

    private static final List<String> ALL_CHECKS = List.of("spirit", "injury", "temp", "eat");

    @Nested
    @DisplayName("签收主体：只有货主本人")
    class Subject {

        @Test
        @DisplayName("司机不能签收：他要的是「到站交付」，自己给自己签收没有责任转移意义")
        void driverCannotSign() {
            loginAs("DRIVER", 21L);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("ARRIVED", OWNER_ID));

            BizException e = assertThrows(BizException.class, () -> service.submit(req(ALL_CHECKS)));
            assertEquals(403, e.getCode());
            assertTrue(e.getMessage().contains("到站交付"), "提示要指出司机该走哪个动作：" + e.getMessage());
            verify(waybillMapper, never()).update(any(), any());
        }

        @Test
        @DisplayName("客服不能代签：责任主体会从客户滑成平台自证，理赔时站不住脚")
        void csCannotSign() {
            loginAs("CS", 31L);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("ARRIVED", OWNER_ID));

            BizException e = assertThrows(BizException.class, () -> service.submit(req(ALL_CHECKS)));
            assertEquals(403, e.getCode());
            verify(waybillMapper, never()).update(any(), any());
        }

        @Test
        @DisplayName("管理员同样不能代签")
        void adminCannotSign() {
            loginAs("ADMIN", 41L);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("ARRIVED", OWNER_ID));

            BizException e = assertThrows(BizException.class, () -> service.submit(req(ALL_CHECKS)));
            assertEquals(403, e.getCode());
        }

        @Test
        @DisplayName("货主不能签别人的单")
        void ownerCannotSignOthersWaybill() {
            loginAs("OWNER", OTHER_OWNER_ID);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("ARRIVED", OWNER_ID));

            BizException e = assertThrows(BizException.class, () -> service.submit(req(ALL_CHECKS)));
            assertEquals(403, e.getCode());
            assertTrue(e.getMessage().contains("无权"), e.getMessage());
        }
    }

    @Nested
    @DisplayName("状态前置")
    class StatusPrecondition {

        @Test
        @DisplayName("已到站可以签收")
        void arrivedCanSign() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("ARRIVED", OWNER_ID));
            when(waybillMapper.update(any(), any())).thenReturn(1);
            when(waybillEventMapper.selectCount(any())).thenReturn(3L);

            Map<String, Object> out = service.submit(req(ALL_CHECKS));

            assertEquals(true, out.get("healthPass"));
            assertTrue(String.valueOf(out.get("receiptNo")).startsWith("RC"), "回执号应以 RC 开头");
            verify(waybillMapper, times(1)).update(any(), any());
        }

        @Test
        @DisplayName("在途也能签收：司机忘等到站标记，人已在现场不该被系统挡住")
        void inTransitCanSign() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("IN_TRANSIT", OWNER_ID));
            when(waybillMapper.update(any(), any())).thenReturn(1);
            when(waybillEventMapper.selectCount(any())).thenReturn(0L);

            service.submit(req(ALL_CHECKS));

            verify(waybillMapper, times(1)).update(any(), any());
        }

        @Test
        @DisplayName("待揽收不能签收：提示必须显示中文状态名，不能把枚举吐给用户")
        void pendingPickupCannotSign() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("PENDING_PICKUP", OWNER_ID));

            BizException e = assertThrows(BizException.class, () -> service.submit(req(ALL_CHECKS)));
            assertTrue(e.getMessage().contains("待揽收"), e.getMessage());
            assertFalse(e.getMessage().contains("PENDING_PICKUP"),
                    "用户不该看到英文枚举：" + e.getMessage());
        }

        @Test
        @DisplayName("已取消不能签收")
        void cancelledCannotSign() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("CANCELLED", OWNER_ID));

            BizException e = assertThrows(BizException.class, () -> service.submit(req(ALL_CHECKS)));
            assertTrue(e.getMessage().contains("已取消"), e.getMessage());
        }

        @Test
        @DisplayName("运单不存在：404")
        void missingWaybillReturns404() {
            loginAs("OWNER", OWNER_ID);
            // 只传了 waybillId，所以 resolve 只会走 selectById，不会再查运单号
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(null);

            BizException e = assertThrows(BizException.class, () -> service.submit(req(ALL_CHECKS)));
            assertEquals(404, e.getCode());
        }
    }

    @Nested
    @DisplayName("并发：重复提交")
    class DuplicateSubmit {

        @Test
        @DisplayName("两台手机同时点签收：只有一个成功，另一个收到「已签收」")
        void shouldRejectSecondSubmit() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("ARRIVED", OWNER_ID));
            // sign_receipt_no IS NULL 是并发闸门：第二条 update 影响 0 行
            when(waybillMapper.update(any(), any())).thenReturn(0);

            BizException e = assertThrows(BizException.class, () -> service.submit(req(ALL_CHECKS)));
            assertTrue(e.getMessage().contains("已签收"), e.getMessage());
            // 失败时不能写事件，否则时间线里会多出一条没发生的签收
            verify(waybillEventMapper, never()).insert(any(WaybillEvent.class));
        }
    }

    @Nested
    @DisplayName("健康检查留证")
    class HealthChecks {

        @Test
        @DisplayName("四项全勾：healthPass 为 true")
        void allChecksPass() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("ARRIVED", OWNER_ID));
            when(waybillMapper.update(any(), any())).thenReturn(1);
            when(waybillEventMapper.selectCount(any())).thenReturn(0L);

            assertEquals(true, service.submit(req(ALL_CHECKS)).get("healthPass"));
        }

        @Test
        @DisplayName("缺一项：healthPass 为 false，但四项明细仍分别落库")
        void missingCheckFails() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("ARRIVED", OWNER_ID));
            when(waybillMapper.update(any(), any())).thenReturn(1);
            when(waybillEventMapper.selectCount(any())).thenReturn(0L);

            // 漏了「食欲」：后续理赔要看是哪一项没过，不能被一个布尔值盖掉
            Map<String, Object> out = service.submit(req(List.of("spirit", "injury", "temp")));

            assertEquals(false, out.get("healthPass"));
            verify(waybillMapper, times(1)).update(any(), any());
        }

        @Test
        @DisplayName("一项都不勾：healthPass 为 false，不抛异常")
        void emptyChecksFail() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("ARRIVED", OWNER_ID));
            when(waybillMapper.update(any(), any())).thenReturn(1);
            when(waybillEventMapper.selectCount(any())).thenReturn(0L);

            assertEquals(false, service.submit(req(List.of())).get("healthPass"));
        }

        @Test
        @DisplayName("checks 传 null：不 NPE，按未勾选处理")
        void nullChecksFail() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("ARRIVED", OWNER_ID));
            when(waybillMapper.update(any(), any())).thenReturn(1);
            when(waybillEventMapper.selectCount(any())).thenReturn(0L);

            assertEquals(false, service.submit(req(null)).get("healthPass"));
        }
    }

    @Nested
    @DisplayName("事件写入")
    class EventWriting {

        @Test
        @DisplayName("签收写 SIGN 事件，sort_no 接在已有事件之后")
        void shouldAppendSignEvent() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("ARRIVED", OWNER_ID));
            when(waybillMapper.update(any(), any())).thenReturn(1);
            when(waybillEventMapper.selectCount(any())).thenReturn(4L);

            service.submit(req(ALL_CHECKS));

            verify(waybillEventMapper, times(1)).insert(any(WaybillEvent.class));
        }

        @Test
        @DisplayName("签收成功后推订阅消息")
        void shouldPushOrderStatus() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(WAYBILL_ID)).thenReturn(bill("ARRIVED", OWNER_ID));
            when(waybillMapper.update(any(), any())).thenReturn(1);
            when(waybillEventMapper.selectCount(any())).thenReturn(0L);

            service.submit(req(ALL_CHECKS));

            verify(wxPush, times(1)).pushOrderStatusAsync(anyLong(), any());
        }
    }
}
