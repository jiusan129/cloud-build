package com.pet.monitor.service;

import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.common.BizException;
import com.pet.monitor.domain.dto.LocationReportRequest;
import com.pet.monitor.domain.entity.PetProfile;
import com.pet.monitor.domain.entity.TrackPoint;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.support.MybatisLambdaCache;
import com.pet.monitor.mapper.AlarmRecordMapper;
import com.pet.monitor.mapper.PetProfileMapper;
import com.pet.monitor.mapper.SysUserMapper;
import com.pet.monitor.mapper.TrackPointMapper;
import com.pet.monitor.mapper.WaybillMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 司机端承运任务：状态流转、权限隔离与并发条件更新。
 *
 * <p>并发是这里最该测的部分。接单、抢单都靠「把前置状态写进 WHERE」兜住两个人同时点，
 * 而不是靠锁 —— 这条思路只有在 update 返回 0 行时给出明确提示才成立，
 * 否则第二个司机会看到一个莫名其妙的失败。测试要把这个契约钉死。
 */
@ExtendWith(MockitoExtension.class)
class CarrierServiceTest {

    private static final Long DRIVER_ID = 21L;
    private static final Long OTHER_DRIVER_ID = 22L;
    private static final String WAYBILL_NO = "PT202612090001";

    @Mock
    private WaybillMapper waybillMapper;
    @Mock
    private PetProfileMapper petProfileMapper;
    @Mock
    private TrackPointMapper trackPointMapper;
    @Mock
    private WaybillEventWriter eventWriter;
    @Mock
    private AlarmRecordMapper alarmRecordMapper;
    @Mock
    private WxSubscribeService wxPush;
    @Mock
    private SysUserMapper sysUserMapper;

    private CarrierService service;

