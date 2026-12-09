package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.common.BizException;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.domain.dto.SignSubmitRequest;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.domain.entity.WaybillEvent;
import com.pet.monitor.mapper.WaybillEventMapper;
import com.pet.monitor.mapper.WaybillMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 交接签收：运单运输中的最后一步。
 *
 * 健康检查四项分别落库，health_pass 只做「是否全通过」的冗余判断，
 * 因为「哪一项没过」才是后续理赔要看的字段，不能被一个布尔值盖掉。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SignService {

    private static final DateTimeFormatter RECEIPT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final List<String> ALL_CHECKS = List.of("spirit", "injury", "temp", "eat");

    private final WaybillMapper waybillMapper;
    private final WaybillEventMapper waybillEventMapper;
    private final WxSubscribeService wxPush;

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> submit(SignSubmitRequest req) {
        LoginUser me = UserContext.required();
        Waybill w = resolve(req);
        // 签收只有一个合法主体：货主本人。
        //
        // 司机不是签收方 —— 他负责的是「到站交付」（/carrier/handover），
        // 自己给自己签收既没有责任转移的意义，也会让客户失去确认权。
        // 客服与管理员同样不代签：签收是「客户确认货已完好收到」这个事实的唯一凭证，
        // 交给平台侧代签，责任主体就从客户滑成了平台自证，理赔时站不住脚。
        // 客服要处理交付异常，走的是告警处理与取消单。
        if (!"OWNER".equals(me.getRole())) {
            throw new BizException(403, "DRIVER".equals(me.getRole())
                    ? "司机负责「确认到站交付」，签收由客户本人完成"
                    : "签收须由客户本人操作，当前身份无权签收");
        }
        if (!me.getId().equals(w.getOwnerId())) {
            throw new BizException(403, "无权签收该运单");
        }
        // 到站（ARRIVED）与在途（IN_TRANSIT）都能签收：司机有时忘了等到站标记，
        // 人已经在现场了不该被系统挡住；其余状态（待揽收/已取消/已完成）一律拒绝。
        // 提示语用中文状态名而不是枚举值 —— 用户不该看到 PENDING_PICKUP。
        // 合法流转收在 WaybillStatus 一处，新增状态时这里自动跟着变。
        if (!WaybillStatus.canTransit(w.getStatus(), WaybillStatus.DELIVERED)) {
            throw new BizException(WaybillStatus.rejectMessage(w.getStatus(), "签收"));
        }

        List<String> checks = req.getChecks() == null ? List.of() : req.getChecks();
        boolean pass = checks.containsAll(ALL_CHECKS);
        LocalDateTime now = LocalDateTime.now();
        String receiptNo = "RC" + now.format(RECEIPT) + String.format("%03d", w.getId() % 1000);

        StringBuilder remark = new StringBuilder();
        if (req.getPhotoCount() != null && req.getPhotoCount() > 0) {
            remark.append("现场照片 ").append(req.getPhotoCount()).append(" 张（演示版未上传）");
        }
        if (req.getRemark() != null && !req.getRemark().isBlank()) {
            remark.append(remark.length() > 0 ? "；" : "").append(req.getRemark().trim());
        }

        // 签收字段直接写在运单上（1:1）：写运单与改状态合成一条带条件的 update，
        // 重复提交靠 sign_receipt_no IS NULL 兜住 —— 先 insert 再 update 的老写法
        // 中间一旦失败，会出现「有签收记录但运单还在运输中」的半截数据。
        int rows = waybillMapper.update(null, Wrappers.<Waybill>lambdaUpdate()
                .eq(Waybill::getId, w.getId())
                .isNull(Waybill::getSignReceiptNo)
                .set(Waybill::getStatus, WaybillStatus.DELIVERED)
                .set(Waybill::getDeliveredTime, now)
                .set(Waybill::getProgress, 100)
                .set(Waybill::getDistanceDone, w.getDistanceTotal())
                .set(Waybill::getSignReceiptNo, receiptNo)
                .set(Waybill::getSignName, req.getSignName().trim())
                .set(Waybill::getSignSpirit, checks.contains("spirit"))
                .set(Waybill::getSignInjury, checks.contains("injury"))
                .set(Waybill::getSignTemp, checks.contains("temp"))
                .set(Waybill::getSignEat, checks.contains("eat"))
                .set(Waybill::getHealthPass, pass)
                .set(Waybill::getSignRemark, remark.length() == 0 ? null : remark.toString()));
        if (rows == 0) {
            throw new BizException("该运单已签收，请勿重复提交");
        }

        addEvent(w.getId(), "SIGN", "已签收",
                "签收人 " + req.getSignName().trim() + (pass ? "，健康检查全部通过" : "，健康检查有异常项"), now, me.getId());
        log.info("签收完成: waybillNo={}, receiptNo={}, pass={}", w.getWaybillNo(), receiptNo, pass);
        wxPush.pushOrderStatusAsync(w.getId(), "已签收，运输完成");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("receiptNo", receiptNo);
        out.put("signTime", now);
        out.put("healthPass", pass);
        return out;
    }

    private Waybill resolve(SignSubmitRequest req) {
        Waybill w = null;
        if (req.getWaybillId() != null) {
            w = waybillMapper.selectById(req.getWaybillId());
        }
        if (w == null && req.getWaybillNo() != null && !req.getWaybillNo().isBlank()) {
            w = waybillMapper.selectOne(Wrappers.<Waybill>lambdaQuery()
                    .eq(Waybill::getWaybillNo, req.getWaybillNo().trim()));
        }
        if (w == null) {
            throw new BizException(404, "运单不存在");
        }
        return w;
    }

    private void addEvent(Long waybillId, String type, String title, String desc,
                          LocalDateTime time, Long operatorId) {
        long count = waybillEventMapper.selectCount(
                Wrappers.<WaybillEvent>lambdaQuery().eq(WaybillEvent::getWaybillId, waybillId));
        WaybillEvent e = new WaybillEvent();
        e.setWaybillId(waybillId);
        e.setEventType(type);
        e.setTitle(title);
        e.setDescription(desc);
        e.setEventTime(time);
        e.setOperatorId(operatorId);
        e.setSortNo((int) count + 1);
        waybillEventMapper.insert(e);
    }
}
