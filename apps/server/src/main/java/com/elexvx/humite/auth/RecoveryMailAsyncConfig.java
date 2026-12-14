package com.elexvx.humite.auth;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Dedicated bounded executor for post-commit recovery email delivery so SMTP network stalls
 * cannot hold JDBC transactions/connections or create an account-existence timing oracle.
 */
@Configuration
@Profile("api")
public class RecoveryMailAsyncConfig {
    private static final Logger log = LoggerFactory.getLogger(RecoveryMailAsyncConfig.class);

    @Bean(name = "recoveryMailExecutor")
    public Executor recoveryMailExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("humite-recovery-mail-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(128);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.setRejectedExecutionHandler((runnable, pool) -> {
            log.warn("Recovery mail queue is saturated (active={}, queued={}); rejecting task to protect HTTP workers",
                    pool.getActiveCount(), pool.getQueue().size());
            throw new RejectedExecutionException("Recovery mail executor queue is full");
        });
        executor.initialize();
        return executor;
    }
}
