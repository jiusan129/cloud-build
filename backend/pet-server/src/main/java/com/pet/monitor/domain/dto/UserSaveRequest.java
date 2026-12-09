package com.pet.monitor.domain.dto;

import lombok.Data;

/**
 * 管理员新增 / 编辑账号。
 *
 * id 为空是新增，有值是编辑；编辑时 password 留空表示「不改密码」，
 * 这样前端保存资料不必每次都要用户重输密码。
 */
@Data
public class UserSaveRequest {

    private Long id;

    private String account;

    /** 明文，服务端用 DelegatingPasswordEncoder 加密后入库 */
    private String password;

    private String nickname;

    private String realName;

    private String phone;

    private String roleCode;

    /** ACTIVE / DISABLED，新增默认 ACTIVE */
    private String status;

    private String workNo;

    private String dept;

    private String plateNo;

    /** 车型，仅司机填；详情页「承运信息」展示 */
    private String vehicleModel;

    /** 温区，仅司机填；如 10~28℃ 恒温 */
    private String tempControl;

    private String title;

    private String memberLevel;

    private Integer points;
}
