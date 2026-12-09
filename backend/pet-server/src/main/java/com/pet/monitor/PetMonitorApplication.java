package com.pet.monitor;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 宠物运输全程监控系统 —— 后端入口。
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@MapperScan("com.pet.monitor.mapper")
public class PetMonitorApplication {

    public static void main(String[] args) {
        SpringApplication.run(PetMonitorApplication.class, args);
    }
}
