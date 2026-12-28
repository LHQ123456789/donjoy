package dev.donjoy.service;

import dev.donjoy.dto.VenueViews.Invalidation;
import dev.donjoy.mapper.VenueMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Component
public class VenueInvalidations {
    private final VenueRedis keys;
    private final VenueMapper mapper;
    private final TransactionTemplate ack;

    public VenueInvalidations(VenueRedis keys,VenueMapper mapper,PlatformTransactionManager manager) {
        this.keys = keys;
        this.mapper = mapper;
        this.ack = new TransactionTemplate(manager);
        ack.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener
    public void committed(Invalidation event) {
        deliver(event);
    }

    private boolean deliver(Invalidation event) {
        try {
            keys.invalidate(event.getVenueId());
            // 原事务已经提交，确认任务需另开事务。重复删除没有副作用。
            ack.executeWithoutResult(status -> mapper.acknowledge(event.getId()));
            return true;
        } catch (RuntimeException unavailable) {
            log.warn("场馆 {} 失效任务 {} 保留待重试 {}",event.getVenueId(),event.getId(),
                    unavailable.getClass().getSimpleName());
            return false;
        }
    }

    public void retry() {
        for (Invalidation event : mapper.pending()) {
            if (!deliver(event)) break;
        }
    }
}
