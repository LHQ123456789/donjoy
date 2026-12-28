package dev.donjoy.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

@Slf4j
@Component
public class VenueRedis {
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>(
            "if redis.call('get',KEYS[1])==ARGV[1] then return redis.call('del',KEYS[1]) end return 0",Long.class);
    private static final DefaultRedisScript<Long> STORE = new DefaultRedisScript<>(
            "if redis.call('get',KEYS[1])~=ARGV[1] then return 0 end " +
            "redis.call('set',KEYS[2],ARGV[2],'EX',ARGV[3]) return 1",Long.class);

    private final StringRedisTemplate redis;
    private final String prefix;

    public VenueRedis(StringRedisTemplate redis, @Value("${donjoy.venue.prefix:donjoy:venue:v1:}") String prefix) {
        this.redis = redis;
        this.prefix = prefix;
    }

    public String detail(long id) { return prefix+"{catalog}:detail:"+id; }
    public String geo() { return prefix+"{catalog}:geo"; }
    public String lock(String key) { return key+":lock"; }

    public String acquire(String key) {
        String token = UUID.randomUUID().toString();
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lock(key),token,Duration.ofSeconds(10)))
                ? token : null;
    }

    // 同时校验所有权与写入。租约过期或管理员已失效该锁时，旧任务无法覆盖新值。
    public void store(String key, String token, String value, int seconds) {
        redis.execute(STORE,Arrays.asList(lock(key),key),token,value,String.valueOf(seconds));
    }

    public void release(String key, String token) {
        try {
            redis.execute(RELEASE,Collections.singletonList(lock(key)),token);
        } catch (org.springframework.dao.DataAccessException ex) {
            log.warn("释放场馆缓存锁失败，等待租约到期 {}",key);
        }
    }

    public void invalidate(long id) {
        String key = detail(id);
        // 仅失效同一目录下的缓存及其写入凭证，四个键属于同一 Redis 哈希槽。
        redis.delete(Arrays.asList(key,lock(key),geo(),lock(geo())));
    }
}
