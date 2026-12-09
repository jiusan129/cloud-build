package com.pet.monitor.auth.vo;

import lombok.Data;

/** 登录返回：token + 角色 + 用户 + 是否已绑定员工身份 */
@Data
public class LoginVO {

    private String token;
    private String role;
    private UserVO user;
    private String openid;
    private Boolean bound;

    /** 刚完成工号绑定（前端据此提示「绑定成功」） */
    private Boolean justBound;
}
