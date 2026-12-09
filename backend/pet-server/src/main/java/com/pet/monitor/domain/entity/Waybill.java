package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * waybill 运单主表。
 * 注意 from_/to_ 四组字段是下单时的地址快照，不引用 user_address ——
 * 纠纷场景要能自证「当时是这么填的」，地址簿改了不能影响历史运单。
 */
@Data
@TableName("waybill")
public class Waybill {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String waybillNo;

    private Long ownerId;

    private Long petId;

    /** 司机 ID：派单即赋值，接单/拒单记在 waybill_event，不单独建任务表 */
    private Long driverId;

    private String status;

    private String fromCity;

    private String fromDetail;

    private String fromContact;

    private String fromPhone;

    private String toCity;

    private String toDetail;

    private String toContact;

    private String toPhone;

    private BigDecimal fee;

    private BigDecimal baseFee;

    private Integer distanceTotal;

    private Integer distanceDone;

    private Integer progress;

    private LocalDateTime estimateTime;

    private LocalDateTime pickupTime;

    private LocalDateTime deliveredTime;

    /** 到站交付时间：司机把宠物交接给站点/客户的那一刻，与「客户签收」(deliveredTime) 是两个动作 */
    private LocalDateTime handoverTime;

    private LocalDateTime cancelTime;

    private String cancelReason;

    private String remark;

    /* ---------------- 签收留证（原 sign_record 并入，1:1） ---------------- */

    private String signReceiptNo;

    private String signName;

    private Boolean signSpirit;

    private Boolean signInjury;

    private Boolean signTemp;

    private Boolean signEat;

    /** 四项健康检查是否全部通过（冗余布尔，便于列表筛选；明细看 sign_* 四列） */
    private Boolean healthPass;

    /** JSON 数组字符串：现场照片 URL */
    private String signPhotoUrls;

    private String signatureUrl;

    private String signRemark;

    private LocalDateTime createdAt;
}
