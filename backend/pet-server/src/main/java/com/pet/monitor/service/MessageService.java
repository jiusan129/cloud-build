package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.common.BizException;
import com.pet.monitor.domain.entity.Message;
import com.pet.monitor.domain.entity.SysUser;
import com.pet.monitor.mapper.MessageMapper;
import com.pet.monitor.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.time.LocalDateTime;

/** 站内消息：只读当前登录人的消息，未读数跟着列表一起回，避免前端再发一次请求 */
@Service
@RequiredArgsConstructor
public class MessageService {

    private static final Map<String, String> TYPE_TEXT = Map.of(
            "ALARM", "告警",
            "WAYBILL", "运单",
            "SYSTEM", "系统");

    private final MessageMapper messageMapper;
    private final SysUserMapper sysUserMapper;

    /** 只认两类模板：告警与到达（订单状态） */
    private String tmplKey(String raw) {
        return "eta".equalsIgnoreCase(raw == null ? "" : raw.trim()) ? "eta" : "alarm";
    }

    /**
     * 上报一次订阅授权。
     *
     * userId 不采信前端传的值：谁调接口就记谁的账，
     * 否则改个 body 就能给别人刷额度（或者把自己的额度刷到别人头上）。
     *
     * v1.1 起额度直接挂在 sys_user 上：业务只有 alarm / eta 两个模板，
     * 每类「剩余 + 累计 + 是否拒收 + 更新时间」四列就能表达清楚，
     * 原 message_subscribe 表按 (user, tmpl_key) 一行一条，回答「还能推几条」要单独查一次。
     */
    public Map<String, Object> subscribe(String tmplKey, String tmplId, Integer count) {
        LoginUser me = UserContext.required();
        String key = tmplKey(tmplKey);
        // 单次授权最多 +10：微信一次授权也只推一条，给个上限挡住脚本刷额度
        int n = count == null ? 1 : Math.max(1, Math.min(count, 10));

        SysUser u = sysUserMapper.selectById(me.getId());
        if (u == null) {
            throw new BizException(404, "账号不存在");
        }
        SysUser patch = new SysUser();
        patch.setId(me.getId());
        patch.setSubUpdatedAt(LocalDateTime.now());
        if ("eta".equals(key)) {
            patch.setSubEtaQuota(zero(u.getSubEtaQuota()) + n);
            patch.setSubEtaTotal(zero(u.getSubEtaTotal()) + n);
            // 重新授权意味着用户又把开关打开了，banned 要清掉
            patch.setSubEtaBanned(false);
        } else {
            patch.setSubAlarmQuota(zero(u.getSubAlarmQuota()) + n);
            patch.setSubAlarmTotal(zero(u.getSubAlarmTotal()) + n);
            patch.setSubAlarmBanned(false);
        }
        sysUserMapper.updateById(patch);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tmplKey", key);
        out.put("quota", "eta".equals(key) ? patch.getSubEtaQuota() : patch.getSubAlarmQuota());
        out.put("total", "eta".equals(key) ? patch.getSubEtaTotal() : patch.getSubAlarmTotal());
        out.put("banned", false);
        out.put("updatedAt", patch.getSubUpdatedAt());
        return out;
    }

    /** 额度台账：前端「提醒」开关旁显示「还可推送 n 条」 */
    public Map<String, Object> quota() {
        LoginUser me = UserContext.required();
        SysUser u = sysUserMapper.selectById(me.getId());
        if (u == null) {
            throw new BizException(404, "账号不存在");
        }
        List<Map<String, Object>> list = new ArrayList<>();
        list.add(row("alarm", u.getSubAlarmQuota(), u.getSubAlarmTotal(), u.getSubAlarmBanned(), u.getSubUpdatedAt()));
        list.add(row("eta", u.getSubEtaQuota(), u.getSubEtaTotal(), u.getSubEtaBanned(), u.getSubUpdatedAt()));
        int totalQuota = zero(u.getSubAlarmQuota()) + zero(u.getSubEtaQuota());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("list", list);
        out.put("quota", totalQuota);
        return out;
    }

    private Map<String, Object> row(String key, Integer quota, Integer total, Boolean banned, LocalDateTime at) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("tmplKey", key);
        m.put("quota", zero(quota));
        m.put("total", zero(total));
        m.put("banned", Boolean.TRUE.equals(banned));
        m.put("lastPushAt", at);
        return m;
    }

    private int zero(Integer v) {
        return v == null ? 0 : v;
    }

    public Map<String, Object> list(String type) {
        LoginUser me = UserContext.required();
        String t = (type == null || type.isBlank() || "ALL".equalsIgnoreCase(type)) ? null : type;
        List<Message> rows = messageMapper.selectList(Wrappers.<Message>lambdaQuery()
                .eq(Message::getUserId, me.getId())
                .eq(t != null, Message::getMsgType, t)
                .orderByDesc(Message::getCreatedAt)
                .orderByDesc(Message::getId));

        List<Map<String, Object>> list = new ArrayList<>();
        for (Message m : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", m.getId());
            item.put("type", m.getMsgType());
            item.put("typeText", TYPE_TEXT.getOrDefault(m.getMsgType(), m.getMsgType()));
            item.put("title", m.getTitle());
            item.put("content", m.getContent());
            item.put("time", m.getCreatedAt());
            item.put("read", Boolean.TRUE.equals(m.getIsRead()));
            // link 结构与 mock 一致：{page, id}，前端点击直接 navigateTo
            if (m.getLinkPage() != null) {
                item.put("link", Map.of("page", m.getLinkPage(),
                        "id", m.getLinkId() == null ? "" : m.getLinkId()));
            }
            list.add(item);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("list", list);
        out.put("unread", unread(me.getId()));
        return out;
    }

    /** 标记已读：传 id 标一条，all=true 全部标掉；别人的消息标不动 */
    public Map<String, Object> read(Long id, Boolean all) {
        LoginUser me = UserContext.required();
        if (Boolean.TRUE.equals(all)) {
            Message patch = new Message();
            patch.setIsRead(true);
            messageMapper.update(patch, Wrappers.<Message>lambdaUpdate()
                    .eq(Message::getUserId, me.getId())
                    .eq(Message::getIsRead, false));
        } else if (id != null) {
            Message m = messageMapper.selectById(id);
            if (m == null) {
                throw new BizException(404, "消息不存在");
            }
            if (!me.getId().equals(m.getUserId())) {
                throw new BizException(403, "无权操作该消息");
            }
            Message patch = new Message();
            patch.setId(id);
            patch.setIsRead(true);
            messageMapper.updateById(patch);
        } else {
            throw new BizException("请指定要标记的消息");
        }
        return Map.of("unread", unread(me.getId()));
    }

    private long unread(Long userId) {
        return messageMapper.selectCount(Wrappers.<Message>lambdaQuery()
                .eq(Message::getUserId, userId)
                .eq(Message::getIsRead, false));
    }
}
