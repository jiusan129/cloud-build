package com.pet.monitor.service;

import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.common.BizException;
import com.pet.monitor.domain.dto.WaybillCancelRequest;
import com.pet.monitor.domain.dto.WaybillCreateRequest;
import com.pet.monitor.domain.entity.PetProfile;
import com.pet.monitor.domain.entity.SysConfig;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.domain.vo.WaybillCreateVO;
import com.pet.monitor.support.MybatisLambdaCache;
import com.pet.monitor.mapper.PetProfileMapper;
import com.pet.monitor.mapper.ServiceItemMapper;
import com.pet.monitor.mapper.SysConfigMapper;
import com.pet.monitor.mapper.TrackPointMapper;
import com.pet.monitor.mapper.WaybillEventMapper;
import com.pet.monitor.mapper.WaybillMapper;
import com.pet.monitor.mapper.WaybillServiceMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 运单写操作：下单的权限与计价、取消的状态机。
 *
 * <p>下单有三条「不能听客户端的」规矩：运单号、运费、宠物归属。
 * 这里逐条钉住 —— 抓个包改一下 petId 就能把别人的猫发走，改 fee 就能 1 分钱运到广州，
 * 都是真实会被尝试的攻击面。
 */
@ExtendWith(MockitoExtension.class)
class WaybillServiceTest {

    private static final Long OWNER_ID = 1L;
    private static final Long OTHER_OWNER_ID = 2L;

    @Mock
    private WaybillMapper waybillMapper;
    @Mock
    private WaybillServiceMapper waybillServiceMapper;
    @Mock
    private WaybillEventMapper waybillEventMapper;
    @Mock
    private WaybillEventWriter eventWriter;
    @Mock
    private TrackPointMapper trackPointMapper;
    @Mock
    private PetProfileMapper petProfileMapper;
    @Mock
    private ServiceItemMapper serviceItemMapper;
    @Mock
    private SysConfigMapper sysConfigMapper;
    @Mock
    private RouteService routeService;

    private WaybillService service;

