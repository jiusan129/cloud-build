package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.domain.entity.AlarmRecord;
import com.pet.monitor.domain.entity.Message;
import com.pet.monitor.domain.entity.SysUser;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.domain.entity.WaybillEvent;
import com.pet.monitor.domain.vo.AlarmListVO;
import com.pet.monitor.domain.vo.AlarmVO;
import com.pet.monitor.domain.vo.WaybillListVO;
import com.pet.monitor.mapper.AlarmRecordMapper;
import com.pet.monitor.mapper.MessageMapper;
import com.pet.monitor.mapper.SysUserMapper;
import com.pet.monitor.mapper.WaybillEventMapper;
import com.pet.monitor.mapper.WaybillMapper;
import com.pet.monitor.auth.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 端首页聚合。
 *
 * 三个首页原本都由 mock 直接拼假数据，这里改成真查库：
 * 能算的都算（条数、运费、平均响应时长），算不出来的（在线时长这类客户端行为）
 * 用可解释的近似口径，宁可写清口径也不要编一个好看的固定值。
 */
@Service
@RequiredArgsConstructor
public class HomeService {

    private final WaybillMapper waybillMapper;
    private final AlarmRecordMapper alarmRecordMapper;
    private final MessageMapper messageMapper;
    private final WaybillEventMapper waybillEventMapper;
    private final SysUserMapper sysUserMapper;
    private final WaybillService waybillService;
    private final AlarmService alarmService;
    private final CarrierService carrierService;
    private final AuthService authService;

    /** 客户端/通用首页：在途运单 + 概览数字 + 最近一条未处理告警 */
    public Map<String, Object> overview() {
        LoginUser me = UserContext.required();
        Long ownerId = "OWNER".equals(me.getRole()) ? me.getId() : null;
        Long driverId = "DRIVER".equals(me.getRole()) ? me.getId() : null;

        WaybillListVO running = waybillService.list(WaybillStatus.IN_TRANSIT, 1, 10, null);
        AlarmListVO alarms = alarmService.list(null, Boolean.FALSE, Boolean.TRUE);

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("total", count(ownerId, driverId, null));
        stats.put("inTransit", running.getTotal());
        stats.put("pendingPickup", count(ownerId, driverId, WaybillStatus.PENDING_PICKUP));
        stats.put("delivered", count(ownerId, driverId, WaybillStatus.DELIVERED));
        stats.put("unhandledAlarm", alarms.getUnhandled());
        stats.put("unreadMessage", messageMapper.selectCount(Wrappers.<Message>lambdaQuery()
                .eq(Message::getUserId, me.getId())
                .eq(Message::getIsRead, false)));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("inTransit", running.getList());
        out.put("stats", stats);
        out.put("latestAlarm", alarms.getList().isEmpty() ? null : alarms.getList().get(0));
        return out;
    }

