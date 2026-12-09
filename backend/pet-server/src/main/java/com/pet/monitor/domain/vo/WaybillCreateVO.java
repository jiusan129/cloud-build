package com.pet.monitor.domain.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 下单结果：只回下单页真正要用的几个字段，运单详情走 /waybill/detail */
@Data
public class WaybillCreateVO {

    private Long id;

    private String waybillNo;

    private String status;

    private String statusText;

    /** 服务端重算后的运费，前端以这个为准回显 */
    private BigDecimal fee;

    /** 实际入库的承诺送达时间（可能由里程估算得出） */
    private LocalDateTime estimateTime;

    /** 距送达还有多少分钟，详情页倒计时直接用 */
    private Long etaMinutes;
}
