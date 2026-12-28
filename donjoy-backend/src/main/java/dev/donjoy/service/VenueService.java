package dev.donjoy.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import dev.donjoy.dto.VenueViews.*;
import dev.donjoy.entity.CourtSlot;
import dev.donjoy.mapper.VenueMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class VenueService {
    public static final int DAYS = 14;
    private final VenueMapper mapper;
    private final Clock venueClock;
    private final VenueCache cache;
    private final VenueGeo geo;

    private <T> Page<T> page(int current, int size) {
        if (current < 1 || size < 1 || size > 200) {
            throw new VenueException(BAD_REQUEST,"INVALID_PAGE","页码至少为 1，每页 1 到 200 条");
        }
        Page<T> page = new Page<>(current, size);
        page.setOptimizeCountSql(false);
        return page;
    }

    private long id(long id) {
        if (id < 1) throw new VenueException(BAD_REQUEST,"INVALID_ID","编号必须为正整数");
        return id;
    }

    private String text(String value, int limit) {
        if (value == null || value.trim().isEmpty()) return null;
        if (value.trim().length() > limit) {
            throw new VenueException(BAD_REQUEST,"INVALID_FILTER","查询条件过长");
        }
        return value.trim();
    }

    private void checkDate(LocalDate date, LocalDate today) {
        if (date == null || date.isBefore(today) || !date.isBefore(today.plusDays(DAYS))) {
            throw new VenueException(BAD_REQUEST,"DATE_OUT_OF_RANGE","仅支持北京时间今天起的 14 天");
        }
    }

    public Page<Sport> sports(int current, int size) {
        return mapper.sports(page(current,size));
    }

    public Page<Venue> venues(Long sportId, String area, String keyword, int current, int size) {
        if (sportId != null) id(sportId);
        return mapper.venues(page(current,size),sportId,text(area,40),text(keyword,80));
    }

    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.SUPPORTS,readOnly=true)
    public Page<Nearby> nearby(double longitude,double latitude,double radiusMeters,Long sportId,int current,int size) {
        if (!Double.isFinite(longitude) || Math.abs(longitude)>180 ||
                !Double.isFinite(latitude) || Math.abs(latitude)>VenueGeo.MAX_LAT ||
                !Double.isFinite(radiusMeters) || radiusMeters<=0 || radiusMeters>100000) {
            throw new VenueException(BAD_REQUEST,"INVALID_GEO","请检查经纬度，半径须大于 0 且不超过 100000 米");
        }
        if (sportId!=null) id(sportId);
        return geo.search(longitude,latitude,radiusMeters,sportId,page(current,size));
    }

    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.SUPPORTS,readOnly=true)
    public Venue venue(long venueId) {
        Venue venue = cache.get(id(venueId));
        if (venue == null) throw new VenueException(NOT_FOUND,"VENUE_NOT_FOUND","场馆不存在或已下架");
        return venue;
    }

    public List<Court> courts(long venueId) {
        venue(venueId);
        return mapper.courts(venueId);
    }

    public Page<Slot> slots(long venueId, LocalDate date, Long courtId, int current, int size) {
        Page<Slot> request = page(current,size);
        LocalDateTime now = LocalDateTime.now(venueClock);
        checkDate(date,now.toLocalDate());
        venue(venueId);
        if (courtId != null) {
            id(courtId);
            if (mapper.courts(venueId).stream().noneMatch(c -> courtId.equals(c.getId()))) {
                throw new VenueException(NOT_FOUND,"COURT_NOT_FOUND","该场馆没有此可用场地");
            }
        }
        Page<Slot> result = mapper.slots(request,venueId,date,courtId);
        result.getRecords().forEach(s -> describe(s,now));
        return result;
    }

    public Slot slot(long slotId) {
        Slot slot = mapper.slot(id(slotId));
        if (slot == null) throw new VenueException(NOT_FOUND,"SLOT_NOT_FOUND","场次不存在或已下架");
        LocalDateTime now = LocalDateTime.now(venueClock);
        checkDate(slot.getPlayDate(),now.toLocalDate());
        return describe(slot,now);
    }

    private Slot describe(Slot slot, LocalDateTime now) {
        LocalDateTime start = slot.getPlayDate().atTime(slot.getStartHour(),0);
        slot.setStartTime(start);
        slot.setEndTime(start.plusHours(1));
        slot.setBookingDeadline(start);
        slot.setRefundDeadline(start.minusHours(1));
        if (!now.isBefore(start)) slot.setStatus("PAST");
        else if (!slot.isOpen()) slot.setStatus("CLOSED");
        // 支付超时不代表关单成功。占位记录存在就不能自行释放。
        slot.setBookable("AVAILABLE".equals(slot.getStatus()));
        return slot;
    }

    @Transactional
    public int publish(long venueId) {
        if (mapper.lockVenue(id(venueId)) == null) {
            throw new VenueException(NOT_FOUND,"VENUE_NOT_FOUND","场馆不存在或已下架");
        }
        LocalDate today = LocalDate.now(venueClock);
        int inserted = 0;
        for (int i=0; i<DAYS; i++) inserted += mapper.publishDay(venueId,today.plusDays(i));
        return inserted;
    }

    @Transactional
    public Slot setAvailability(long slotId, Availability change) {
        if (change == null || change.getOpen() == null) {
            throw new VenueException(BAD_REQUEST,"INVALID_AVAILABILITY","请指定 open 为 true 或 false");
        }
        CourtSlot locked = mapper.lockSlot(id(slotId));
        if (locked == null) throw new VenueException(NOT_FOUND,"SLOT_NOT_FOUND","找不到该场次");
        Slot current = slot(slotId);
        if ("PAST".equals(current.getStatus())) {
            throw new VenueException(CONFLICT,"SLOT_STARTED","场次已开始，不能调整");
        }
        if (locked.isOpen() == change.getOpen()) return current;
        if (mapper.updateOpen(slotId,change.getOpen()) != 1) {
            throw new VenueException(CONFLICT,"SLOT_OCCUPIED","场次仍有占位，不能调整");
        }
        return slot(slotId);
    }
}