    /** 司机工作台：待接单 / 进行中 / 本人运单的未处理告警 + 三项数字 */
    public Map<String, Object> driverHome() {
        LoginUser me = UserContext.required();
        Map<String, Object> tasks = carrierService.tasks("ALL");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> all = (List<Map<String, Object>>) tasks.get("list");

        List<Map<String, Object>> pending = new ArrayList<>();
        List<Map<String, Object>> running = new ArrayList<>();
        for (Map<String, Object> t : all) {
            if ("PENDING".equals(t.get("status"))) {
                pending.add(t);
            } else {
                running.add(t);
            }
        }
        List<AlarmVO> alarms = alarmService.list(null, Boolean.FALSE, Boolean.TRUE).getList();

        LocalDate today = LocalDate.now();
        LocalDateTime dayStart = today.atStartOfDay();
        List<Waybill> todayDone = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getDriverId, me.getId())
                .eq(Waybill::getStatus, WaybillStatus.DELIVERED)
                .ge(Waybill::getDeliveredTime, dayStart));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("user", authService.currentUser());
        out.put("todayStats", tasks.get("todayStats"));
        out.put("pending", pending);
        out.put("running", running);
        out.put("alarms", alarms);
        out.put("mileage", mileageOf(todayDone));
        long onlineSec = onlineSeconds(me.getId(), dayStart);
        // 同时给秒数与小时数：前端不足 1 小时时按分钟显示，避免一直停在 0.0h
        out.put("onlineSeconds", onlineSec);
        out.put("onlineHours", BigDecimal.valueOf(onlineSec)
                .divide(BigDecimal.valueOf(3600), 1, RoundingMode.HALF_UP));
        out.put("onTimeRate", onTimeRate(me.getId()));
        return out;
    }

    /** 客服工作台：工单池 + 今日处理量 + 平均响应时长 */
    public Map<String, Object> csHome() {
        LoginUser me = UserContext.required();
        if (!"CS".equals(me.getRole()) && !"ADMIN".equals(me.getRole())) {
            throw new com.pet.monitor.common.BizException(403, "仅客服与管理员可以查看工单台");
        }
        AlarmListVO pending = alarmService.list(null, Boolean.FALSE, null);
        AlarmListVO handled = alarmService.list(null, Boolean.TRUE, null);

        long critical = pending.getList().stream().filter(a -> "CRITICAL".equals(a.getLevel())).count();
        LocalDateTime dayStart = LocalDate.now().atStartOfDay();
        long todayDone = alarmRecordMapper.selectCount(Wrappers.<AlarmRecord>lambdaQuery()
                .eq(AlarmRecord::getHandlerId, me.getId())
                .ge(AlarmRecord::getHandleTime, dayStart));

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("pending", pending.getTotal());
        stats.put("critical", critical);
        stats.put("todayDone", todayDone);
        stats.put("avgResp", avgResponseMinutes());

        List<AlarmVO> recent = handled.getList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("user", authService.currentUser());
        out.put("stats", stats);
        out.put("tickets", pending.getList());
        out.put("recentHandled", recent.subList(0, Math.min(3, recent.size())));
        return out;
    }

    /* ------------------------------ 内部 ------------------------------ */

    private long count(Long ownerId, Long driverId, String status) {
        return waybillMapper.selectCount(Wrappers.<Waybill>lambdaQuery()
                .eq(ownerId != null, Waybill::getOwnerId, ownerId)
                .eq(driverId != null, Waybill::getDriverId, driverId)
                .eq(status != null, Waybill::getStatus, status));
    }

    /** 今日完成单的总里程（km），从运单的 distance_done 累加，不再另存一份统计表 */
    private BigDecimal mileageOf(List<Waybill> bills) {
        int meters = bills.stream()
                .map(w -> w.getDistanceDone() == null ? 0 : w.getDistanceDone())
                .reduce(0, Integer::sum);
        return BigDecimal.valueOf(meters).divide(BigDecimal.valueOf(1000), 1, RoundingMode.HALF_UP);
    }

    /**
     * 当日在线秒数：优先用客户端心跳累加的 `sys_user.online_seconds`（口径最准），
     * 心跳还没上报过（老账号 / 刚登录还没到第一个周期）时，
     * 退回「今天第一条运单事件到现在」这个近似值，保证页面不是一直 0。
     */
    private long onlineSeconds(Long driverId, LocalDateTime dayStart) {
        SysUser driver = sysUserMapper.selectById(driverId);
        if (driver != null && LocalDate.now().equals(driver.getOnlineDate())
                && driver.getOnlineSeconds() != null && driver.getOnlineSeconds() > 0) {
            return driver.getOnlineSeconds();
        }
        List<Long> ids = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                        .eq(Waybill::getDriverId, driverId)
                        .select(Waybill::getId))
                .stream().map(Waybill::getId).toList();
        if (ids.isEmpty()) {
            return 0;
        }
        WaybillEvent first = waybillEventMapper.selectOne(Wrappers.<WaybillEvent>lambdaQuery()
                .in(WaybillEvent::getWaybillId, ids)
                .ge(WaybillEvent::getEventTime, dayStart)
                .orderByAsc(WaybillEvent::getEventTime)
                .last("LIMIT 1"));
        if (first == null) {
            return 0;
        }
        return Math.max(0, Duration.between(first.getEventTime(), LocalDateTime.now()).toSeconds());
    }

    /** 准时率：已签收且未超承诺时间的单占比（百分比，保留 1 位） */
    private BigDecimal onTimeRate(Long driverId) {
        List<Waybill> done = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                .eq(Waybill::getDriverId, driverId)
                .eq(Waybill::getStatus, WaybillStatus.DELIVERED));
        if (done.isEmpty()) {
            return BigDecimal.valueOf(100.0);
        }
        long onTime = done.stream()
                .filter(w -> w.getEstimateTime() == null || w.getDeliveredTime() == null
                        || !w.getDeliveredTime().isAfter(w.getEstimateTime()))
                .count();
        return BigDecimal.valueOf(onTime * 100.0 / done.size()).setScale(1, RoundingMode.HALF_UP);
    }

    /** 平均响应时长（分钟）：handle_time - alarm_time，只统计已处理的告警 */
    private BigDecimal avgResponseMinutes() {
        List<AlarmRecord> handled = alarmRecordMapper.selectList(Wrappers.<AlarmRecord>lambdaQuery()
                .eq(AlarmRecord::getHandled, true));
        if (handled.isEmpty()) {
            return BigDecimal.ZERO;
        }
        long totalSec = 0;
        int n = 0;
        for (AlarmRecord a : handled) {
            if (a.getAlarmTime() == null || a.getHandleTime() == null) {
                continue;
            }
            long sec = Duration.between(a.getAlarmTime(), a.getHandleTime()).getSeconds();
            if (sec >= 0) {
                totalSec += sec;
                n++;
            }
        }
        return n == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(totalSec / 60.0 / n).setScale(1, RoundingMode.HALF_UP);
    }
}
