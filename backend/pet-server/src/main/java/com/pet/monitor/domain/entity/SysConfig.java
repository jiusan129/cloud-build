package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * sys_config 系统参数。
 * 阈值放库里的意义：管理员调温区上限不用改代码、不用重启，
 * 而告警记录里存的是「触发当时」的阈值快照，改参数不会污染历史。
 */
@Data
@TableName("sys_config")
public class SysConfig {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String cfgKey;

    private String cfgValue;

    private String cfgGroup;

    private String valueType;

    private String remark;
}
