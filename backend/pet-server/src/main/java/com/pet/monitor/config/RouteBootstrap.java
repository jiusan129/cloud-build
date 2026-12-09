package com.pet.monitor.config;

import com.pet.monitor.service.RouteService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时补齐规划路径。
 *
 * 不放进定时任务里：路径是「派单时就该定下来的静态数据」，
 * 每轮巡检去补等于把一次性规划变成了常态开销；但老数据（迁移前没有路径的运单）
 * 又必须补上，否则第一轮 OFF_ROUTE 扫描会因为「没有基线」直接跳过，
 * 看起来就像规则没生效。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RouteBootstrap implements ApplicationRunner {

    private final RouteService routeService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            routeService.ensureForActive();
        } catch (Exception e) {
            // 建表脚本没跑、库暂时连不上，都不该让服务起不来
            log.warn("启动时补齐规划路径失败：{}", e.getMessage());
        }
    }
}
