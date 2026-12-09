package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.auth.AuthService;
import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.auth.vo.UserVO;
import com.pet.monitor.domain.entity.AlarmRecord;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.mapper.AlarmRecordMapper;
import com.pet.monitor.mapper.SysUserMapper;
import com.pet.monitor.mapper.WaybillMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 「我的」页资料。
 *
 * 三个统计位是随角色变的：客户看运单数，司机看任务数，客服看工单数，
 * 管理员看平台总量。所以不在 VO 里写死字段，而是返回 {stats, statLabels}，
 * 前端 for 循环渲染即可 —— 加角色不用改页面。
 */
@Service
@RequiredArgsConstructor
public class ProfileService {

    private final AuthService authService;
    private final WaybillMapper waybillMapper;
    private final SysUserMapper sysUserMapper;
    private final AlarmRecordMapper alarmRecordMapper;

    public UserVO profile() {
        UserVO vo = authService.currentUser();
        LoginUser me = UserContext.required();
        Map<String, Object> stats = new LinkedHashMap<>();
        List<UserVO.StatLabel> labels = new ArrayList<>();

        switch (me.getRole() == null ? "" : me.getRole()) {
            case "OWNER" -> {
                long total = waybillMapper.selectCount(Wrappers.<Waybill>lambdaQuery()
                        .eq(Waybill::getOwnerId, me.getId()));
                long inTransit = waybillMapper.selectCount(Wrappers.<Waybill>lambdaQuery()
                        .eq(Waybill::getOwnerId, me.getId())
                        .in(Waybill::getStatus, WaybillStatus.IN_TRANSIT, WaybillStatus.ARRIVED));
                // 告警表没有 owner_id，走与告警列表同一条平铺查询，口径必然一致
                int alarms = alarmRecordMapper.selectFlat(null, false, me.getId(), null, null).size();
                stats.put("totalWaybill", total);
                stats.put("inTransit", inTransit);
                stats.put("alarmCount", alarms);
                labels.add(new UserVO.StatLabel("totalWaybill", "累计运单"));
                labels.add(new UserVO.StatLabel("inTransit", "运输中"));
                labels.add(new UserVO.StatLabel("alarmCount", "待处理告警"));
            }
            case "DRIVER" -> {
                long totalTask = waybillMapper.selectCount(Wrappers.<Waybill>lambdaQuery()
                        .eq(Waybill::getDriverId, me.getId()));
                long running = waybillMapper.selectCount(Wrappers.<Waybill>lambdaQuery()
                        .eq(Waybill::getDriverId, me.getId())
                        .in(Waybill::getStatus, WaybillStatus.IN_TRANSIT, WaybillStatus.ARRIVED));
                long todayDone = waybillMapper.selectCount(Wrappers.<Waybill>lambdaQuery()
                        .eq(Waybill::getDriverId, me.getId())
                        .eq(Waybill::getStatus, WaybillStatus.DELIVERED)
                        .ge(Waybill::getDeliveredTime, LocalDate.now().atStartOfDay()));
                stats.put("totalTask", totalTask);
                stats.put("running", running);
                stats.put("todayDone", todayDone);
                labels.add(new UserVO.StatLabel("totalTask", "累计任务"));
                labels.add(new UserVO.StatLabel("running", "进行中"));
                labels.add(new UserVO.StatLabel("todayDone", "今日完成"));
            }
            case "CS" -> {
                long totalTicket = alarmRecordMapper.selectCount(null);
                long pending = alarmRecordMapper.selectCount(Wrappers.<AlarmRecord>lambdaQuery()
                        .eq(AlarmRecord::getHandled, false));
                long todayDone = alarmRecordMapper.selectCount(Wrappers.<AlarmRecord>lambdaQuery()
                        .eq(AlarmRecord::getHandled, true)
                        .ge(AlarmRecord::getHandleTime, LocalDate.now().atStartOfDay()));
                stats.put("totalTicket", totalTicket);
                stats.put("pending", pending);
                stats.put("todayDone", todayDone);
                labels.add(new UserVO.StatLabel("totalTicket", "累计工单"));
                labels.add(new UserVO.StatLabel("pending", "待处理"));
                labels.add(new UserVO.StatLabel("todayDone", "今日已办"));
            }
            default -> {
                long totalUser = sysUserMapper.selectCount(null);
                long totalWaybill = waybillMapper.selectCount(null);
                long totalCarrier = sysUserMapper.selectCount(Wrappers.<com.pet.monitor.domain.entity.SysUser>lambdaQuery()
                        .eq(com.pet.monitor.domain.entity.SysUser::getRoleCode, "DRIVER"));
                stats.put("totalUser", totalUser);
                stats.put("totalWaybill", totalWaybill);
                stats.put("totalCarrier", totalCarrier);
                labels.add(new UserVO.StatLabel("totalUser", "系统用户"));
                labels.add(new UserVO.StatLabel("totalWaybill", "累计运单"));
                labels.add(new UserVO.StatLabel("totalCarrier", "承运司机"));
            }
        }

        vo.setStats(stats);
        vo.setStatLabels(labels);
        return vo;
    }
}
