package com.pet.monitor.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/** 账号密码登录（Web 管理端 / 答辩备用入口） */
@Data
public class PasswordLoginRequest {

    @NotBlank(message = "请输入账号")
    private String account;

    @NotBlank(message = "请输入密码")
    private String password;

    /** 可选：限定入口角色，防止拿司机账号登客户端 */
    private String role;
}
