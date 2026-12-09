package com.pet.monitor.controller;

import com.pet.monitor.common.R;
import com.pet.monitor.domain.vo.EnvSeriesVO;
import com.pet.monitor.service.EnvService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/env")
@RequiredArgsConstructor
public class EnvController {

    private final EnvService envService;

    @GetMapping("/series")
    public R<EnvSeriesVO> series(@RequestParam String waybillNo) {
        return R.ok(envService.series(waybillNo));
    }
}
