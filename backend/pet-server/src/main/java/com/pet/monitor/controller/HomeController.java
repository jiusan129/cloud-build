package com.pet.monitor.controller;

import com.pet.monitor.common.R;
import com.pet.monitor.service.HomeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 三个端的首页聚合：路径与前端 mock 一一对应 */
@RestController
@RequiredArgsConstructor
public class HomeController {

    private final HomeService homeService;

    /** GET /api/v1/home/overview 通用首页（客户端视角为主） */
    @GetMapping("/home/overview")
    public R<Map<String, Object>> overview() {
        return R.ok(homeService.overview());
    }

    /** GET /api/v1/driver/home 司机工作台 */
    @GetMapping("/driver/home")
    public R<Map<String, Object>> driverHome() {
        return R.ok(homeService.driverHome());
    }

    /** GET /api/v1/cs/home 客服工单台 */
    @GetMapping("/cs/home")
    public R<Map<String, Object>> csHome() {
        return R.ok(homeService.csHome());
    }
}
