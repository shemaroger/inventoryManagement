package com.company.tai.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Small, named thread pools for work that must not slow down or roll back the request that
 * triggered it. Plain executors rather than @Async, so callers decide exactly when to hand off
 * (typically after their transaction commits).
 */
@Configuration
public class BackgroundExecutors {

    // Emails go out from here so a slow or failing SMTP server never holds up a sale or approval.
    @Bean(name = "notificationExecutor", destroyMethod = "shutdown")
    public ThreadPoolTaskExecutor notificationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("notify-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(1000);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(20);
        executor.initialize();
        return executor;
    }

    // One thread on purpose: reorder checks run strictly one after another, so two stock
    // movements landing together can never both decide to raise a request for the same product.
    @Bean(name = "reorderExecutor", destroyMethod = "shutdown")
    public ThreadPoolTaskExecutor reorderExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("reorder-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(10_000);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(20);
        executor.initialize();
        return executor;
    }
}
