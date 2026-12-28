package dev.donjoy.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import dev.donjoy.dto.VenueViews.Nearby;
import dev.donjoy.dto.VenueViews.Venue;
import dev.donjoy.mapper.VenueMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.data.geo.*;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class VenueGeo {
    static final double MAX_LAT = 85.05112878;
    private final VenueRedis keys;
    private final VenueMapper mapper;
    private final StringRedisTemplate redis;

    // 小型场馆目录按需整批发布。先建临时索引，再原子替换，旧加载者不能恢复已失效的索引。
    private static final DefaultRedisScript<Long> BUILD = new DefaultRedisScript<>(
            "if redis.call('get',KEYS[1])~=ARGV[1] then return 0 end " +
            "for i=2,#ARGV,3 do redis.call('geoadd',KEYS[3],ARGV[i],ARGV[i+1],ARGV[i+2]) " +
            "if i==2 then redis.call('expire',KEYS[3],300) end end " +
            "redis.call('rename',KEYS[3],KEYS[2]) return 1",Long.class);

    private boolean ready(String key) {
        if (Boolean.TRUE.equals(redis.hasKey(key))) return true;
        String token = keys.acquire(key);
        if (token == null) return false;
        try {
            if (Boolean.TRUE.equals(redis.hasKey(key))) return true;
            List<String> args = new ArrayList<>();
            args.add(token);
            for (Venue row : mapper.coordinates()) {
                if (Math.abs(row.getLatitude().doubleValue()) > MAX_LAT) return false;
                args.add(row.getLongitude().toPlainString());
                args.add(row.getLatitude().toPlainString());
                args.add(row.getId().toString());
            }
            return args.size()>1 && Long.valueOf(1).equals(redis.execute(BUILD,
                    Arrays.asList(keys.lock(key),key,key+":"+token),args.toArray()));
        } finally {
            keys.release(key,token);
        }
    }

    // null 表示需要降级，空集合表示范围内确实没有候选。
    private List<Long> candidates(double lon,double lat,double meters) {
        String key = keys.geo();
        try {
            if (!ready(key)) return null;
            // GEO 坐标经过量化，略微扩大候选范围，最后按库中坐标精确过滤。
            Circle area = new Circle(new Point(lon,lat),new Distance((meters+2)/1000,Metrics.KILOMETERS));
            GeoResults<GeoLocation<String>> found = redis.opsForGeo().radius(key,area);
            if (found == null || (found.getContent().isEmpty() && !Boolean.TRUE.equals(redis.hasKey(key)))) return null;
            return found.getContent().stream().map(r -> Long.valueOf(r.getContent().getName())).collect(Collectors.toList());
        } catch (DataAccessException | NumberFormatException ex) {
            log.warn("场馆 GEO 不可用，改用数据库坐标计算距离 {}",ex.getClass().getSimpleName());
            return null;
        }
    }

    public Page<Nearby> search(double lon,double lat,double meters,Long sportId,Page<Nearby> page) {
        List<Long> ids = candidates(lon,lat,meters);
        if (ids != null && ids.isEmpty()) return page;
        List<Nearby> matches = new ArrayList<>();
        for (Venue venue : mapper.catalog(ids,sportId)) {
            double distance = distance(lon,lat,venue.getLongitude().doubleValue(),venue.getLatitude().doubleValue());
            if (distance > meters) continue;
            Nearby result = new Nearby();
            BeanUtils.copyProperties(venue,result);
            result.setDistanceMeters(distance);
            matches.add(result);
        }
        matches.sort(Comparator.comparingDouble(Nearby::getDistanceMeters).thenComparing(Nearby::getId));
        int from = (int)Math.min(matches.size(),page.offset());
        int to = (int)Math.min(matches.size(),from+page.getSize());
        page.setTotal(matches.size());
        page.setRecords(matches.subList(from,to));
        return page;
    }

    // 球面直线距离，半径取 Redis GEO 使用的地球半径。降级时沿用同一算法。
    private static double distance(double x,double y,double x2,double y2) {
        double dy = Math.sin(Math.toRadians(y2-y)/2);
        double dx = Math.sin(Math.toRadians(x2-x)/2);
        double a = dy*dy + Math.cos(Math.toRadians(y))*Math.cos(Math.toRadians(y2))*dx*dx;
        return 2*6372797.560856*Math.asin(Math.sqrt(Math.min(a,1)));
    }
}
