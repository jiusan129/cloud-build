package com.pet.monitor.auth;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 从 token 里解出来的登录态，放进 ThreadLocal 供 service 取用 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LoginUser {

    private Long id;
    private String role;
    private String account;
    private String nickname;
}
