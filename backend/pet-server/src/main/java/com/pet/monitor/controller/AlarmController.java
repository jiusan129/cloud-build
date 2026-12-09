package com.pet.monitor.controller;

import com.pet.monitor.auth.LoginUser;
import com.pet.monitor.auth.UserContext;
import com.pet.monitor.common.BizException;
import com.pet.monitor.common.R;
import com.pet.monitor.domain.dto.AlarmHandleRequest;
import com.pet.monitor.domain.vo.AlarmListVO;
import com.pet.monitor.domain.vo.AlarmVO;
import com.pet.monitor.service.AlarmScanService;
import com.pet.monitor.service.AlarmService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/alarm")
@RequiredArgsConstructor
public class AlarmController {

    private final AlarmService alarmService;
    private final AlarmScanService alarmScanService;

    /**
     * GET /api/v1/alarm/list?level=CRITICAL&onlyUnhandled=true
     * 返回 {list,total,unhandled}，与小程序页面读取的结构保持一致。
     */
    @GetMapping("/list")
    public R<AlarmListVO> list(@RequestParam(required = false) String level,
                               @RequestParam(required = false) Boolean handled,
                               @RequestParam(required = false) Boolean onlyUnhandled) {
        return R.ok(alarmService.list(level, handled, onlyUnhandled));
    }

    @GetMapping("/detail")
    public R<AlarmVO> detail(@RequestParam Long id) {
        return R.ok(alarmService.detail(id));
    }

    /** POST /api/v1/alarm/handle 工单处理，body: {id, note}；处理人取自登录态 */
    @PostMapping("/handle")
    public R<AlarmVO> handle(@Valid @RequestBody AlarmHandleRequest req) {
        return R.ok(alarmService.handle(req));
    }

    /**
     * POST /api/v1/alarm/scan 立即执行一次全量巡检。
     *
     * 正常由定时任务驱动（3 分钟一轮），这个入口是给答辩演示和排障用的：
     * 想看某条规则是否真的会触发，不用干等下一轮。只读业务数据，不动配置。
     */
    @PostMapping("/scan")
    public R<Map<String, Object>> scanNow() {
        LoginUser me = UserContext.required();
        if (!"ADMIN".equals(me.getRole()) && !"CS".equals(me.getRole())) {
            throw new BizException(403, "仅管理员或客服可以手动巡检");
        }
        int raised = alarmScanService.scan();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("raised", raised);
        out.put("scannedAt", LocalDateTime.now());
        return R.ok(out);
    }
}
