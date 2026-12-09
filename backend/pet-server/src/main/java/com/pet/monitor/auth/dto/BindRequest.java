package com.pet.monitor.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 员工首次绑定工作身份 */
@Data
public class BindRequest {

    @NotBlank(message = "登录已过期，请重新微信授权登录")
    private String openid;

    @NotBlank(message = "请输入工号")
    private String workNo;

    @NotBlank(message = "请输入绑定码")
    private String bindCode;
}
