package com.pet.monitor.config;

import com.pet.monitor.auth.AuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/**")
                // 只放行「拿凭证」的那几个接口，不要写成 /auth/**。
                // 原来整段放行，把 /auth/me 也一起放掉了 —— 它靠 UserContext 取当前用户，
                // 没人往 ThreadLocal 里放东西，于是永远回 401「未登录或登录已过期」，
                // 接口在文档里躺着、实际一次都没成功过。
                // 精确列举的另一个好处：以后往 /auth 下加接口默认是「需要登录」，而不是默认裸奔。
                .excludePathPatterns("/auth/wxlogin", "/auth/login", "/auth/bind", "/auth/demo",
                        "/auth/logout", "/error", "/doc/**");
    }

    /**
     * 小程序不受同源策略限制，但 Web 管理端和本地接口调试需要 CORS。
     * 毕设演示图省事全放开，上线要收敛到具体域名。
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }

    /**
     * 密码编码器：库里存 '{noop}123456' 这种带前缀的形式，
     * 换成 {bcrypt}$2a$... 时只改数据，代码零改动。
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }
}
