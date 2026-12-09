package com.pet.monitor.domain.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 派单请求（管理员）。
 *
 * driverId 允许为空 —— 那就是「收回派单」：把运单退回待接单池，
 * 让司机端重新抢，或改派给别人。用一个接口表达三种动作（指派 / 改派 / 收回），
 * 而不是拆成 assign / reassign / unassign 三个入口，前端只需要一个弹层。
 */
@Data
public class WaybillAssignRequest {

    @NotNull(message = "缺少运单 id")
    private Long waybillId;

    /** 目标司机；传 null 表示收回派单 */
    private Long driverId;
}
