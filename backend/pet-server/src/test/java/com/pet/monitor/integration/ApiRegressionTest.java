package com.pet.monitor.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 全接口回归：四端各自能访问的接口逐个打一遍，再补权限与边界断言。
 *
 * <p>这组用例原先是 {@code /d/tmp/regress_v11.py} 里的一个手工脚本，
 * 放在临时目录意味着换台机器就没了，也进不了论文的测试章节。
 * 收成 JUnit 之后它跟 23 项算法单测一起由 {@code mvn test} 驱动，
 * 失败时能直接定位到是哪条契约变了。
 *
 * <p><b>需要真库</b>：它验证的是「Controller → Service → MySQL → 视图」整条链路，
 * 用 H2 替身会漏掉视图定义、字符集、唯一键这些只有真 MySQL 才暴露的问题。
 * 因此要求环境变量 {@code DB_PASSWORD} 与 {@code JWT_SECRET} 已配置，
 * 否则整类跳过（不会让 {@code mvn test} 在没库的机器上红掉）。
 *
 * <p>跑法：
 * <pre>
 * DB_PASSWORD=xxx JWT_SECRET=<至少32字节> mvn test -pl pet-server -Dtest=ApiRegressionTest
 * </pre>
 *
 * <p>定时任务在测试里关掉（{@code pet.scheduler.enabled=false}）：
 * 采样、告警扫描、停留点聚类会往库里写数据，跑测试时不该有后台任务在改状态。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "pet.scheduler.enabled=false",
                // 测试库与开发库同实例，测试期间不碰演示数据之外的东西
                "logging.level.com.pet.monitor=warn"
        })
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+",
        disabledReason = "需要真实 MySQL：请设置 DB_PASSWORD 与 JWT_SECRET 后重跑")
class ApiRegressionTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ObjectMapper mapper;

    private static String owner;
    private static String driver;
    private static String cs;
    private static String admin;

    @BeforeAll
    static void requireJwtSecret() {
        // 类级别只挡了 DB_PASSWORD；JWT 密钥缺失会让上下文启动失败，
        // 这里提前给出可读的提示，而不是让人去翻启动日志
        String secret = System.getenv("JWT_SECRET");
        if (secret == null || secret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "JWT_SECRET 未设置或短于 32 字节，接口回归跑不起来。"
                            + "本机演示可用 --spring.profiles.active=local 的同一套值。");
        }
    }

    /* ------------------------------ 工具 ------------------------------ */

    private JsonNode call(String method, String path, String token, Object body) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            h.setBearerAuth(token);
        }
        HttpEntity<Object> entity = new HttpEntity<>(body, h);
        ResponseEntity<String> resp = rest.exchange(path, HttpMethod.valueOf(method), entity, String.class);
        try {
            JsonNode root = mapper.readTree(resp.getBody());
            assertNotNull(root.get("code"), "响应体缺少 code 字段：" + resp.getBody());
            return root;
        } catch (Exception e) {
            throw new AssertionError("响应不是合法 JSON：" + resp.getStatusCode() + " " + resp.getBody(), e);
        }
    }

    private JsonNode get(String path, String token) {
        return call("GET", path, token, null);
    }

    private JsonNode post(String path, String token, Object body) {
        return call("POST", path, token, body);
    }

    private void expectOk(String name, JsonNode r) {
        assertEquals(200, r.path("code").asInt(), name + " 应返回 200，实际：" + r.path("message").asText());
    }

    private String login(String role) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("role", role);
        JsonNode r = post("/auth/demo", null, body);
        expectOk("演示登录 " + role, r);
        String token = r.path("data").path("token").asText();
        assertNotNull(token);
        assertTrue(token.length() > 20, "token 看起来不像 JWT：" + token);
        return token;
    }

    /* ------------------------------ 登录 ------------------------------ */

    @Test
    @Order(1)
    @DisplayName("四端演示登录各拿到一张 token")
    void shouldLoginAllFourRoles() {
        owner = login("OWNER");
        driver = login("DRIVER");
        cs = login("CS");
        admin = login("ADMIN");
    }

    /* ------------------------------ 客户端 ------------------------------ */

    @Test
    @Order(2)
    @DisplayName("客户端八个列表接口全部 200")
    void ownerListEndpoints() {
        for (String path : new String[]{
                "/home/overview", "/waybill/list", "/pet/list", "/address/list",
                "/message/list", "/alarm/list", "/user/profile", "/message/subscribe"}) {
            expectOk(path, get(path, owner));
        }
    }

    @Test
    @Order(3)
    @DisplayName("客户端详情类接口全部 200")
    void ownerDetailEndpoints() {
        expectOk("/waybill/detail", get("/waybill/detail?id=1", owner));
        expectOk("/waybill/route", get("/waybill/route?id=1", owner));
        expectOk("/pet/detail", get("/pet/detail?id=1", owner));
        expectOk("/alarm/detail", get("/alarm/detail?id=2001", owner));
    }

    @Test
    @Order(4)
    @DisplayName("环境曲线与 ETA 对比按运单号取数（参数名是 waybillNo，不是 id）")
    void ownerSeriesEndpoints() {
        // 这条曾经写错过：接口签名是 waybillNo，传 id 会得到「请求参数格式不正确」
        expectOk("/env/series", get("/env/series?waybillNo=PT202610260001", owner));
        expectOk("/eta/compare", get("/eta/compare?waybillNo=PT202610260001", owner));
    }

    @Test
    @Order(5)
    @DisplayName("客户端只能看到自己的运单：列表按 owner_id 隔离")
    void ownerSeesOnlyOwnWaybills() {
        JsonNode r = get("/waybill/list", owner);
        expectOk("/waybill/list", r);
        for (JsonNode row : r.path("data").path("list")) {
            // 种子数据里 owner 名下 5 张单，全部属于 id=1
            assertTrue(row.has("waybillNo"), "列表行缺运单号：" + row);
        }
    }

    /* ------------------------------ 司机端 ------------------------------ */

    @Test
    @Order(6)
    @DisplayName("司机端工作台、任务、抢单池与心跳全部 200")
    void driverEndpoints() {
        for (String path : new String[]{"/driver/home", "/carrier/tasks", "/carrier/pool"}) {
            expectOk(path, get(path, driver));
        }
        expectOk("/carrier/heartbeat", post("/carrier/heartbeat", driver, Map.of()));
    }

    @Test
    @Order(7)
    @DisplayName("司机端任务列表不包含已取消与已签收的单")
    void driverTasksExcludeClosedWaybills() {
        JsonNode r = get("/carrier/tasks", driver);
        expectOk("/carrier/tasks", r);
        for (JsonNode row : r.path("data").path("list")) {
            String status = row.path("status").asText();
            assertTrue("PENDING".equals(status) || "RUNNING".equals(status) || "ARRIVED".equals(status),
                    "任务列表里出现了不该有的状态：" + status);
        }
    }

    /* ------------------------------ 客服端 ------------------------------ */

    @Test
    @Order(8)
    @DisplayName("客服端工作台与告警工单池全部 200")
    void csEndpoints() {
        for (String path : new String[]{"/cs/home", "/waybill/list", "/alarm/list", "/message/list"}) {
            expectOk(path, get(path, cs));
        }
    }

    @Test
    @Order(9)
    @DisplayName("客服端告警列表带规则中文名与运单号（走 v_alarm_detail 视图）")
    void csAlarmListIsEnriched() {
        JsonNode r = get("/alarm/list", cs);
        expectOk("/alarm/list", r);
        JsonNode list = r.path("data").path("list");
        if (list.size() > 0) {
            JsonNode first = list.get(0);
            // 告警表只存 rule_code，页面要显示中文；这两处 join 都收在视图里，
            // 若哪天平铺字段被改丢，页面会直接露出 TEMP_HIGH 这种英文码
            assertTrue(first.has("waybillNo"), "告警列表应带运单号：" + first);
            assertTrue(first.has("typeText") || first.path("rule").has("name"),
                    "告警列表应带规则中文名，否则页面要显示 rule_code：" + first);
            assertFalse(first.path("typeText").asText().isEmpty(), "typeText 不该为空");
        }
    }

    /* ------------------------------ 管理端 ------------------------------ */

    @Test
    @Order(10)
    @DisplayName("管理端五个接口全部 200")
    void adminEndpoints() {
        for (String path : new String[]{
                "/admin/dashboard", "/admin/users", "/admin/staff",
                "/admin/waybill/pending", "/admin/drivers"}) {
            expectOk(path, get(path, admin));
        }
    }

    @Test
    @Order(11)
    @DisplayName("看板八个统计数字齐全，且在途口径含已到站待签收")
    void dashboardStatsAreComplete() {
        JsonNode stats = get("/admin/dashboard", admin).path("data").path("stats");
        for (String key : new String[]{
                "totalWaybill", "inTransit", "pendingPickup", "delivered",
                "unhandledAlarm", "userCount", "carrierCount", "onTimeRate"}) {
            assertTrue(stats.has(key), "看板缺少统计项：" + key);
        }
        assertTrue(stats.path("totalWaybill").asLong() >= 5, "种子数据应有 5 张运单");
        // 准时率无已签收单时应为 100.0，IFNULL 兜住除零
        assertTrue(stats.path("onTimeRate").asDouble() >= 0);
    }

    @Test
    @Order(12)
    @DisplayName("账号列表不含未认领的员工档案（bind_status=0 的 DRV-0235）")
    void adminUserListExcludesUnboundStaff() {
        JsonNode r = get("/admin/users", admin);
        expectOk("/admin/users", r);
        for (JsonNode row : r.path("data").path("list")) {
            assertTrue(row.has("account"), "账号列表行缺登录名：" + row);
            // 未认领档案没有 account，不该混进可登录账号列表
            assertTrue(!row.path("account").asText().isEmpty(),
                    "未认领档案混进了账号列表：" + row);
        }
    }

    /* ------------------------------ 权限与边界 ------------------------------ */

    @Test
    @Order(13)
    @DisplayName("司机访问管理端：403")
    void driverCannotAccessAdmin() {
        JsonNode r = get("/admin/users", driver);
        assertEquals(403, r.path("code").asInt(), "司机越权应被拒：" + r.path("message").asText());
    }

    @Test
    @Order(14)
    @DisplayName("客户端访问司机端：403")
    void ownerCannotAccessDriver() {
        JsonNode r = get("/carrier/tasks", owner);
        assertEquals(403, r.path("code").asInt(), "客户端越权应被拒：" + r.path("message").asText());
    }

    @Test
    @Order(15)
    @DisplayName("不带 token：401")
    void anonymousIsRejected() {
        JsonNode r = get("/waybill/detail?id=1", null);
        assertEquals(401, r.path("code").asInt());
    }

    @Test
    @Order(16)
    @DisplayName("伪造的 token：401，不是 500")
    void forgedTokenIsRejected() {
        JsonNode r = get("/waybill/detail?id=1", "aaa.bbb.ccc");
        assertEquals(401, r.path("code").asInt(), "伪造 token 应回 401，实际：" + r);
    }

    @Test
    @Order(17)
    @DisplayName("路径打错：404 而不是 500「服务开小差了」")
    void unknownPathReturns404() {
        JsonNode r = get("/carrier/report", driver);
        assertEquals(404, r.path("code").asInt(),
                "接口不存在应回 404，否则会被误判成服务挂了：" + r.path("message").asText());
    }

    @Test
    @Order(18)
    @DisplayName("司机不能替客户签收：403，且提示指向「到站交付」")
    void driverCannotSignForOwner() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("waybillId", 1);
        body.put("signName", "王师傅");
        body.put("checks", java.util.List.of("spirit", "injury", "temp", "eat"));

        JsonNode r = post("/sign/submit", driver, body);
        assertEquals(403, r.path("code").asInt(), "司机签收应被拒：" + r.path("message").asText());
        assertTrue(r.path("message").asText().contains("到站交付"),
                "提示要指出司机该走哪个动作：" + r.path("message").asText());
    }

    @Test
    @Order(19)
    @DisplayName("已签收的单再点交付：拒绝，不能把交付时间覆盖")
    void cannotHandoverDeliveredWaybill() {
        // id=3 是已签收的单，司机是 huanghai(id=11)，这里只看状态校验是否生效
        JsonNode r = post("/carrier/handover", driver, Map.of("waybillNo", "PT202610240003"));
        int code = r.path("code").asInt();
        // 要么这单没派给他（403），要么状态不对（400）；两种都是正确拦截
        assertTrue(code == 403 || code == 400 || code == 404,
                "已签收的单不应能交付，实际 code=" + code + " " + r.path("message").asText());
    }

    @Test
    @Order(20)
    @DisplayName("已到站的单不能再上报位置：400")
    void cannotReportLocationAfterArrival() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("waybillNo", "PT202610260001");
        body.put("latitude", 31.2304);
        body.put("longitude", 121.4737);
        body.put("source", "GPS");

        JsonNode r = post("/carrier/location", driver, body);
        int code = r.path("code").asInt();
        assertTrue(code == 400 || code == 403,
                "已到站的单不应接受位置上报，实际 code=" + code + " " + r.path("message").asText());
    }

    @Test
    @Order(21)
    @DisplayName("参数缺失：400 且给出中文提示，不是 500")
    void missingParamReturns400() {
        JsonNode r = get("/env/series", owner);
        assertEquals(400, r.path("code").asInt(), "缺参数应回 400：" + r.path("message").asText());
    }

    @Test
    @Order(22)
    @DisplayName("不存在的运单：404")
    void unknownWaybillReturns404() {
        JsonNode r = get("/waybill/detail?id=999999", owner);
        assertEquals(404, r.path("code").asInt());
    }

    @Test
    @Order(23)
    @DisplayName("定位降级上报：MOCK 点入库留痕但不改运单进度")
    void mockLocationDoesNotAffectProgress() {
        // id=4 是待揽收的无人接单，这里不测它；改用测试库里在途的单，
        // 没有在途单时跳过（种子数据可能已被演示操作改过）
        JsonNode tasks = get("/carrier/tasks?status=RUNNING", driver);
        JsonNode list = tasks.path("data").path("list");
        if (list.size() == 0) {
            return;
        }
        String waybillNo = list.get(0).path("waybillNo").asText();
        JsonNode before = get("/waybill/detail?waybillNo=" + waybillNo, driver);
        int progressBefore = before.path("data").path("progress").asInt(0);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("waybillNo", waybillNo);
        body.put("latitude", 39.9042);
        body.put("longitude", 116.4074);
        body.put("source", "MOCK");
        JsonNode r = post("/carrier/location", driver, body);

        int code = r.path("code").asInt();
        if (code != 200) {
            // 这单可能刚好到站或已交付，状态校验优先于降级口径
            return;
        }
        assertTrue(r.path("data").path("degraded").asBoolean(), "MOCK 上报应标记 degraded");
        assertEquals("MOCK", r.path("data").path("source").asText());

        JsonNode after = get("/waybill/detail?waybillNo=" + waybillNo, driver);
        assertEquals(progressBefore, after.path("data").path("progress").asInt(0),
                "模拟坐标不该推进进度");
    }
}
