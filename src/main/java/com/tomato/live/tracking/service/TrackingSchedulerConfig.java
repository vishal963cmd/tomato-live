package com.tomato.live.tracking.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration
public class TrackingSchedulerConfig {
    @Bean
    ThreadPoolTaskScheduler trackingScheduler(@Value("${app.tracking.threads:4}") int threads) {
        return scheduler(threads, "tracking-");
    }

    @Bean(name = "taskScheduler")
    @Primary
    ThreadPoolTaskScheduler taskScheduler(@Value("${app.jobs.threads:4}") int threads) {
        return scheduler(threads, "jobs-");
    }

    private ThreadPoolTaskScheduler scheduler(int threads, String prefix) {
        if (threads < 1) throw new IllegalArgumentException("Scheduler threads must be positive");
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(threads);
        scheduler.setThreadNamePrefix(prefix);
        scheduler.setRemoveOnCancelPolicy(true);
        return scheduler;
    }
}
