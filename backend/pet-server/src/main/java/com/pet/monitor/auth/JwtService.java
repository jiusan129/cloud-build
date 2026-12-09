package com.pet.monitor.auth;

import com.pet.monitor.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * 无状态登录态：签发与校验 JWT。
 * 单机毕设场景不引入 Redis/Session，token 自带身份，服务重启也不掉线。
 */
@Service
public class JwtService {

    private final JwtProperties props;
    private final SecretKey key;

    public JwtService(JwtProperties props) {
        this.props = props;
        String secret = props.getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "JWT 密钥未配置或短于 32 字节。请设置环境变量 JWT_SECRET，"
                            + "本机演示可改用 --spring.profiles.active=local（见 application-local.yml）");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public String issue(LoginUser user) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .subject(String.valueOf(user.getId()))
                .claim("role", user.getRole())
                .claim("account", user.getAccount())
                .claim("nickname", user.getNickname())
                .issuedAt(new Date(now))
                .expiration(new Date(now + props.getExpireHours() * 3600_000L))
                .signWith(key)
                .compact();
    }

    public LoginUser parse(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(key).build()
                    .parseSignedClaims(token).getPayload();
            return new LoginUser(
                    Long.valueOf(claims.getSubject()),
                    claims.get("role", String.class),
                    claims.get("account", String.class),
                    claims.get("nickname", String.class));
        } catch (JwtException | IllegalArgumentException e) {
            throw new com.pet.monitor.common.BizException(401, "登录已过期，请重新授权登录");
        }
    }
}
