package com.pet.monitor.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/** 交接签收：运单 id 或运单号二选一，健康检查项按页面上的 key 传（spirit/injury/temp/eat） */
@Data
public class SignSubmitRequest {

    private Long waybillId;

    private String waybillNo;

    @NotBlank(message = "请填写签收人姓名")
    @Size(max = 50, message = "签收人姓名过长")
    private String signName;

    private List<String> checks;

    private Integer photoCount;

    @Size(max = 200, message = "备注不能超过 200 字")
    private String remark;
}
