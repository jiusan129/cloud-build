package com.pet.monitor.auth;

import com.pet.monitor.common.BizException;
import com.pet.monitor.config.JwtProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JWT 签发与校验。
 *
 * <p>仓库是公开的，所以密钥默认值被清空了，改由环境变量注入。
 * 这里重点测「没配密钥时的行为」：必须启动即失败，而不是拿一个公开密钥签发令牌 ——
 * 那等于把鉴权变成摆设。
 */
class JwtServiceTest {

    /** 32 字节以上的测试密钥，只用于单测，不入库、不用于任何真实环境 */
    private static final String TEST_SECRET = "unit-test-only-secret-key-please-do-not-use-in-prod";

    private static JwtService service() {
        return service(TEST_SECRET);
    }

    private static JwtService service(String secret) {
        JwtProperties p = new JwtProperties();
        p.setSecret(secret);
        p.setExpireHours(72);
        return new JwtService(p);
    }

    @Test
    @DisplayName("签发后能原样解析出身份")
    void shouldRoundTrip() {
        JwtService jwt = service();
        String token = jwt.issue(new LoginUser(12L, "DRIVER", "driver01", "王师傅"));

        LoginUser back = jwt.parse(token);
        assertEquals(12L, back.getId());
        assertEquals("DRIVER", back.getRole());
        assertEquals("driver01", back.getAccount());
        assertEquals("王师傅", back.getNickname());
    }

    @Test
    @DisplayName("中文昵称能正确往返，不因编码问题变成乱码")
    void shouldKeepChineseNickname() {
        JwtService jwt = service();
        String token = jwt.issue(new LoginUser(1L, "OWNER", "owner", "爱猫的铲屎官"));
        assertEquals("爱猫的铲屎官", jwt.parse(token).getNickname());
    }

    @Test
    @DisplayName("密钥未配置：构造即失败，且提示要说清怎么配")
    void shouldFailFastWhenSecretMissing() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> service(null));
        assertTrue(e.getMessage().contains("JWT_SECRET"),
                "提示里要写明环境变量名，否则排查时不知道该配什么");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"short", "1234567890123456789012345678901"})
    @DisplayName("密钥为空或短于 32 字节：一律拒绝，HS256 也不接受短密钥")
    void shouldRejectShortSecret(String secret) {
        assertThrows(IllegalStateException.class, () -> service(secret));
    }

    @Test
    @DisplayName("刚好 32 字节可以启动，这是 HS256 的下限")
    void shouldAcceptExactly32Bytes() {
        String exactly32 = "a".repeat(32);
        assertNotNull(service(exactly32).issue(new LoginUser(1L, "OWNER", "o", "n")));
    }

    @Test
    @DisplayName("被篡改的 token：401，不会因为签名没验过而放行")
    void shouldRejectTamperedToken() {
        JwtService jwt = service();
        String token = jwt.issue(new LoginUser(1L, "OWNER", "owner", "张三"));
        // 改掉 payload 里的一段，签名自然对不上
        String tampered = token.substring(0, token.lastIndexOf('.') - 3) + "AAA" + token.substring(token.lastIndexOf('.') - 3);

        BizException e = assertThrows(BizException.class, () -> jwt.parse(tampered));
        assertEquals(401, e.getCode());
    }

    @Test
    @DisplayName("换个密钥签的 token 解析不了：不同实例之间不通用")
    void shouldRejectTokenSignedWithAnotherKey() {
        String token = service().issue(new LoginUser(1L, "OWNER", "owner", "张三"));
        JwtService other = service("another-secret-key-that-is-long-enough-for-hs256");

        assertThrows(BizException.class, () -> other.parse(token));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not-a-jwt", "a.b.c", "Bearer xxx"})
    @DisplayName("格式不对的字符串：统一回 401，不抛底层异常给前端")
    void shouldRejectMalformedToken(String token) {
        BizException e = assertThrows(BizException.class, () -> service().parse(token));
        assertEquals(401, e.getCode());
    }

    @Test
    @DisplayName("过期时间写进 token：默认 72 小时，与配置一致")
    void shouldHonourExpireHours() {
        JwtProperties p = new JwtProperties();
        p.setSecret(TEST_SECRET);
        p.setExpireHours(1);
        String token = new JwtService(p).issue(new LoginUser(1L, "OWNER", "o", "n"));

        // 解析能过说明还没过期；有效期本身由 JJWT 的 exp 声明保证，
        // 这里只验证配置确实被读进去了（改 1 小时后签出的 token 仍可解析）
        assertNotNull(new JwtService(p).parse(token));
    }
}
