package dev.donjoy.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.time.Clock;
import java.time.ZoneId;

@Configuration
public class VenueConfig {
    @Bean(destroyMethod="shutdown")
    public org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor venueRebuildPool() {
        org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor pool =
                new org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor();
        pool.setCorePoolSize(2);
        pool.setMaxPoolSize(4);
        pool.setQueueCapacity(32);
        pool.setThreadNamePrefix("venue-rebuild-");
        pool.setRejectedExecutionHandler(new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());
        return pool;
    }

    @Bean
    public Clock venueClock() {
        return Clock.system(ZoneId.of("Asia/Shanghai"));
    }
}
