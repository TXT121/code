package com.zzyl.nursing.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 环境遥测异步批量落库与实时预警评估专用线程池配置
 * 严格遵循手动 ThreadPoolExecutor 构造，禁用 Executors 隐式无界队列
 */
@Configuration
public class EnvIngestThreadPoolConfig
{
    private static final int CORE_POOL_SIZE = 2;
    private static final int MAX_POOL_SIZE = 4;
    private static final long KEEP_ALIVE_SECONDS = 60L;
    private static final int TASK_QUEUE_CAPACITY = 128;
    private static final int ALERT_QUEUE_CAPACITY = 2048;

    @Bean(name = "envIngestFlushExecutor")
    public ThreadPoolExecutor envIngestFlushExecutor()
    {
        AtomicInteger threadIndex = new AtomicInteger(1);
        ThreadFactory namedFactory = runnable -> {
            Thread thread = new Thread(runnable, "env-ingest-flush-" + threadIndex.getAndIncrement());
            thread.setDaemon(false);
            return thread;
        };

        return new ThreadPoolExecutor(
                CORE_POOL_SIZE,
                MAX_POOL_SIZE,
                KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(TASK_QUEUE_CAPACITY),
                namedFactory,
                new ThreadPoolExecutor.CallerRunsPolicy()
        );
    }

    /**
     * 实时双级预警评估线程池：独立于落库池，确保高并发压测时不阻塞 HTTP 工作线程
     */
    @Bean(name = "envAlertEvalExecutor")
    public ThreadPoolExecutor envAlertEvalExecutor()
    {
        AtomicInteger threadIndex = new AtomicInteger(1);
        ThreadFactory namedFactory = runnable -> {
            Thread thread = new Thread(runnable, "env-alert-eval-" + threadIndex.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };

        return new ThreadPoolExecutor(
                CORE_POOL_SIZE,
                MAX_POOL_SIZE,
                KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(ALERT_QUEUE_CAPACITY),
                namedFactory,
                new ThreadPoolExecutor.DiscardOldestPolicy()
        );
    }
}
