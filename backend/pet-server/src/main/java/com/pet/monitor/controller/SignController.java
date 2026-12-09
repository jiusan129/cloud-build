package com.pet.monitor.controller;

import com.pet.monitor.common.R;
import com.pet.monitor.domain.dto.SignSubmitRequest;
import com.pet.monitor.service.SignService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/sign")
@RequiredArgsConstructor
public class SignController {

    private final SignService signService;

    /** POST /api/v1/sign/submit 交接签收，返回回执号与签收时间 */
    @PostMapping("/submit")
    public R<Map<String, Object>> submit(@Valid @RequestBody SignSubmitRequest req) {
        return R.ok(signService.submit(req));
    }
}
