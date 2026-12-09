package com.pet.monitor.controller;

import com.pet.monitor.common.R;
import com.pet.monitor.domain.dto.WaybillCancelRequest;
import com.pet.monitor.domain.dto.WaybillCreateRequest;
import com.pet.monitor.domain.vo.WaybillCreateVO;
import com.pet.monitor.domain.vo.WaybillDetailVO;
import com.pet.monitor.domain.vo.WaybillListVO;
import com.pet.monitor.service.WaybillService;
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
@RequestMapping("/waybill")
@RequiredArgsConstructor
public class WaybillController {

    private final WaybillService waybillService;

    /** GET /api/v1/waybill/list?status=ALL&keyword=布丁&page=1&pageSize=10 */
    @GetMapping("/list")
    public R<WaybillListVO> list(@RequestParam(required = false) String status,
                                 @RequestParam(required = false) Integer page,
                                 @RequestParam(required = false) Integer pageSize,
                                 @RequestParam(required = false) String keyword) {
        return R.ok(waybillService.list(status, page, pageSize, keyword));
    }

    /** GET /api/v1/waybill/detail?id=PT202610260001（id 或运单号都认） */
    @GetMapping("/detail")
    public R<WaybillDetailVO> detail(@RequestParam String id) {
        return R.ok(waybillService.detail(id));
    }

    /** GET /api/v1/waybill/route?id=PT202610260001 规划路径（途经点序列，地图页画线用） */
    @GetMapping("/route")
    public R<Map<String, Object>> route(@RequestParam String id) {
        return R.ok(waybillService.route(id));
    }

    /** POST /api/v1/waybill/create 下单，返回运单 id 供前端跳详情 */
    @PostMapping("/create")
    public R<WaybillCreateVO> create(@Valid @RequestBody WaybillCreateRequest req) {
        return R.ok(waybillService.create(req));
    }

    /** POST /api/v1/waybill/cancel 取消（仅待揽收），body: {id, reason?} */
    @PostMapping("/cancel")
    public R<Void> cancel(@Valid @RequestBody WaybillCancelRequest req) {
        waybillService.cancel(req);
        return R.ok();
    }
}
