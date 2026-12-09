package com.pet.monitor.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 取消运单：id 接受数字主键或运单号，兼容列表页与详情页两种入参 */
@Data
public class WaybillCancelRequest {

    @NotBlank(message = "请指定要取消的运单")
    private String id;

    @Size(max = 100, message = "取消原因不能超过 100 字")
    private String reason;
}
