package com.pet.monitor.job;

import com.pet.monitor.service.EtaRecordService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * ETA 预测落表 + 签收后误差回填。
 * 落表节奏跟采样一致（3 分钟），回填每轮顺手扫一遍已签收的单。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "pet.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class EtaJob {

    private final EtaRecordService etaRecordService;

    @Scheduled(fixedDelayString = "${pet.scheduler.eta-ms:180000}",
            initialDelayString = "${pet.scheduler.init-delay-ms:50000}")
    public void run() {
        try {
            int saved = etaRecordService.record();
            int filled = etaRecordService.backfill();
            if (saved > 0 || filled > 0) {
                log.info("ETA 任务：新增预测 {} 条，回填误差 {} 条", saved, filled);
            }
        } catch (Exception e) {
            log.error("ETA 任务异常：{}", e.getMessage(), e);
        }
    }
}
