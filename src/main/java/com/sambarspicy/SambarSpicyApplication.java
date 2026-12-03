package com.sambarspicy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@SpringBootApplication
@EnableAsync
public class SambarSpicyApplication {

    private static final Logger log = LoggerFactory.getLogger(SambarSpicyApplication.class);

    public static void main(String[] args) {
        SpringApplication.run(SambarSpicyApplication.class, args);
    }

    /**
     * Bounded async executor for non-critical background tasks such as audit logging.
     */
    @Bean(name = "auditTaskExecutor")
    public TaskExecutor auditTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("audit-async-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(5);
        executor.setRejectedExecutionHandler((runnable, pool) ->
                log.warn("Audit async task queue is full; dropping audit event to avoid delaying billing"));
        executor.initialize();
        return executor;
    }

    /**
     * Bounded async executor for non-blocking external I/O (ImageKit cleanup, Redis invalidation).
     */
    @Bean(name = "backgroundIoExecutor")
    public TaskExecutor backgroundIoExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("bg-io-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(5);
        executor.setRejectedExecutionHandler((runnable, pool) ->
                log.warn("Background I/O task queue is full; dropping task to avoid delaying request"));
        executor.initialize();
        return executor;
    }
}
