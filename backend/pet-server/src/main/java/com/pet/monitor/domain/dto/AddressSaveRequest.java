package com.pet.monitor.domain.dto;

import lombok.Data;

/** 地址簿新增/编辑入参；id 为空表示新增 */
@Data
public class AddressSaveRequest {

    private Long id;

    private String contact;

    private String phone;

    private String city;

    private String detail;

    private Boolean isDefault;
}
