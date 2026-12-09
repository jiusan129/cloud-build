package com.pet.monitor.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 告警处理：id + 处理说明。处理人取自登录态，不接受前端传，避免冒名 */
@Data
public class AlarmHandleRequest {

    @NotNull(message = "请指定要处理的告警")
    private Long id;

    @NotBlank(message = "请填写处理说明")
    @Size(max = 200, message = "处理说明不能超过 200 字")
    private String note;
}
