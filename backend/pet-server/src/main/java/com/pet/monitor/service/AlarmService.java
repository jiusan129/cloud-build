package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.common.BizException;
import com.pet.monitor.domain.dto.AlarmFlat;
import com.pet.monitor.domain.dto.AlarmHandleRequest;
import com.pet.monitor.domain.entity.AlarmRecord;
import com.pet.monitor.domain.entity.EnvSample;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.domain.vo.AlarmListVO;
import com.pet.monitor.domain.vo.AlarmVO;
import com.pet.monitor.mapper.AlarmRecordMapper;
import com.pet.monitor.mapper.EnvSampleMapper;
import com.pet.monitor.mapper.WaybillMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 告警查询与处理：列表按「未处理 → 严重程度 → 时间倒序」排，与客服工单池的操作顺序一致 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AlarmService {

    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");
    private static final Map<String, String> LEVEL_TEXT = Map.of(
            "CRITICAL", "严重",
            "WARNING", "警告",
            "INFO", "提示");
    private static final Map<String, String> TYPE_TEXT = Map.of(
            "TEMP_HIGH", "舱内温度过高",
            "TEMP_WARN", "舱内温度偏高",
            "SHOCK", "剧烈震动",
            "STILL", "长时间静止",
            "OFF_ROUTE", "偏离规划路线",
            "TIMEOUT", "预计送达超时");
    private static final Map<String, String> ROLE_TEXT = Map.of(
            "OWNER", "客户端",
            "DRIVER", "司机端",
            "CS", "客服端",
            "ADMIN", "管理员端");

    private final AlarmRecordMapper alarmRecordMapper;
    private final EnvSampleMapper envSampleMapper;
    private final WaybillMapper waybillMapper;

    /**
     * @param level         严重程度
     * @param handled       处理状态；null 不限
     * @param onlyUnhandled 前端「仅看未处理」开关，true 时等价于 handled=false
     */
    public AlarmListVO list(String level, Boolean handled, Boolean onlyUnhandled) {
        LoginUser me = UserContext.required();
        Long ownerId = "OWNER".equals(me.getRole()) ? me.getId() : null;
        Long driverId = "DRIVER".equals(me.getRole()) ? me.getId() : null;
        Boolean handledFilter = Boolean.TRUE.equals(onlyUnhandled) ? Boolean.FALSE : handled;

        List<AlarmVO> rows = alarmRecordMapper.selectFlat(level, handledFilter, ownerId, driverId, null)
                .stream()
                .map(a -> toVO(a, false))
                .collect(Collectors.toList());

        // 未处理数忽略 handled 过滤，只跟当前等级与角色隔离走：
        // 否则点开「仅看未处理」时页头红点会掉到 0，看起来像一下子全处理完了
        int unhandled = alarmRecordMapper.selectFlat(level, Boolean.FALSE, ownerId, driverId, null).size();
        return AlarmListVO.of(rows, unhandled);
    }

    public AlarmVO detail(Long id) {
        List<AlarmFlat> list = alarmRecordMapper.selectFlat(null, null, null, null, id);
        if (list.isEmpty()) {
            throw new BizException(404, "告警不存在");
        }
        AlarmFlat flat = list.get(0);
        checkReadable(flat);
        return toVO(flat, true);
    }

    /**
     * 处理告警。
     *
     * 只有客服与管理员有这个权限：客户端与司机是「被告知方」，自己把自己的告警点掉
     * 就等于既当运动员又当裁判，工单池会失去意义。
     *
     * 更新语句带上 handled = 0 的条件：两个坐席同时点「标记处理」时只有一个能成功，
     * 后到的那个收到「已被处理」的提示，而不是把前一个人的处理说明覆盖掉。
     */
    @Transactional(rollbackFor = Exception.class)
    public AlarmVO handle(AlarmHandleRequest req) {
        LoginUser me = UserContext.required();
        if (!"CS".equals(me.getRole()) && !"ADMIN".equals(me.getRole())) {
            throw new BizException(403, "仅客服与管理员可以处理告警");
        }
        AlarmRecord alarm = alarmRecordMapper.selectById(req.getId());
        if (alarm == null) {
            throw new BizException(404, "告警不存在");
        }

        LocalDateTime now = LocalDateTime.now();
        AlarmRecord patch = new AlarmRecord();
        patch.setHandled(true);
        patch.setHandlerId(me.getId());
        patch.setHandlerName(me.getNickname() + "（" + ROLE_TEXT.getOrDefault(me.getRole(), me.getRole()) + "）");
        patch.setHandleNote(req.getNote().trim());
        patch.setHandleTime(now);

        int rows = alarmRecordMapper.update(patch,
                Wrappers.<AlarmRecord>lambdaUpdate()
                        .eq(AlarmRecord::getId, alarm.getId())
                        .eq(AlarmRecord::getHandled, false));
        if (rows == 0) {
            AlarmRecord latest = alarmRecordMapper.selectById(alarm.getId());
            String who = latest == null || latest.getHandlerName() == null ? "他人" : latest.getHandlerName();
            throw new BizException("该告警已被「" + who + "」处理，请刷新列表");
        }

        log.info("告警已处理: id={}, waybillId={}, handler={}, note={}",
                alarm.getId(), alarm.getWaybillId(), patch.getHandlerName(), patch.getHandleNote());
        return detail(alarm.getId());
    }

    /** 读权限：客户端/司机只能看自己单子上的告警；客服与管理员看全量 */
    private void checkReadable(AlarmFlat flat) {
        LoginUser me = UserContext.required();
        if (!"OWNER".equals(me.getRole()) && !"DRIVER".equals(me.getRole())) {
            return;
        }
        Waybill w = waybillMapper.selectById(flat.getWaybillId());
        if (w == null) {
            throw new BizException(404, "告警对应的运单不存在");
        }
        if ("OWNER".equals(me.getRole()) && !me.getId().equals(w.getOwnerId())) {
            throw new BizException(403, "无权查看该告警");
        }
        if ("DRIVER".equals(me.getRole()) && !me.getId().equals(w.getDriverId())) {
            throw new BizException(403, "该告警不属于你的运单");
        }
    }

    private AlarmVO toVO(AlarmFlat a, boolean withSnippet) {
        AlarmVO vo = new AlarmVO();
        vo.setId(a.getId());
        vo.setWaybillNo(a.getWaybillNo());
        vo.setPetName(a.getPetName());
        vo.setLevel(a.getLevel());
        vo.setLevelText(LEVEL_TEXT.getOrDefault(a.getLevel(), a.getLevel()));
        vo.setType(a.getRuleCode());
        vo.setTypeText(TYPE_TEXT.getOrDefault(a.getRuleCode(), a.getTitle()));
        vo.setTitle(a.getTitle());
        vo.setDesc(a.getDescription());
        vo.setTime(a.getAlarmTime());
        vo.setHandled(Boolean.TRUE.equals(a.getHandled()));
        vo.setHandler(a.getHandlerName());
        vo.setHandleNote(a.getHandleNote());
        vo.setHandleTime(a.getHandleTime());

        AlarmVO.Rule rule = new AlarmVO.Rule();
        rule.setName(a.getRuleName());
        rule.setExpression(a.getRuleExpression());
        rule.setThreshold(a.getThresholdValue() == null ? null : stripZero(a.getThresholdValue()) + unitOf(a.getRuleCode()));
        rule.setActual(a.getActualValue());
        vo.setRule(rule);

        if (withSnippet) {
            vo.setEnvSnippet(snippet(a));
        }
        return vo;
    }

    /**
     * 告警详情页的曲线上下文：取该运单最近 14 条采样。
     * 温度类告警画温度、震动类画震动，其余用温度兜底（页面只做氛围参考）。
     */
    private AlarmVO.EnvSnippet snippet(AlarmFlat a) {
        Long waybillId = a.getWaybillId();
        List<EnvSample> samples = envSampleMapper.selectList(
                Wrappers.<EnvSample>lambdaQuery()
                        .eq(EnvSample::getWaybillId, waybillId)
                        .orderByDesc(EnvSample::getSampledAt)
                        .last("LIMIT 14"));
        if (samples.isEmpty()) {
            return null;
        }
        samples = new ArrayList<>(samples);
        java.util.Collections.reverse(samples);

        String code = a.getRuleCode() == null ? "" : a.getRuleCode();
        boolean isShock = "SHOCK".equals(code);
        AlarmVO.EnvSnippet s = new AlarmVO.EnvSnippet();
        List<String> labels = new ArrayList<>();
        List<Double> values = new ArrayList<>();
        for (EnvSample e : samples) {
            labels.add(e.getSampledAt().format(HHMM));
            BigDecimal v = isShock ? e.getShock() : e.getTemperature();
            values.add(v == null ? null : v.doubleValue());
        }
        s.setLabels(labels);
        s.setValues(values);
        s.setThreshold(a.getThresholdValue() == null ? null : a.getThresholdValue().doubleValue());
        s.setUnit(isShock ? "g" : "℃");
        return s;
    }

    private String stripZero(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }

    private String unitOf(String code) {
        if (code == null) {
            return "";
        }
        if (code.startsWith("TEMP")) {
            return "℃";
        }
        if ("SHOCK".equals(code)) {
            return "g";
        }
        return "";
    }
}
