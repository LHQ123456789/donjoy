package dev.donjoy.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.donjoy.dto.VenueViews.Venue;
import dev.donjoy.mapper.VenueMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;

@Slf4j
@Component
@RequiredArgsConstructor
public class VenueCache {
    private static final int HARD_SECONDS = 600;
    private static final int MISS_SECONDS = 30;
    private static final String ABSENT = "-";

    private final VenueMapper mapper;
    private final VenueRedis keys;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final ThreadPoolTaskExecutor venueRebuildPool;
    private final Clock clock;
    @Value("${donjoy.venue.hot-ids:1,2}")
    private Set<Long> hotIds;
    @Value("${donjoy.venue.cache-disabled:false}")
    private boolean cacheDisabled;

    @Data
    static class Entry {
        private Venue venue;
        private long refreshAt;
    }

    public Venue get(long id) {
        // 事务内读取自己的数据，不将未提交内容写到公共缓存。
        if (cacheDisabled || TransactionSynchronizationManager.isActualTransactionActive()) return mapper.venue(id);
        String key = keys.detail(id);
        String token;
        try {
            Entry hit = read(key,id);
            if (hit != null) {
                if (hit.venue != null && clock.millis() >= hit.refreshAt) refresh(id,key);
                return hit.venue;
            }
            token = keys.acquire(key);
            if (token == null) {
                // 冷启动没有旧值可用，短暂等待首个加载者。等待有上限，超时回源但不回填。
                for (int i=0; i<6; i++) {
                    Thread.sleep(20);
                    hit = read(key,id);
                    if (hit != null) return hit.venue;
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            token = null;
        } catch (DataAccessException unavailable) {
            log.warn("场馆详情缓存不可用，回源查询 {}",id);
            token = null;
        }
        return token == null ? mapper.venue(id) : load(id,key,token);
    }

    private Entry read(String key,long id) {
        String value = redis.opsForValue().get(key);
        if (value == null) return null;
        if (ABSENT.equals(value)) return new Entry();
        try {
            Entry entry = json.readValue(value,Entry.class);
            if (entry != null && entry.venue != null && Long.valueOf(id).equals(entry.venue.getId())) return entry;
        } catch (JsonProcessingException ex) {
            log.warn("场馆详情缓存格式错误，重新加载 {}",id);
        }
        return null;
    }

    private void refresh(long id,String key) {
        String token = keys.acquire(key);
        if (token == null) return;
        try {
            venueRebuildPool.execute(() -> {
                try {
                    load(id,key,token);
                } catch (RuntimeException failure) {
                    log.warn("场馆 {} 异步重建失败 {}",id,failure.getClass().getSimpleName());
                }
            });
        } catch (RejectedExecutionException busy) {
            keys.release(key,token);
            log.warn("场馆重建队列已满，继续返回旧值 {}",id);
        }
    }

    private Venue load(long id,String key,String token) {
        try {
            try {
                Entry latest = read(key,id);
                if (latest != null && (latest.venue == null || clock.millis() < latest.refreshAt)) return latest.venue;
            } catch (DataAccessException ex) {
                return mapper.venue(id);
            }
            Venue venue = mapper.venue(id);
            try {
                if (venue == null) {
                    keys.store(key,token,ABSENT,MISS_SECONDS);
                } else {
                    Entry entry = new Entry();
                    entry.venue = venue;
                    entry.refreshAt = hotIds.contains(id) ? clock.millis()+60000 : Long.MAX_VALUE;
                    keys.store(key,token,json.writeValueAsString(entry),HARD_SECONDS);
                }
            } catch (JsonProcessingException | DataAccessException writeFailed) {
                log.warn("场馆 {} 缓存回填失败，返回数据库结果",id);
            }
            return venue;
        } finally {
            keys.release(key,token);
        }
    }
}
