package com.pet.monitor.domain.dto;

import lombok.Data;

/**
 * 管理员录入 / 编辑员工档案。
 *
 * 这里刻意没有手机号：手机号属于账号（sys_user），而员工在「认领」之前还没有账号，
 * 录一个用不上的手机号只会让列表里出现一份对不上的数据。
 */
@Data
public class StaffSaveRequest {

    private Long id;

    private String workNo;

    /** 6 位数字；留空由服务端生成 */
    private String bindCode;

    /** DRIVER / CS / ADMIN，不允许 OWNER */
    private String roleCode;

    private String realName;

    private String dept;

    private String remark;
}
