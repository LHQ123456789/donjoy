package dev.donjoy.service;

import dev.donjoy.mapper.BookingMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.Clock;
import java.time.LocalDateTime;

@Slf4j
@Component
@EnableScheduling
@Profile({"local","booking-test"})
@ConditionalOnProperty(name="donjoy.booking.jobs",havingValue="true",matchIfMissing=true)
@RequiredArgsConstructor
public class BookingJobs {
    private final BookingService service;
    private final BookingMapper db;
    private final Clock venueClock;

    @Scheduled(fixedDelayString="${donjoy.booking.scan-ms:3000}")
    public void scan() {
        LocalDateTime now = LocalDateTime.now(venueClock);
        for (Long id : db.dueOrders(now)) {
            try {
                service.expire(id);
            } catch (RuntimeException failure) {
                log.warn("订单 {} 待核对，稍后重试，原因 {}",id,failure.getClass().getSimpleName());
                db.deferOrder(id,now.plusSeconds(30));
            }
        }
        for (Long id : db.dueRefunds(now)) {
            try {
                service.finishRefund(id);
            } catch (RuntimeException failure) {
                log.warn("退款 {} 未完成，稍后重试，原因 {}",id,failure.getClass().getSimpleName());
                db.deferRefund(id,now.plusSeconds(30));
            }
        }
    }
}
