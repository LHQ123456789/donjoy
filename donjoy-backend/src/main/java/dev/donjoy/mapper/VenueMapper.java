package dev.donjoy.mapper;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import dev.donjoy.dto.VenueViews.*;
import dev.donjoy.entity.CourtSlot;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDate;
import java.util.List;

public interface VenueMapper {
    Page<Sport> sports(Page<Sport> page);
    Page<Venue> venues(Page<Venue> page, @Param("sportId") Long sportId,
                       @Param("area") String area, @Param("keyword") String keyword);
    Venue venue(@Param("id") long id);
    List<Venue> catalog(@Param("ids") List<Long> ids, @Param("sportId") Long sportId);
    @org.apache.ibatis.annotations.Select("SELECT COUNT(*) FROM dj_sport WHERE id=#{id}")
    int sportExists(long id);
    List<Venue> coordinates();
    Long lockAnyVenue(long id);
    int addVenue(Venue venue);
    int changeVenue(@Param("id") long id, @Param("v") Change change);
    int enqueue(Invalidation event);
    int acknowledge(long id);
    List<Invalidation> pending();
    List<Long> enabledVenueIds();
    Long lockVenue(@Param("id") long id);
    List<Court> courts(@Param("venueId") long venueId);
    Page<Slot> slots(Page<Slot> page, @Param("venueId") long venueId,
                     @Param("date") LocalDate date, @Param("courtId") Long courtId);
    Slot slot(@Param("id") long id);
    CourtSlot lockSlot(@Param("id") long id);
    int updateOpen(@Param("id") long id, @Param("open") boolean open);
    int publishDay(@Param("venueId") long venueId, @Param("day") LocalDate day);
}