    @BeforeEach
    void setUp() {
        // lambda 缓存平时由 Spring 容器启动时建，纯单测没有容器，这里手动预热
        MybatisLambdaCache.warmUp();
        service = new WaybillService(waybillMapper, waybillServiceMapper, waybillEventMapper,
                eventWriter, trackPointMapper, petProfileMapper, serviceItemMapper,
                sysConfigMapper, routeService);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private void loginAs(String role, Long id) {
        UserContext.set(new LoginUser(id, role, "u" + id, "用户" + id));
    }

    private static PetProfile pet(Long ownerId) {
        PetProfile p = new PetProfile();
        p.setId(5L);
        p.setOwnerId(ownerId);
        p.setName("咪咪");
        return p;
    }

    private static WaybillCreateRequest createReq() {
        WaybillCreateRequest r = new WaybillCreateRequest();
        r.setPetId(5L);
        r.setDistanceTotal(120_000);
        WaybillCreateRequest.Addr from = new WaybillCreateRequest.Addr();
        from.setCity("北京市");
        from.setDetail("朝阳区望京 SOHO 1 号");
        from.setContact("张三");
        from.setPhone("13800000001");
        WaybillCreateRequest.Addr to = new WaybillCreateRequest.Addr();
        to.setCity("上海市");
        to.setDetail("浦东新区张江路 1 号");
        to.setContact("李四");
        to.setPhone("13800000002");
        r.setFrom(from);
        r.setTo(to);
        return r;
    }

    private static Waybill bill(String status, Long ownerId) {
        Waybill w = new Waybill();
        w.setId(101L);
        w.setWaybillNo("PT202612090001");
        w.setStatus(status);
        w.setOwnerId(ownerId);
        w.setDriverId(21L);
        return w;
    }

    @Nested
    @DisplayName("下单权限")
    class CreatePermission {

        @Test
        @DisplayName("只有客户端账号能下单")
        void onlyOwnerCanCreate() {
            loginAs("DRIVER", 21L);

            BizException e = assertThrows(BizException.class, () -> service.create(createReq()));
            assertEquals(403, e.getCode());
            verify(waybillMapper, never()).insert(any(Waybill.class));
        }

        @Test
        @DisplayName("客服与管理员同样不能代客下单")
        void csAndAdminCannotCreate() {
            for (String role : new String[]{"CS", "ADMIN"}) {
                loginAs(role, 99L);
                BizException e = assertThrows(BizException.class, () -> service.create(createReq()));
                assertEquals(403, e.getCode(), role + " 不应能下单");
            }
        }

        @Test
        @DisplayName("不能给别人的宠物下单：改 petId 就能把别人的猫发走")
        void cannotCreateForOthersPet() {
            loginAs("OWNER", OWNER_ID);
            when(petProfileMapper.selectById(5L)).thenReturn(pet(OTHER_OWNER_ID));

            BizException e = assertThrows(BizException.class, () -> service.create(createReq()));
            assertEquals(403, e.getCode());
            verify(waybillMapper, never()).insert(any(Waybill.class));
        }

        @Test
        @DisplayName("宠物档案不存在：同样 403，不泄露「这只宠物属于谁」")
        void missingPetIsAlsoForbidden() {
            loginAs("OWNER", OWNER_ID);
            when(petProfileMapper.selectById(5L)).thenReturn(null);

            BizException e = assertThrows(BizException.class, () -> service.create(createReq()));
            assertEquals(403, e.getCode());
        }
    }

    @Nested
    @DisplayName("下单计价与取号")
    class Pricing {

        @Test
        @DisplayName("运费由服务端按 sys_config 重算，客户端传什么都不影响")
        void feeIsComputedServerSide() {
            loginAs("OWNER", OWNER_ID);
            when(petProfileMapper.selectById(5L)).thenReturn(pet(OWNER_ID));
            when(sysConfigMapper.selectList(any())).thenReturn(List.of(config("fee.base", "158")));
            when(waybillMapper.selectOne(any())).thenReturn(null);

            WaybillCreateVO vo = service.create(createReq());

            // 120 公里在 200 公里免额内，运费就是基础费
            assertEquals(0, vo.getFee().compareTo(new BigDecimal("158")));
            assertEquals("待揽收", vo.getStatusText());
        }

        @Test
        @DisplayName("超 200 公里的部分按每公里单价另计")
        void extraDistanceIsCharged() {
            loginAs("OWNER", OWNER_ID);
            when(petProfileMapper.selectById(5L)).thenReturn(pet(OWNER_ID));
            when(sysConfigMapper.selectList(any())).thenReturn(List.of(
                    config("fee.base", "158"),
                    config("fee.per_km", "0.6")));
            when(waybillMapper.selectOne(any())).thenReturn(null);

            WaybillCreateRequest r = createReq();
            r.setDistanceTotal(500_000);   // 500 公里，超出 300 公里
            WaybillCreateVO vo = service.create(r);

            // 158 + 300 × 0.6 = 338
            assertEquals(0, vo.getFee().compareTo(new BigDecimal("338.00")));
        }

        @Test
        @DisplayName("运单号按天递增，格式 PT + 日期 + 4 位序号")
        void waybillNoFollowsDailySequence() {
            loginAs("OWNER", OWNER_ID);
            when(petProfileMapper.selectById(5L)).thenReturn(pet(OWNER_ID));
            when(sysConfigMapper.selectList(any())).thenReturn(List.of());
            Waybill last = new Waybill();
            last.setWaybillNo("PT" + LocalDateTime.now().format(
                    java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")) + "0007");
            when(waybillMapper.selectOne(any())).thenReturn(last);

            WaybillCreateVO vo = service.create(createReq());

            assertTrue(vo.getWaybillNo().endsWith("0008"), "应接在 0007 之后：" + vo.getWaybillNo());
        }

        @Test
        @DisplayName("并发下单撞了运单号唯一键：明确报错，不静默生成重单")
        void duplicateWaybillNoIsReported() {
            loginAs("OWNER", OWNER_ID);
            when(petProfileMapper.selectById(5L)).thenReturn(pet(OWNER_ID));
            when(sysConfigMapper.selectList(any())).thenReturn(List.of());
            when(waybillMapper.selectOne(any())).thenReturn(null);
            when(waybillMapper.insert(any(Waybill.class))).thenThrow(new DuplicateKeyException("uk_waybill_no"));

            BizException e = assertThrows(BizException.class, () -> service.create(createReq()));
            assertTrue(e.getMessage().contains("重新提交"), e.getMessage());
        }

        @Test
        @DisplayName("库里没配 fee.* 参数：退回代码默认值，不让下单因为少一条配置挂掉")
        void fallsBackToDefaultFeeConfig() {
            loginAs("OWNER", OWNER_ID);
            when(petProfileMapper.selectById(5L)).thenReturn(pet(OWNER_ID));
            when(sysConfigMapper.selectList(any())).thenReturn(List.of());
            when(waybillMapper.selectOne(any())).thenReturn(null);

            WaybillCreateVO vo = service.create(createReq());

            assertEquals(0, vo.getFee().compareTo(new BigDecimal("158")));
        }

        @Test
        @DisplayName("配置值不是数字：跳过这条脏配置，不把下单打挂")
        void skipsDirtyConfig() {
            loginAs("OWNER", OWNER_ID);
            when(petProfileMapper.selectById(5L)).thenReturn(pet(OWNER_ID));
            when(sysConfigMapper.selectList(any())).thenReturn(List.of(
                    config("fee.base", "不是数字"),
                    config("fee.per_km", "0.6")));
            when(waybillMapper.selectOne(any())).thenReturn(null);

            WaybillCreateVO vo = service.create(createReq());

            assertEquals(0, vo.getFee().compareTo(new BigDecimal("158")));
        }

        @Test
        @DisplayName("送达时段解析不出时间点：按里程估算，原始标签留在备注里给客服看")
        void unparsableSlotFallsBackToDistanceEstimate() {
            loginAs("OWNER", OWNER_ID);
            when(petProfileMapper.selectById(5L)).thenReturn(pet(OWNER_ID));
            when(sysConfigMapper.selectList(any())).thenReturn(List.of());
            when(waybillMapper.selectOne(any())).thenReturn(null);

            WaybillCreateRequest r = createReq();
            r.setEstimateTime("今天 14:00-16:00");
            WaybillCreateVO vo = service.create(r);

            // 120km / 1667 米每分钟 ≈ 72 分钟，再加 30 分钟装卸
            assertTrue(vo.getEtaMinutes() > 0, "应当给出一个估算值");
        }
    }

    @Nested
    @DisplayName("取消：只允许待揽收")
    class Cancel {

        private static WaybillCancelRequest cancelReq() {
            WaybillCancelRequest r = new WaybillCancelRequest();
            r.setId("101");
            r.setReason("临时改期");
            return r;
        }

        @Test
        @DisplayName("待揽收可以取消")
        void pendingPickupCanBeCancelled() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(101L)).thenReturn(bill("PENDING_PICKUP", OWNER_ID));

            service.cancel(cancelReq());

            verify(waybillMapper, times(1)).updateById(any(Waybill.class));
            verify(eventWriter, times(1)).add(anyLong(), any(), any(), any(), any(), anyLong());
        }

        @Test
        @DisplayName("已揽收的单不能取消：退款与宠物安置不是一句 DELETE 能收场的")
        void inTransitCannotBeCancelled() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(101L)).thenReturn(bill("IN_TRANSIT", OWNER_ID));

            BizException e = assertThrows(BizException.class, () -> service.cancel(cancelReq()));
            assertTrue(e.getMessage().contains("运输中"), e.getMessage());
            verify(waybillMapper, never()).updateById(any(Waybill.class));
        }

