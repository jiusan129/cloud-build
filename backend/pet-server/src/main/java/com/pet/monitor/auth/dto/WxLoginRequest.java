package com.pet.monitor.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 微信授权登录：code 来自 wx.login */
@Data
public class WxLoginRequest {

    @NotBlank(message = "缺少微信登录凭证 code")
    private String code;

    /** 小程序端可记住上次的 openid 直接复用，省一次 code2session */
    private String openid;
}
