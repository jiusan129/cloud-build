package com.pet.monitor.controller;

import com.pet.monitor.common.R;
import com.pet.monitor.service.MessageService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/message")
@RequiredArgsConstructor
public class MessageController {

    private final MessageService messageService;

    /** GET /api/v1/message/list?type=ALARM|WAYBILL|SYSTEM|ALL */
    @GetMapping("/list")
    public R<Map<String, Object>> list(@RequestParam(required = false) String type) {
        return R.ok(messageService.list(type));
    }

    /** POST /api/v1/message/read body: {id} 或 {all:true} */
    @PostMapping("/read")
    public R<Map<String, Object>> read(@RequestBody Map<String, Object> body) {
        Long id = body.get("id") == null ? null : Long.valueOf(String.valueOf(body.get("id")));
        Boolean all = body.get("all") == null ? null : Boolean.valueOf(String.valueOf(body.get("all")));
        return R.ok(messageService.read(id, all));
    }

    /**
     * POST /api/v1/message/subscribe body: {tmplKey, tmplId, count}
     * 微信订阅消息的一次授权记一笔额度；userId 由登录态决定，不接受前端指定。
     */
    @PostMapping("/subscribe")
    public R<Map<String, Object>> subscribe(@RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> b = body == null ? Map.of() : body;
        String tmplKey = b.get("tmplKey") == null ? null : String.valueOf(b.get("tmplKey"));
        String tmplId = b.get("tmplId") == null ? null : String.valueOf(b.get("tmplId"));
        Integer count = b.get("count") == null ? null : Integer.valueOf(String.valueOf(b.get("count")));
        return R.ok(messageService.subscribe(tmplKey, tmplId, count));
    }

    /** GET /api/v1/message/subscribe 查询剩余推送额度 */
    @GetMapping("/subscribe")
    public R<Map<String, Object>> quota() {
        return R.ok(messageService.quota());
    }
}
