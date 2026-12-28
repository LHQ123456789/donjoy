package dev.donjoy.service;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
@EnableScheduling
@RequiredArgsConstructor
public class VenueRetryJob {
    private final VenueInvalidations invalidations;

    @Scheduled(fixedDelayString="${donjoy.venue.retry-ms:15000}")
    public void retry() {
        invalidations.retry();
    }
}
