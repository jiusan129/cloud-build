package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.databind.JsonNode;
import com.pet.monitor.config.WechatProperties;
import com.pet.monitor.domain.entity.SysUser;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.mapper.SysUserMapper;
import com.pet.monitor.mapper.WaybillMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 订阅消息推送：站内消息是「一定有」，微信推送是「有额度才发」的增强。
 *
 * 微信订阅消息是「一次授权推一条」，所以每次推送前必须先看额度：
 *   quota <= 0 → 不发（发了也是 43101，白白浪费一次调用）；
 *   banned    → 不发（用户在设置里关过，别反复打扰）。
 * 额度就挂在 sys_user 上（sub_alarm_* / sub_eta_*）：只有两类模板，
 * 原来按 (user, tmpl_key) 建台账表，查一条额度要多一次全表条件扫描。
 * 推送成功才扣额度，失败不扣 —— 否则用户授权 3 次只收到 1 条，账就对不上。
 *
 * 推送放在独立线程池里异步执行，并且挂在事务提交之后：
 * 告警扫描是一条事务，推送如果同步做，一个 5 秒超时就能把整轮扫描拖过采样周期；
 * 如果不等提交，事务回滚时消息已经发出去了，库里的告警却不存在。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WxSubscribeService {

    /** thing 类型上限 20 字 */
    private static final int THING_MAX = 20;
    /** character_string 类型上限 32 字 */
    private static final int CHAR_MAX = 32;

    /** 告警规则 → 模板「告警类型」的显示文案 */
    private static final Map<String, String> TYPE_TEXT = Map.of(
            "TEMP_HIGH", "温度过高",
            "TEMP_WARN", "温度预警",
            "SHOCK", "剧烈颠簸",
            "STILL", "长时间静止",
            "TIMEOUT", "预计超时",
            "OFF_ROUTE", "路线偏离");

    /** 告警规则 → 模板「温馨提示」 */
    private static final Map<String, String> HINT_TEXT = Map.of(
            "TEMP_HIGH", "请检查温控设备并联系司机",
            "TEMP_WARN", "温度接近上限请留意",
            "SHOCK", "请确认宠物当前状态",
            "STILL", "请关注运输进度",
            "TIMEOUT", "预计送达时间将延后");

    private final WechatProperties wechat;
    private final WxApiClient wxApi;
    private final SysUserMapper sysUserMapper;
    private final WaybillMapper waybillMapper;
    private final SysConfigService config;

    /** 推送线程池：队列满了直接丢弃 —— 站内消息已落库，丢一条推送不影响业务可用性 */
    private final ExecutorService pool = new ThreadPoolExecutor(
            1, 2, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(200),
            r -> {
                Thread t = new Thread(r, "wx-subscribe-push");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.DiscardPolicy());

    /**
     * 一条待推送的告警。
     * 用 record 而不是把七八个参数一路传下去：字段名与模板语义对齐，
     * 扫描器只负责判定，模板怎么填是这里的事。
     */
    public record AlarmPush(
            Long userId,
            String waybillNo,
            String ruleCode,
            String title,
            String actual,
            Long alarmId) {
    }

    /** 告警推送入口：异步 + 事务提交后执行，调用方不需要关心失败 */
    public void pushAlarmAsync(AlarmPush p) {
        if (p == null || p.userId() == null) {
            return;
        }
        Runnable task = () -> {
            try {
                pushAlarm(p);
            } catch (Exception e) {
                // 推送是增强能力，任何异常都不能冒泡到告警扫描
                log.warn("告警订阅消息推送异常 userId={}：{}", p.userId(), e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit(task);
                }
            });
        } else {
            submit(task);
        }
    }

    /**
     * 一条待推送的订单状态变更（派单 / 接单 / 签收）。
     * 推给货主，不是推给司机 —— 货主才是「想知道货到哪了」的那一方。
     */
    public record OrderStatusPush(
            Long ownerId,
            Long waybillId,
            String waybillNo,
            String statusText,
            String fromAddr,
            String driverName,
            String driverPhone) {
    }

    /** 订单状态推送入口：与告警共用额度台账与异步/事务语义，只是换了个模板 */
    public void pushOrderStatusAsync(OrderStatusPush p) {
        if (p == null || p.ownerId() == null) {
            return;
        }
        Runnable task = () -> {
            try {
                pushOrderStatus(p);
            } catch (Exception e) {
                log.warn("订单状态订阅消息推送异常 userId={}：{}", p.ownerId(), e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit(task);
                }
            });
        } else {
            submit(task);
        }
    }

    /** 同步推送订单状态，返回是否真的发出去了 */
    public boolean pushOrderStatus(OrderStatusPush p) {
        String page = p.waybillId() == null ? null : "/pages/waybill/detail/detail?id=" + p.waybillId();
        return send(p.ownerId(), "eta", etaTmplId(), orderData(p), page, "订单状态");
    }

    /**
     * 调用方只给「发生了什么」，地址与司机在这里自己查。
     *
     * 之所以延到线程里查而不是在调用处查好再传：这几个入口（派单 / 接单 / 签收）
     * 都在事务里，事务未提交时新写入的 driver_id 在别的连接上还看不到。
     */
    public void pushOrderStatusAsync(Long waybillId, String statusText) {
        if (waybillId == null) {
            return;
        }
        Runnable task = () -> {
            try {
                Waybill w = waybillMapper.selectById(waybillId);
                if (w == null || w.getOwnerId() == null) {
                    return;
                }
                SysUser driver = w.getDriverId() == null ? null : sysUserMapper.selectById(w.getDriverId());
                pushOrderStatus(new OrderStatusPush(
                        w.getOwnerId(),
                        w.getId(),
                        w.getWaybillNo(),
                        statusText,
                        w.getFromCity() == null ? null : w.getFromCity() + w.getFromDetail(),
                        driver == null ? null : driver.getNickname(),
                        driver == null ? null : driver.getPhone()));
            } catch (Exception e) {
                log.warn("订单状态订阅消息推送异常 waybillId={}：{}", waybillId, e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    submit(task);
                }
            });
        } else {
            submit(task);
        }
    }

    /** 同步推送，返回是否真的发出去了（便于单测与手工验证） */
    public boolean pushAlarm(AlarmPush p) {
        String page = p.alarmId() == null ? null : "/pages/alarm/detail/detail?id=" + p.alarmId();
        return send(p.userId(), "alarm", alarmTmplId(), alarmData(p), page, "告警");
    }

    /**
     * 两类模板共用的发送骨架：额度台账 → openid 校验 → 调微信 → errcode 处置。
     *
     * 抽出来是因为告警和订单状态只差「模板 ID + data 组装」，
     * 而额度扣减、43101 置 banned、伪 openid 拦截这些逻辑一旦复制两份，
     * 迟早出现「告警扣了额度、订单状态没扣」这种对不上账的问题。
     */
    private boolean send(Long userId, String tmplKey, String tmplId,
                         Map<String, Object> data, String page, String tag) {
        if (!wechat.ready(tmplId)) {
            log.debug("{} 订阅消息未配置完整（AppID/AppSecret/模板ID），跳过推送 userId={}", tag, userId);
            return false;
        }

        SysUser user = sysUserMapper.selectById(userId);
        if (user == null) {
            log.debug("{}: userId={} 不存在，跳过推送", tag, userId);
            return false;
        }
        boolean eta = "eta".equals(tmplKey);
        boolean banned = Boolean.TRUE.equals(eta ? user.getSubEtaBanned() : user.getSubAlarmBanned());
        int quota = eta
                ? (user.getSubEtaQuota() == null ? 0 : user.getSubEtaQuota())
                : (user.getSubAlarmQuota() == null ? 0 : user.getSubAlarmQuota());
        if (banned) {
            log.debug("userId={} 已关闭 {} 订阅消息，跳过推送", userId, tmplKey);
            return false;
        }
        if (quota <= 0) {
            log.debug("userId={} {} 订阅额度已用完，跳过推送", userId, tmplKey);
            return false;
        }

        String openid = user.getOpenid();
        if (openid == null || openid.isBlank()) {
            log.debug("{}: userId={} 没有 openid，跳过推送", tag, userId);
            return false;
        }
        if (isFakeOpenid(openid)) {
            // 演示/密码登录产生的是伪 openid，拿它推微信必然 40003，提前拦掉
            log.debug("{}: userId={} 是演示用伪 openid({})，跳过真实推送", tag, userId, openid);
            return false;
        }

        JsonNode r = wxApi.sendSubscribe(openid, tmplId, data, page);

        int code = r.path("errcode").asInt(-1);
        if (code == 0) {
            SysUser patch = new SysUser();
            patch.setId(userId);
            if (eta) {
                patch.setSubEtaQuota(Math.max(0, quota - 1));
            } else {
                patch.setSubAlarmQuota(Math.max(0, quota - 1));
            }
            patch.setSubUpdatedAt(LocalDateTime.now());
            sysUserMapper.updateById(patch);
            log.info("[{}] 订阅消息推送成功 userId={} 剩余额度={}", tag, userId, Math.max(0, quota - 1));
            return true;
        }

        if (code == 43101) {
            // 43101 = 用户拒收/未授权：把开关关掉，避免下一次继续无效推送
            SysUser patch = new SysUser();
            patch.setId(userId);
            if (eta) {
                patch.setSubEtaBanned(true);
            } else {
                patch.setSubAlarmBanned(true);
            }
            patch.setSubUpdatedAt(LocalDateTime.now());
            sysUserMapper.updateById(patch);
            log.info("userId={} 拒收 {} 订阅消息，已标记 banned", userId, tmplKey);
            return false;
        }

        String fieldHint = "eta".equals(tmplKey) ? "eta-fields" : "alarm-fields";
        String hint = switch (code) {
            case 40003 -> "openid 无效，检查登录是否走的真实微信授权";
            case 47003 -> "模板字段名不合法，核对 " + fieldHint + " 与小程序模板里的字段名";
            case 40164 -> "服务器出口 IP 不在小程序后台 IP 白名单";
            case 40037 -> "模板 ID 无效或不属于该小程序";
            case 41030 -> "page 路径不存在，检查小程序页面是否已发布";
            default -> "";
        };
        log.warn("[{}] 订阅消息推送失败 userId={} errcode={} errmsg={} {}",
                tag, userId, code, r.path("errmsg").asText(""), hint);
        return false;
    }

    /* ------------------------------ 内部 ------------------------------ */

    /**
     * 模板 ID 的优先级：sys_config（后台可改、不用重启）> yml / 环境变量。
     * 种子数据里是 TEMPLATE_ID_ALARM 这种占位符，必须当作「未配置」，
     * 否则会拿占位符去调微信，每次都回 40037。
     */
    private String alarmTmplId() {
        String fromDb = config.str("subscribe.tpl_alarm", "");
        if (usableTmplId(fromDb)) {
            return fromDb;
        }
        WechatProperties.Template t = wechat.getTemplate();
        return t == null ? null : t.getAlarm();
    }

    /** 订单状态模板：同样「库里优先、yml 兜底」，两个模板各查各的键 */
    private String etaTmplId() {
        String fromDb = config.str("subscribe.tpl_eta", "");
        if (usableTmplId(fromDb)) {
            return fromDb;
        }
        WechatProperties.Template t = wechat.getTemplate();
        return t == null ? null : t.getEta();
    }

    private static boolean usableTmplId(String id) {
        return id != null && !id.isBlank()
                && !id.startsWith("TEMPLATE_ID_") && !id.equals("TEMPLATE_ID");
    }

    private void submit(Runnable task) {
        try {
            pool.execute(task);
        } catch (Exception e) {
            log.debug("推送队列已满，丢弃本次推送：{}", e.getMessage());
        }
    }

    /**
     * 按模板「温湿度告警待处理通知」的五个字段组装：
     *   告警类型 thing1 / 告警温区 thing2 / 告警温湿度 character_string3 /
     *   告警来源 thing5 / 温馨提示 thing4
     * 字段名全部走配置，换模板不用改这里。
     */
    private Map<String, Object> alarmData(AlarmPush p) {
        WechatProperties.Template t = wechat.getTemplate();
        Map<String, String> f = t == null || t.getAlarmFields() == null ? Map.of() : t.getAlarmFields();
        Map<String, Object> data = new LinkedHashMap<>();
        put(data, f.get("type"), clip(TYPE_TEXT.getOrDefault(p.ruleCode(), p.title()), THING_MAX));
        put(data, f.get("zone"), zoneOf(p.ruleCode()));
        put(data, f.get("value"), clip(p.actual(), CHAR_MAX));
        put(data, f.get("source"), clip("运单 " + p.waybillNo(), THING_MAX));
        put(data, f.get("hint"), HINT_TEXT.getOrDefault(p.ruleCode(), "请及时查看运单详情"));
        return data;
    }

    /** 温区只对温度类告警有意义，其他规则填「全舱」避免误导 */
    private static String zoneOf(String ruleCode) {
        return switch (ruleCode) {
            case "TEMP_HIGH", "TEMP_WARN" -> "宠物舱 15~26℃";
            default -> "全舱";
        };
    }

    /**
     * 按模板「订单状态通知」的字段组装：
     *   订单状态 thing2 / 订单编号 character_string1 / 取件地址 thing10 /
     *   配送人 thing6 / 联系电话 phone_number7
     *
     * 派单时还没有司机接单，配送人与电话可能为空 —— 空字段直接不传，
     * 因为 thing/phone_number 收到空串会回 47003，而缺字段微信只是显示空白。
     */
    private Map<String, Object> orderData(OrderStatusPush p) {
        WechatProperties.Template t = wechat.getTemplate();
        Map<String, String> f = t == null || t.getEtaFields() == null ? Map.of() : t.getEtaFields();
        Map<String, Object> data = new LinkedHashMap<>();
        put(data, f.get("status"), clip(p.statusText(), THING_MAX));
        put(data, f.get("orderNo"), clip(p.waybillNo(), CHAR_MAX));
        putIfPresent(data, f.get("from"), clip(p.fromAddr(), THING_MAX));
        putIfPresent(data, f.get("driver"), clip(p.driverName(), THING_MAX));
        putIfPresent(data, f.get("phone"), phoneDigits(p.driverPhone()));
        return data;
    }

    /**
     * phone_number 类型只接受数字与 +-，且不能为空。
     * 库里手机号可能是空的（司机档案没录），也可能是打码的，这里统一洗一遍，
     * 洗不出来就整段不传。
     */
    private static String phoneDigits(String phone) {
        if (phone == null) {
            return null;
        }
        String cleaned = phone.replaceAll("[^0-9+]", "");
        return cleaned.isEmpty() ? null : cleaned;
    }

    private static void putIfPresent(Map<String, Object> data, String key, String value) {
        if (key == null || key.isBlank() || value == null || value.isBlank()) {
            return;
        }
        data.put(key, Map.of("value", value));
    }

    private static void put(Map<String, Object> data, String key, String value) {
        if (key == null || key.isBlank()) {
            return;
        }
        data.put(key, Map.of("value", value == null ? "" : value));
    }

    /** 微信对 thing/character_string 有硬长度限制，超了直接 47003，这里按类型截断 */
    private static String clip(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    /**
     * 演示用伪 openid：mock 登录派生（oMock_）、切换四端（oDemo_）、
     * 账号密码登录（oPwd_）。这三类在微信侧都不存在，推送必然 40003。
     */
    private static boolean isFakeOpenid(String openid) {
        return openid.startsWith("oMock_") || openid.startsWith("oDemo_") || openid.startsWith("oPwd_");
    }
}
