package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** waybill_route 规划路径：运单的途经点序列，OFF_ROUTE 判定与沿路推进都依赖它 */
@Data
@TableName("waybill_route")
public class WaybillRoute {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long waybillId;

    /** 从 1 开始，按行进顺序 */
    private Integer seq;

    /** 起点 / 途经城市 / 终点 */
    private String name;

    private BigDecimal lng;

    private BigDecimal lat;

    /** 距上一个节点的里程，起点为 0 */
    private BigDecimal legKm;

    /** 从起点累计里程，用来把 distance_done 直接映射成路径上的位置 */
    private BigDecimal cumulativeKm;

    private LocalDateTime plannedAt;

    private LocalDateTime createdAt;
}
