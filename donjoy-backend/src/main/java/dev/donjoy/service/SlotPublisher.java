package dev.donjoy.service;

import dev.donjoy.mapper.VenueMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@EnableScheduling
@RequiredArgsConstructor
@ConditionalOnProperty(name="donjoy.slots.auto-publish", havingValue="true")
public class SlotPublisher {
    private final VenueMapper mapper;
    private final VenueService service;

    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron="0 0 0 * * *", zone="Asia/Shanghai")
    public void publish() {
        int count = 0;
        for (Long venueId : mapper.enabledVenueIds()) {
            count += service.publish(venueId);
        }
        log.info("动享排期完成，新增 {} 个时段", count);
    }
}
