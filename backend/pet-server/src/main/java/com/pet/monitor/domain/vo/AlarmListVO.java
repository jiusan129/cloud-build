package com.pet.monitor.domain.vo;

import lombok.Data;

import java.util.List;

/**
 * 告警列表响应。
 * 前端页面同时要三样东西：当前筛选后的行、总数、未处理数（页头红点），
 * 所以这里是对象而不是裸数组 —— 与 mock 的返回结构保持一致，切 server 时页面不用改。
 */
@Data
public class AlarmListVO {

    private List<AlarmVO> list;

    private int total;

    /** 未处理数按「筛选前的全量」统计，切到「仅看未处理」时红点不会自己变 0 */
    private int unhandled;

    public static AlarmListVO of(List<AlarmVO> list, int unhandled) {
        AlarmListVO vo = new AlarmListVO();
        vo.setList(list);
        vo.setTotal(list.size());
        vo.setUnhandled(unhandled);
        return vo;
    }
}
