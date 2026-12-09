package com.pet.monitor.domain.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 只带一个主键的请求体（删除、启停这类操作共用） */
@Data
public class IdRequest {

    @NotNull(message = "缺少业务主键")
    private Long id;
}
