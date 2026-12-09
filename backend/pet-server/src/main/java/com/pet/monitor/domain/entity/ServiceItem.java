package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

/**
 * service_item 增值服务字典。
 *
 * 下单时只拿它当「价目表」用：真正的金额会连同名称一起抄进 waybill_service，
 * 之后管理员把恒温舱从 40 调到 50，历史运单的明细仍然是 40。
 */
@Data
@TableName("service_item")
public class ServiceItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String code;

    private String name;

    private BigDecimal price;

    private String description;

    private Boolean enabled;

    private Integer sortNo;
}