    @BeforeEach
    void setUp() {
        // lambda 缓存平时由 Spring 容器启动时建，纯单测没有容器，这里手动预热
        MybatisLambdaCache.warmUp();
        service = new CarrierService(waybillMapper, petProfileMapper, trackPointMapper,
                eventWriter, alarmRecordMapper, wxPush, sysUserMapper);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private void loginAs(String role, Long id) {
        UserContext.set(new LoginUser(id, role, "u" + id, "测试用户" + id));
    }

    private static Waybill bill(String status) {
        Waybill w = new Waybill();
        w.setId(101L);
        w.setWaybillNo(WAYBILL_NO);
        w.setStatus(status);
        w.setDriverId(DRIVER_ID);
        w.setOwnerId(1L);
        w.setPetId(5L);
        w.setDistanceTotal(120_000);
        w.setDistanceDone(0);
        w.setProgress(0);
        w.setToCity("上海市");
        w.setToDetail("浦东新区张江路 1 号");
        return w;
    }

    private static LocationReportRequest location(double lat, double lng, String source) {
        LocationReportRequest r = new LocationReportRequest();
        r.setWaybillNo(WAYBILL_NO);
        r.setLatitude(BigDecimal.valueOf(lat));
        r.setLongitude(BigDecimal.valueOf(lng));
        r.setSource(source);
        return r;
    }

    @Nested
    @DisplayName("角色隔离")
    class RoleIsolation {

        @Test
        @DisplayName("非司机账号调用司机端接口：403")
        void shouldRejectNonDriver() {
            loginAs("OWNER", 1L);

            BizException e = assertThrows(BizException.class, () -> service.tasks(null));
            assertEquals(403, e.getCode());
        }

        @Test
        @DisplayName("司机操作别人名下的运单：403，不泄露运单内容")
        void shouldRejectOtherDriversWaybill() {
            loginAs("DRIVER", OTHER_DRIVER_ID);
            when(waybillMapper.selectOne(any())).thenReturn(bill("PENDING_PICKUP"));

            BizException e = assertThrows(BizException.class, () -> service.pickup(WAYBILL_NO));
            assertEquals(403, e.getCode());
            verify(waybillMapper, never()).update(any(), any());
        }

        @Test
        @DisplayName("运单不存在：404，与「没派给你」的 403 区分开")
        void shouldReturn404ForMissingWaybill() {
            loginAs("DRIVER", DRIVER_ID);
            when(waybillMapper.selectOne(any())).thenReturn(null);

            BizException e = assertThrows(BizException.class, () -> service.pickup(WAYBILL_NO));
            assertEquals(404, e.getCode());
        }
    }

    @Nested
    @DisplayName("接单：待揽收 → 运输中")
    class Pickup {

        @Test
        @DisplayName("正常接单：状态改运输中，写接单时间与事件")
        void shouldTransitToInTransit() {
            loginAs("DRIVER", DRIVER_ID);
            when(waybillMapper.selectOne(any())).thenReturn(bill("PENDING_PICKUP"));
            when(waybillMapper.update(any(), any())).thenReturn(1);

            Map<String, Object> out = service.pickup(WAYBILL_NO);

            assertEquals(true, out.get("accepted"));
            verify(waybillMapper, times(1)).update(any(), any());
            verify(eventWriter, times(1)).add(eq(101L), eq("ACCEPT"), any(), any(), any(), eq(DRIVER_ID));
        }

        @Test
        @DisplayName("已接过的单再点接单：拒绝，提示用中文状态名而不是枚举")
        void shouldRejectAlreadyPickedUp() {
            loginAs("DRIVER", DRIVER_ID);
            when(waybillMapper.selectOne(any())).thenReturn(bill("IN_TRANSIT"));

            BizException e = assertThrows(BizException.class, () -> service.pickup(WAYBILL_NO));
            assertTrue(e.getMessage().contains("运输中"),
                    "用户不该看到 IN_TRANSIT：" + e.getMessage());
            assertFalse(e.getMessage().contains("IN_TRANSIT"));
        }

        @Test
        @DisplayName("并发接单：第二个人的 update 影响 0 行，给出可操作的提示")
        void shouldReportConcurrentPickup() {
            loginAs("DRIVER", DRIVER_ID);
            when(waybillMapper.selectOne(any())).thenReturn(bill("PENDING_PICKUP"));
            // 查的时候还是待揽收，写的时候已经被别人改掉了
            when(waybillMapper.update(any(), any())).thenReturn(0);

            BizException e = assertThrows(BizException.class, () -> service.pickup(WAYBILL_NO));
            assertTrue(e.getMessage().contains("刷新"),
                    "提示要告诉用户下一步做什么：" + e.getMessage());
            // 条件更新失败时不能再写事件，否则时间线里会出现一条没发生的接单
            verify(eventWriter, never()).add(anyLong(), any(), any(), any(), any(), anyLong());
        }
    }

    @Nested
    @DisplayName("抢单：认领无主运单")
    class Grab {

        @Test
        @DisplayName("已被别人领走的单：拒绝")
        void shouldRejectTakenWaybill() {
            loginAs("DRIVER", DRIVER_ID);
            Waybill w = bill("PENDING_PICKUP");
            w.setDriverId(OTHER_DRIVER_ID);
            when(waybillMapper.selectOne(any())).thenReturn(w);

            BizException e = assertThrows(BizException.class, () -> service.grab(WAYBILL_NO));
            assertTrue(e.getMessage().contains("其他司机"), e.getMessage());
        }

        @Test
        @DisplayName("两个司机同时抢：只有一个成功，另一个收到「手慢了」")
        void shouldReportLostRace() {
            loginAs("DRIVER", DRIVER_ID);
            Waybill w = bill("PENDING_PICKUP");
            w.setDriverId(null);
            when(waybillMapper.selectOne(any())).thenReturn(w);
            // driver_id IS NULL 是并发闸门：后到的那条 update 影响 0 行
            when(waybillMapper.update(any(), any())).thenReturn(0);

            BizException e = assertThrows(BizException.class, () -> service.grab(WAYBILL_NO));
            assertTrue(e.getMessage().contains("手慢"), e.getMessage());
            verify(eventWriter, never()).add(anyLong(), any(), any(), any(), any(), anyLong());
        }

        @Test
        @DisplayName("非待揽收的单不在抢单池里：拒绝")
        void shouldRejectNonPendingWaybill() {
            loginAs("DRIVER", DRIVER_ID);
            Waybill w = bill("IN_TRANSIT");
            w.setDriverId(null);
            when(waybillMapper.selectOne(any())).thenReturn(w);

            assertThrows(BizException.class, () -> service.grab(WAYBILL_NO));
        }
    }

    @Nested
    @DisplayName("到站交付：不改状态，只写交付时间")
    class Handover {

        @Test
        @DisplayName("已到站的单可以交付，状态仍是已到站，等客户签收")
        void shouldWriteHandoverTimeWithoutChangingStatus() {
            loginAs("DRIVER", DRIVER_ID);
            Waybill w = bill("ARRIVED");
            w.setHandoverTime(null);
            when(waybillMapper.selectOne(any())).thenReturn(w);

            Map<String, Object> out = service.handover(WAYBILL_NO);

            assertEquals(true, out.get("handedOver"));
            verify(waybillMapper, times(1)).updateById(any(Waybill.class));
            // 交付写的是 DELIVER 事件，不是 SIGN —— 签收只有客户本人能做
            verify(eventWriter, times(1)).add(eq(101L), eq("DELIVER"), any(), any(), any(), eq(DRIVER_ID));
        }

        @Test
        @DisplayName("没到站就点交付：拒绝，否则站点会等一张根本不存在的货")
        void shouldRejectHandoverBeforeArrival() {
            loginAs("DRIVER", DRIVER_ID);
            when(waybillMapper.selectOne(any())).thenReturn(bill("IN_TRANSIT"));

            BizException e = assertThrows(BizException.class, () -> service.handover(WAYBILL_NO));
            assertTrue(e.getMessage().contains("到站"), e.getMessage());
        }

        @Test
        @DisplayName("重复点交付：拒绝，不能把交付时间覆盖成更晚的值")
        void shouldRejectDuplicateHandover() {
            loginAs("DRIVER", DRIVER_ID);
            Waybill w = bill("ARRIVED");
            w.setHandoverTime(LocalDateTime.now().minusHours(2));
            when(waybillMapper.selectOne(any())).thenReturn(w);

            BizException e = assertThrows(BizException.class, () -> service.handover(WAYBILL_NO));
            assertTrue(e.getMessage().contains("重复"), e.getMessage());
            verify(waybillMapper, never()).updateById(any(Waybill.class));
        }

        @Test
        @DisplayName("已签收的单再交付：拒绝")
        void shouldRejectHandoverAfterDelivered() {
            loginAs("DRIVER", DRIVER_ID);
            when(waybillMapper.selectOne(any())).thenReturn(bill("DELIVERED"));

            assertThrows(BizException.class, () -> service.handover(WAYBILL_NO));
        }
    }

    @Nested
    @DisplayName("位置上报：定位降级口径")
    class ReportLocation {

        @Test
        @DisplayName("MOCK 上报：入库留痕但不改运单，里程与进度保持原值")
        void mockPointShouldNotAffectMileageOrProgress() {
            loginAs("DRIVER", DRIVER_ID);
            Waybill w = bill("IN_TRANSIT");
            w.setDistanceDone(93_916);
            w.setProgress(78);
            when(waybillMapper.selectOne(any())).thenReturn(w);
            when(trackPointMapper.selectOne(any())).thenReturn(null);

            Map<String, Object> out = service.reportLocation(location(39.9042, 116.4074, "MOCK"));

            assertEquals(true, out.get("degraded"));
            assertEquals("MOCK", out.get("source"));
            assertEquals(0, out.get("mileage"), "没有真实基线时里程从 0 起，不能凭空累计");
            // 关键：MOCK 分支必须完全不碰 waybill —— 否则北京模拟点会把天津的车写走
            verify(waybillMapper, never()).updateById(any(Waybill.class));
            verify(trackPointMapper, times(1)).insert(any(TrackPoint.class));
        }

        @Test
        @DisplayName("真实上报：累计里程并回写进度")
        void realPointShouldAccumulateMileage() {
            loginAs("DRIVER", DRIVER_ID);
            Waybill w = bill("IN_TRANSIT");
            when(waybillMapper.selectOne(any())).thenReturn(w);

            TrackPoint base = new TrackPoint();
            base.setWaybillId(101L);
            base.setSeq(3);
            base.setLat(BigDecimal.valueOf(39.9042));
            base.setLng(BigDecimal.valueOf(116.4074));
            base.setMileage(10_000);
            base.setSource("REPORT");
            base.setReportedAt(LocalDateTime.now().minusMinutes(10));
            when(trackPointMapper.selectOne(any())).thenReturn(base);

            // 从北京天安门往北挪约 1.1 公里（10 分钟走 1.1km ≈ 6.6km/h，不会被漂移拦）
            Map<String, Object> out = service.reportLocation(location(39.9142, 116.4074, "GPS"));

            assertEquals(false, out.get("degraded"));
            assertEquals("REPORT", out.get("source"));
            int mileage = (int) out.get("mileage");
            assertTrue(mileage > 10_000, "真实位移应当累计，实际=" + mileage);
            verify(waybillMapper, times(1)).updateById(any(Waybill.class));
        }

        @Test
        @DisplayName("定位漂移：隐含时速超上限时拒绝，提示里给出距离、间隔与时速三个数")
        void shouldRejectDriftPoint() {
            loginAs("DRIVER", DRIVER_ID);
            when(waybillMapper.selectOne(any())).thenReturn(bill("IN_TRANSIT"));

            TrackPoint base = new TrackPoint();
            base.setWaybillId(101L);
            base.setSeq(3);
            base.setLat(BigDecimal.valueOf(39.9042));
            base.setLng(BigDecimal.valueOf(116.4074));
            base.setMileage(10_000);
            base.setSource("REPORT");
            base.setReportedAt(LocalDateTime.now().minusSeconds(10));
            when(trackPointMapper.selectOne(any())).thenReturn(base);

            // 10 秒内从北京跳到上海，约 1200 公里
            BizException e = assertThrows(BizException.class,
                    () -> service.reportLocation(location(31.2304, 121.4737, "GPS")));

            assertTrue(e.getMessage().contains("漂移"), e.getMessage());
            assertTrue(e.getMessage().contains("km/h"), "要给出隐含时速，否则无法判断是漂移还是客户端算错：" + e.getMessage());
            // 被拒的点不该入库，也不该推进度
            verify(trackPointMapper, never()).insert(any(TrackPoint.class));
            verify(waybillMapper, never()).updateById(any(Waybill.class));
        }

        @Test
        @DisplayName("静止抖动：10 米以下的位移不计入里程，点仍然记录")
        void shouldIgnoreSubTenMeterJitter() {
            loginAs("DRIVER", DRIVER_ID);
            when(waybillMapper.selectOne(any())).thenReturn(bill("IN_TRANSIT"));

            TrackPoint base = new TrackPoint();
            base.setWaybillId(101L);
            base.setSeq(3);
            base.setLat(BigDecimal.valueOf(39.9042));
            base.setLng(BigDecimal.valueOf(116.4074));
            base.setMileage(50_000);
            base.setSource("REPORT");
            base.setReportedAt(LocalDateTime.now().minusMinutes(1));
            when(trackPointMapper.selectOne(any())).thenReturn(base);

            // 只挪 3 米（GPS 抖动），车停一小时里程不该凭空涨两三公里
            Map<String, Object> out = service.reportLocation(location(39.90423, 116.4074, "GPS"));

            assertEquals(50_000, out.get("mileage"), "3 米位移不该计入里程");
            verify(trackPointMapper, times(1)).insert(any(TrackPoint.class));
        }

        @Test
        @DisplayName("已到站的单不再接受位置上报")
        void shouldRejectReportAfterArrival() {
            loginAs("DRIVER", DRIVER_ID);
            when(waybillMapper.selectOne(any())).thenReturn(bill("ARRIVED"));

            BizException e = assertThrows(BizException.class,
                    () -> service.reportLocation(location(39.9, 116.4, "GPS")));
            assertTrue(e.getMessage().contains("到站"), e.getMessage());
        }

        @Test
        @DisplayName("未接单就上报位置：拒绝")
        void shouldRejectReportBeforePickup() {
            loginAs("DRIVER", DRIVER_ID);
            when(waybillMapper.selectOne(any())).thenReturn(bill("PENDING_PICKUP"));

            BizException e = assertThrows(BizException.class,
                    () -> service.reportLocation(location(39.9, 116.4, "GPS")));
            assertTrue(e.getMessage().contains("运输中"), e.getMessage());
        }

        @Test
        @DisplayName("MOCK 点不参与算法口径：isMock 只认 source=MOCK")
        void isMockShouldOnlyMatchMockSource() {
            TrackPoint mock = new TrackPoint();
            mock.setSource("MOCK");
            assertTrue(CarrierService.isMock(mock));

            for (String s : new String[]{"GPS", "REPORT", "SIM", null}) {
                TrackPoint p = new TrackPoint();
                p.setSource(s);
                assertFalse(CarrierService.isMock(p), "source=" + s + " 不应判为降级点");
            }
            assertFalse(CarrierService.isMock(null));
        }
    }

    @Nested
    @DisplayName("任务列表口径")
    class TaskList {

        @Test
        @DisplayName("已到站的单归在「进行中」页签：单子没结束，司机得找得到")
        void arrivedWaybillStaysInRunningTab() {
            loginAs("DRIVER", DRIVER_ID);
            Waybill arrived = bill("ARRIVED");
            arrived.setHandoverTime(null);
            when(waybillMapper.selectList(any())).thenReturn(java.util.List.of(arrived));
            when(petProfileMapper.selectById(5L)).thenReturn(new PetProfile());

            Map<String, Object> out = service.tasks("RUNNING");
            @SuppressWarnings("unchecked")
            java.util.List<Map<String, Object>> list = (java.util.List<Map<String, Object>>) out.get("list");

            assertEquals(1, list.size(), "已到站待交付的单应在「进行中」里");
            assertEquals("待交付", list.get(0).get("statusText"));
        }

        @Test
        @DisplayName("已交付待签收的单，措辞与未交付的不同")
        void handedOverWaybillHasDifferentText() {
            loginAs("DRIVER", DRIVER_ID);
            Waybill arrived = bill("ARRIVED");
            arrived.setHandoverTime(LocalDateTime.now());
            when(waybillMapper.selectList(any())).thenReturn(java.util.List.of(arrived));
            when(petProfileMapper.selectById(5L)).thenReturn(new PetProfile());

            Map<String, Object> out = service.tasks(null);
            @SuppressWarnings("unchecked")
            java.util.List<Map<String, Object>> list = (java.util.List<Map<String, Object>>) out.get("list");

            assertEquals("已交付 · 待客户签收", list.get(0).get("statusText"));
        }
    }
}
