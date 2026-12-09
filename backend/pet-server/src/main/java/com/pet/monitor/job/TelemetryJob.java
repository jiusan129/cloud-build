package com.pet.monitor.job;

import com.pet.monitor.service.AlarmScanService;
import com.pet.monitor.service.TelemetryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 采样入库 + 告警扫描。
 *
 * 两件事绑在同一个任务里是有意的：告警必须看「刚入库的这一条」，
 * 如果拆成两个独立任务，扫描可能抢在入库之前跑，异常就要晚一个周期才发现。
 *
 * 用 fixedDelay 而不是 fixedRate：上一轮没跑完不该叠着再来一轮。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "pet.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class TelemetryJob {

    private final TelemetryService telemetryService;
    private final AlarmScanService alarmScanService;

    @Scheduled(fixedDelayString = "${pet.scheduler.telemetry-ms:180000}",
            initialDelayString = "${pet.scheduler.init-delay-ms:20000}")
    public void run() {
        long start = System.currentTimeMillis();
        try {
            int moved = telemetryService.tick();
            int alarms = alarmScanService.scan();
            log.info("遥测周期完成：推进 {} 单，新增告警 {} 条，耗时 {}ms",
                    moved, alarms, System.currentTimeMillis() - start);
        } catch (Exception e) {
            // 调度任务抛异常会被吞掉且不再重试，这里必须自己兜住
            log.error("遥测周期异常：{}", e.getMessage(), e);
        }
    }
}
