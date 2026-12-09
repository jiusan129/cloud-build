package com.pet.monitor.controller;

import com.pet.monitor.common.R;
import com.pet.monitor.domain.vo.EtaCompareVO;
import com.pet.monitor.service.EtaService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/eta")
@RequiredArgsConstructor
public class EtaController {

    private final EtaService etaService;

    @GetMapping("/compare")
    public R<EtaCompareVO> compare(@RequestParam String waybillNo) {
        return R.ok(etaService.compare(waybillNo));
    }
}
