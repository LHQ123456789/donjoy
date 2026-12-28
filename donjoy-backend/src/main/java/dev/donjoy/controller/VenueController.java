package dev.donjoy.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import dev.donjoy.config.Access;
import dev.donjoy.dto.Result;
import dev.donjoy.dto.VenueViews.Availability;
import dev.donjoy.service.VenueService;
import dev.donjoy.service.VenueEditor;
import dev.donjoy.dto.VenueViews.Change;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.Collections;

import static dev.donjoy.config.Access.Level.*;

@RestController
@RequiredArgsConstructor
public class VenueController {
    private final VenueService service;
    private final VenueEditor editor;

    private Result list(Page<?> page) {
        return Result.ok(page.getRecords(),page.getTotal());
    }

    @Access(PUBLIC)
    @GetMapping("/sports")
    public Result sports(@RequestParam(defaultValue="1") int page,
                         @RequestParam(defaultValue="20") int size) {
        return list(service.sports(page,size));
    }

    @Access(PUBLIC)
    @GetMapping("/venues")
    public Result venues(@RequestParam(required=false) Long sportId,
                         @RequestParam(required=false) String area,
                         @RequestParam(required=false) String keyword,
                         @RequestParam(defaultValue="1") int page,
                         @RequestParam(defaultValue="20") int size) {
        return list(service.venues(sportId,area,keyword,page,size));
    }

    @Access(PUBLIC)
    @GetMapping("/venues/nearby")
    public Result nearby(@RequestParam double longitude, @RequestParam double latitude,
                         @RequestParam(defaultValue="5000") double radiusMeters,
                         @RequestParam(required=false) Long sportId,
                         @RequestParam(defaultValue="1") int page,
                         @RequestParam(defaultValue="20") int size) {
        return list(service.nearby(longitude,latitude,radiusMeters,sportId,page,size));
    }

    @Access(ADMIN)
    @PostMapping("/admin/venues")
    public Result create(@RequestBody Change change) {
        return Result.ok(Collections.singletonMap("id",editor.create(change)));
    }

    @Access(ADMIN)
    @PatchMapping("/admin/venues/{id}")
    public Result edit(@PathVariable long id,@RequestBody Change change) {
        editor.edit(id,change);
        return Result.ok();
    }

    @Access(PUBLIC)
    @GetMapping("/venues/{id}")
    public Result venue(@PathVariable long id) {
        return Result.ok(service.venue(id));
    }

    @Access(PUBLIC)
    @GetMapping("/venues/{id}/courts")
    public Result courts(@PathVariable long id) {
        return Result.ok(service.courts(id));
    }

    @Access(PUBLIC)
    @GetMapping("/venues/{id}/slots")
    public Result slots(@PathVariable long id,
                        @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate date,
                        @RequestParam(required=false) Long courtId,
                        @RequestParam(defaultValue="1") int page,
                        @RequestParam(defaultValue="112") int size) {
        return list(service.slots(id,date,courtId,page,size));
    }

    @Access(PUBLIC)
    @GetMapping("/slots/{id}")
    public Result slot(@PathVariable long id) {
        return Result.ok(service.slot(id));
    }

    @Access(ADMIN)
    @PostMapping("/admin/venues/{id}/publish")
    public Result publish(@PathVariable long id) {
        return Result.ok(Collections.singletonMap("inserted",service.publish(id)));
    }

    @Access(ADMIN)
    @PutMapping("/admin/slots/{id}/availability")
    public Result availability(@PathVariable long id, @RequestBody Availability change) {
        return Result.ok(service.setAvailability(id,change));
    }
}