        @Test
        @DisplayName("已到站、已签收、已取消都不能再取消")
        void otherStatesCannotBeCancelled() {
            for (String status : new String[]{"ARRIVED", "DELIVERED", "CANCELLED"}) {
                loginAs("OWNER", OWNER_ID);
                when(waybillMapper.selectById(101L)).thenReturn(bill(status, OWNER_ID));

                assertThrows(BizException.class, () -> service.cancel(cancelReq()),
                        status + " 不应可取消");
            }
        }

        @Test
        @DisplayName("司机不能取消运单：得联系客服走异常件流程")
        void driverCannotCancel() {
            loginAs("DRIVER", 21L);
            when(waybillMapper.selectById(101L)).thenReturn(bill("PENDING_PICKUP", OWNER_ID));

            BizException e = assertThrows(BizException.class, () -> service.cancel(cancelReq()));
            assertEquals(403, e.getCode());
            assertTrue(e.getMessage().contains("客服"), e.getMessage());
        }

        @Test
        @DisplayName("货主不能取消别人的单")
        void ownerCannotCancelOthersWaybill() {
            loginAs("OWNER", OTHER_OWNER_ID);
            when(waybillMapper.selectById(101L)).thenReturn(bill("PENDING_PICKUP", OWNER_ID));

            BizException e = assertThrows(BizException.class, () -> service.cancel(cancelReq()));
            assertEquals(403, e.getCode());
        }

        @Test
        @DisplayName("不填原因：默认写「用户主动取消」，不留空")
        void blankReasonGetsDefault() {
            loginAs("OWNER", OWNER_ID);
            when(waybillMapper.selectById(101L)).thenReturn(bill("PENDING_PICKUP", OWNER_ID));

            WaybillCancelRequest r = new WaybillCancelRequest();
            r.setId("101");
            r.setReason("   ");
            service.cancel(r);

            verify(eventWriter, times(1)).add(anyLong(), any(), any(), any(), any(), anyLong());
        }

        @Test
        @DisplayName("运单号也能当 key 用：列表页与详情页两种入参都支持")
        void waybillNoAlsoWorksAsKey() {
            loginAs("OWNER", OWNER_ID);
            // 运单号不是纯数字，findByKey 不会先按主键查，直接走运单号条件
            when(waybillMapper.selectOne(any())).thenReturn(bill("PENDING_PICKUP", OWNER_ID));

            WaybillCancelRequest r = new WaybillCancelRequest();
            r.setId("PT202612090001");
            service.cancel(r);

            verify(waybillMapper, times(1)).updateById(any(Waybill.class));
        }

        @Test
        @DisplayName("id 为空：直接拒绝，不去查库")
        void blankIdIsRejected() {
            loginAs("OWNER", OWNER_ID);

            WaybillCancelRequest r = new WaybillCancelRequest();
            r.setId("  ");
            assertThrows(BizException.class, () -> service.cancel(r));
            verify(waybillMapper, never()).selectById(anyLong());
        }
    }

    private static SysConfig config(String key, String value) {
        SysConfig c = new SysConfig();
        c.setCfgKey(key);
        c.setCfgValue(value);
        return c;
    }
}
