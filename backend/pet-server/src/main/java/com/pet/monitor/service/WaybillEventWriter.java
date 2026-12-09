package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.domain.entity.WaybillEvent;
import com.pet.monitor.mapper.WaybillEventMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 运单事件（时间线）的唯一写入口。
 *
 * 事件表是「只追加」的：谁在什么时候干了什么，靠 sort_no 排顺序。
 * 之前这段逻辑在 WaybillService / CarrierService 里各写了一份，派单又要用第三次，
 * 干脆收成一个组件 —— 也避免两个地方算 sort_no 的口径跑偏。
 */
@Component
@RequiredArgsConstructor
public class WaybillEventWriter {

    private final WaybillEventMapper waybillEventMapper;

    public void add(Long waybillId, String type, String title, String desc,
                    LocalDateTime time, Long operatorId) {
        long count = waybillEventMapper.selectCount(
                Wrappers.<WaybillEvent>lambdaQuery().eq(WaybillEvent::getWaybillId, waybillId));
        WaybillEvent e = new WaybillEvent();
        e.setWaybillId(waybillId);
        e.setEventType(type);
        e.setTitle(title);
        e.setDescription(desc);
        e.setEventTime(time == null ? LocalDateTime.now() : time);
        e.setOperatorId(operatorId);
        e.setSortNo((int) count + 1);
        waybillEventMapper.insert(e);
    }
}
