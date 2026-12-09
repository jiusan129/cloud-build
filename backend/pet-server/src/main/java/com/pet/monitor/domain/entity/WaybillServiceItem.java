package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

/** waybill_service 增值服务明细，service_name/price 是下单时的快照 */
@Data
@TableName("waybill_service")
public class WaybillServiceItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long waybillId;

    private String serviceCode;

    private String serviceName;

    private BigDecimal price;
}
