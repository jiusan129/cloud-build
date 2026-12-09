package com.pet.monitor.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "pet.jwt")
public class JwtProperties {

    /** HS256 密钥，至少 32 字节；生产环境用环境变量 JWT_SECRET 覆盖 */
    private String secret = "pet-monitor-demo-secret-key-please-change-in-prod";

    /** token 有效期（小时） */
    private long expireHours = 72;
}
