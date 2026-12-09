package com.pet.monitor.job;

import com.pet.monitor.service.StopPointService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 停留点识别。频率比采样低一个量级：
 * 聚类要扫最近 4 小时的轨迹，每 10 分钟一次足够，没必要跟着 3 分钟的采样节奏跑。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "pet.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class StopPointJob {

    private final StopPointService stopPointService;

    @Scheduled(fixedDelayString = "${pet.scheduler.stop-ms:600000}",
            initialDelayString = "${pet.scheduler.init-delay-ms:35000}")
    public void run() {
        try {
            int saved = stopPointService.recognize();
            if (saved > 0) {
                log.info("停留点任务：新增 {} 个", saved);
            }
        } catch (Exception e) {
            log.error("停留点任务异常：{}", e.getMessage(), e);
        }
    }
}
