package com.pet.monitor.controller;

import com.pet.monitor.common.R;
import com.pet.monitor.domain.dto.LocationReportRequest;
import com.pet.monitor.service.CarrierService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/carrier")
@RequiredArgsConstructor
public class CarrierController {

    private final CarrierService carrierService;

    /** GET /api/v1/carrier/tasks?status=PENDING|RUNNING|ALL */
    @GetMapping("/tasks")
    public R<Map<String, Object>> tasks(@RequestParam(required = false) String status) {
        return R.ok(carrierService.tasks(status));
    }

    /** POST /api/v1/carrier/pickup 接单，body: {waybillNo} */
    @PostMapping("/pickup")
    public R<Map<String, Object>> pickup(@RequestBody Map<String, String> body) {
        return R.ok(carrierService.pickup(body.get("waybillNo")));
    }

    /** GET /api/v1/carrier/pool 抢单池（无司机的待揽收运单） */
    @GetMapping("/pool")
    public R<Map<String, Object>> pool() {
        return R.ok(carrierService.pool());
    }

    /** POST /api/v1/carrier/grab 认领抢单池里的运单，body: {waybillNo} */
    @PostMapping("/grab")
    public R<Map<String, Object>> grab(@RequestBody Map<String, String> body) {
        return R.ok(carrierService.grab(body.get("waybillNo")));
    }

    /** POST /api/v1/carrier/handover 到站交付（司机确认已交接，不等于客户签收），body: {waybillNo} */
    @PostMapping("/handover")
    public R<Map<String, Object>> handover(@RequestBody Map<String, String> body) {
        return R.ok(carrierService.handover(body.get("waybillNo")));
    }

    /** POST /api/v1/carrier/location 位置上报，body: {waybillNo, latitude, longitude, speed?, direction?} */
    @PostMapping("/location")
    public R<Map<String, Object>> location(@Valid @RequestBody LocationReportRequest req) {
        return R.ok(carrierService.reportLocation(req));
    }

    /** POST /api/v1/carrier/heartbeat 在线心跳（前台每 60 秒一次），返回当日累计在线时长 */
    @PostMapping("/heartbeat")
    public R<Map<String, Object>> heartbeat() {
        return R.ok(carrierService.heartbeat());
    }
}
