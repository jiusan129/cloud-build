package com.pet.monitor.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * 定时任务装配。
 *
 * 默认单线程的调度器有个坑：一个任务跑慢了（比如停留点聚类在大表上），
 * 其余任务会顺延，采样周期就不再是 3 分钟。
 * 这里给 4 个线程，遥测/告警/停留点/ETA 各占一条，互不阻塞。
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {

    @Bean
    public ThreadPoolTaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler s = new ThreadPoolTaskScheduler();
        s.setPoolSize(4);
        s.setThreadNamePrefix("pet-job-");
        // 关机时等在跑的任务收尾，避免半条轨迹写进库
        s.setWaitForTasksToCompleteOnShutdown(true);
        s.setAwaitTerminationSeconds(20);
        return s;
    }
}
