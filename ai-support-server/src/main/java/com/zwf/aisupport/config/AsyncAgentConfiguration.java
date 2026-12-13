package com.zwf.aisupport.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

/**
 * 知识整理 Agent 的异步执行线程池与定时巡检配置。
 */
@Configuration
@EnableAsync
public class AsyncAgentConfiguration {
    @Bean(name = "knowledgeCurationExecutor")
    public Executor knowledgeCurationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(64);
        executor.setThreadNamePrefix("knowledge-agent-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(15);
        executor.initialize();
        return executor;
    }

    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(prefix = "app.ai.steward", name = "scheduled-enabled", havingValue = "true")
    static class ScheduledAgentConfiguration {
    }
}
