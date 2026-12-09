package com.pet.monitor.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pet.monitor.common.BizException;
import com.pet.monitor.config.WechatProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 微信开放接口的最小封装：code2session / access_token / 订阅消息发送。
 *
 * 用 JDK 自带 HttpClient，不引第三方 SDK：这三个接口都是「发个 GET/POST 拿 JSON」，
 * 引入 weixin-java-miniapp 只会多一层版本适配成本。
 *
 * 两个必须处理的工程问题：
 *   1) access_token 全局唯一且有 7200 秒有效期，多处并发获取会互相顶掉旧 token，
 *      所以这里做进程内缓存 + synchronized 单飞，并提前 5 分钟刷新；
 *   2) 微信偶尔会在有效期内提前判 token 失效（40001/42001），
 *      发送失败要能强制刷新一次再重试，否则只能等下一次定时任务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WxApiClient {

    private static final String BASE = "https://api.weixin.qq.com";

    private final WechatProperties wechat;
    private final ObjectMapper json;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    private volatile String token;
    private volatile long tokenExpireAt;

    @PostConstruct
    void checkConfigOnStartup() {
        // 「配了 secret 但忘了关 mock」是最常见的配置失误：登录拿的是伪 openid，
        // 推送会被静默跳过，表现为「接口都通，就是收不到消息」，这里提前喊一声
        if (wechat.isMock() && wechat.getAppSecret() != null && !wechat.getAppSecret().isBlank()) {
            log.warn("已配置 AppSecret 但 pet.wechat.mock=true：登录仍走伪 openid，"
                    + "订阅消息推送会被跳过。需要真实推送请设置 WECHAT_MOCK=false");
        }
        if (wechat.getAppId() != null && !wechat.getAppId().isBlank()) {
            log.info("微信小程序 AppID={}，推送模式={}", wechat.getAppId(),
                    wechat.isMock() ? "模拟（仅站内消息）" : "真实");
        }
    }

    /** 小程序登录：code → openid。mock 模式下由 AuthService 分流，不会走到这里 */
    public String code2session(String code) {
        checkCredential();
        String url = BASE + "/sns/jscode2session?appid=" + enc(wechat.getAppId())
                + "&secret=" + enc(wechat.getAppSecret())
                + "&js_code=" + enc(code)
                + "&grant_type=authorization_code";
        JsonNode r = get(url);
        int errcode = r.path("errcode").asInt(0);
        String openid = r.path("openid").asText("");
        if (errcode != 0 || openid.isEmpty()) {
            throw new BizException(500, "微信登录失败(err " + errcode + "): " + r.path("errmsg").asText(""));
        }
        return openid;
    }

    /** 带缓存的 access_token；force=true 时无视缓存强制刷新 */
    public synchronized String accessToken(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && token != null && now < tokenExpireAt) {
            return token;
        }
        checkCredential();
        String url = BASE + "/cgi-bin/token?grant_type=client_credential&appid="
                + enc(wechat.getAppId()) + "&secret=" + enc(wechat.getAppSecret());
        JsonNode r = get(url);
        String t = r.path("access_token").asText("");
        if (t.isEmpty()) {
            int errcode = r.path("errcode").asInt(-1);
            // 40164 = 调用方 IP 不在白名单，这是上线前最容易漏的一步
            String hint = errcode == 40164
                    ? "（当前服务器出口 IP 不在小程序后台的 IP 白名单里）"
                    : "";
            throw new BizException(500, "获取 access_token 失败(err " + errcode + "):"
                    + r.path("errmsg").asText("") + hint);
        }
        token = t;
        long ttlMs = r.path("expires_in").asLong(7200) * 1000L;
        // 提前 5 分钟视为过期：定时任务每轮都要用 token，卡在临界点会白失败一次
        tokenExpireAt = System.currentTimeMillis() + ttlMs - 300_000L;
        log.info("微信 access_token 已刷新，有效期 {} 秒", ttlMs / 1000);
        return token;
    }

    /**
     * 发送订阅消息。
     * 返回微信原始响应，errcode 由调用方判定（43101 用户拒收 / 47003 字段不合法等各有不同处置）。
     */
    public JsonNode sendSubscribe(String openid, String tmplId, Map<String, Object> data, String page) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("touser", openid);
        body.put("template_id", tmplId);
        if (page != null && !page.isBlank()) {
            body.put("page", page);
        }
        body.put("data", data);
        // 体验版必须 trial、开发版必须 developer，否则调用成功但手机收不到
        body.put("miniprogram_state", wechat.getMiniprogramState());
        body.put("lang", "zh_CN");
        String payload = write(body);

        JsonNode r = post(BASE + "/cgi-bin/message/subscribe/send?access_token="
                + accessToken(false), payload);
        int code = r.path("errcode").asInt(0);
        if (code == 40001 || code == 40014 || code == 42001) {
            log.warn("access_token 在有效期内被判失效(errcode={})，刷新后重试一次", code);
            r = post(BASE + "/cgi-bin/message/subscribe/send?access_token=" + accessToken(true), payload);
        }
        return r;
    }

    /* ------------------------------ 内部 ------------------------------ */

    private void checkCredential() {
        if (wechat.getAppId() == null || wechat.getAppId().isBlank()
                || wechat.getAppSecret() == null || wechat.getAppSecret().isBlank()) {
            throw new BizException(500, "未配置微信 AppID / AppSecret");
        }
    }

    private JsonNode get(String url) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();
        return send(req);
    }

    private JsonNode post(String url, String body) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return send(req);
    }

    private JsonNode send(HttpRequest req) {
        try {
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode node = json.readTree(resp.body());
            if (node == null || !node.isObject()) {
                throw new BizException(502, "微信接口返回了非 JSON 内容，HTTP " + resp.statusCode());
            }
            return node;
        } catch (IOException e) {
            // 网络异常统一成 502，调用方按「推送失败但业务继续」处理
            throw new BizException(502, "调用微信接口失败：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(502, "调用微信接口被中断");
        }
    }

    private String write(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (Exception e) {
            throw new BizException(500, "构造微信请求体失败：" + e.getMessage());
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }
}
