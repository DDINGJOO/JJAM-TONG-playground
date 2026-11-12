package io.jjamtong.sandbox.executionnetty;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

@SpringBootApplication(scanBasePackages = {"io.jjamtong.sandbox.execution", "io.jjamtong.sandbox.executionnetty"})
public class ExecutionNettyApplication {
    public static void main(String[] args) { SpringApplication.run(ExecutionNettyApplication.class, args); }

    @Bean(destroyMethod = "shutdown")
    ThreadPoolExecutor probeBlockingExecutor() {
        return new ThreadPoolExecutor(4, 4, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(4),
                Thread.ofPlatform().name("probe-blocking-", 0).factory(), new ThreadPoolExecutor.AbortPolicy());
    }

    @Bean(destroyMethod = "dispose")
    Scheduler probeBlockingScheduler(ThreadPoolExecutor executor) {
        return Schedulers.fromExecutorService(executor, "probe-blocking");
    }
}
