package dev.donjoy.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

@Slf4j
@Component
public class BookingTransactions {
    private final TransactionTemplate tx;

    public BookingTransactions(PlatformTransactionManager manager) {
        tx = new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setTimeout(15);
    }

    public <T> T write(Supplier<T> action) {
        for (int attempt = 1; ; attempt++) {
            try {
                return tx.execute(status -> action.get());
            } catch (PessimisticLockingFailureException conflict) {
                // 此处事务已回滚。只对锁冲突在全新事务内重试。
                if (attempt >= 3) throw conflict;
                log.warn("预约事务锁冲突，第 {} 次重试", attempt);
                try {
                    Thread.sleep(ThreadLocalRandom.current().nextInt(10, 40) * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw conflict;
                }
            }
        }
    }
}
