package dev.donjoy.service;

import dev.donjoy.dto.VenueViews.*;
import dev.donjoy.mapper.VenueMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class VenueEditor {
    private final VenueMapper mapper;
    private final ApplicationEventPublisher events;

    @Transactional
    public long create(Change change) {
        validate(change,true);
        if (change.getSportId() == null || change.getSportId() <= 0 ||
                mapper.sportExists(change.getSportId()) == 0) {
            throw invalid("请选择已存在的运动类型");
        }
        Venue venue = new Venue();
        BeanUtils.copyProperties(change,venue);
        mapper.addVenue(venue);
        enqueue(venue.getId());
        return venue.getId();
    }

    @Transactional
    public void edit(long id,Change change) {
        if (id < 1) throw invalid("编号必须为正整数");
        validate(change,false);
        if (mapper.lockAnyVenue(id) == null) throw new VenueException(NOT_FOUND,"VENUE_NOT_FOUND","场馆不存在");
        mapper.changeVenue(id,change);
        enqueue(id);
    }

    private void enqueue(long id) {
        Invalidation event = new Invalidation();
        event.setVenueId(id);
        mapper.enqueue(event);
        events.publishEvent(event);
    }

    private VenueException invalid(String message) {
        return new VenueException(BAD_REQUEST,"INVALID_VENUE",message);
    }

    private void validate(Change c,boolean create) {
        if (c == null) throw invalid("请填写场馆资料");
        if (create && Boolean.FALSE.equals(c.getEnabled())) throw invalid("新建场馆默认上架");
        if (!create && c.getSportId()!=null) throw invalid("不支持修改已有场馆的运动类型");
        if (!create && c.getName()==null && c.getArea()==null && c.getAddress()==null &&
                c.getImageUrl()==null && c.getLongitude()==null && c.getLatitude()==null && c.getEnabled()==null) {
            throw invalid("至少填写一个修改字段");
        }
        c.setName(text(c.getName(),80,create));
        c.setArea(text(c.getArea(),40,create));
        c.setAddress(text(c.getAddress(),180,create));
        if (c.getImageUrl()!=null && c.getImageUrl().length()>512) throw invalid("图片地址过长");
        BigDecimal x=c.getLongitude(), y=c.getLatitude();
        if (create || x!=null || y!=null) {
            if (x==null || y==null || x.scale()>6 || y.scale()>6 ||
                    x.abs().compareTo(BigDecimal.valueOf(180))>0 || Math.abs(y.doubleValue())>VenueGeo.MAX_LAT) {
                throw invalid("经纬度需成对提交，小数最多六位，且在 GEO 范围内");
            }
        }
    }

    private String text(String value,int limit,boolean required) {
        if (!required && value==null) return null;
        if (value==null || value.trim().isEmpty() || value.trim().length()>limit) throw invalid("名称、区域或地址无效");
        return value.trim();
    }
}
