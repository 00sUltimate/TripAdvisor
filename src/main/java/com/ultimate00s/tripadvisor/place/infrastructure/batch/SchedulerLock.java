package com.ultimate00s.tripadvisor.place.infrastructure.batch;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * scheduler_lock 행으로 여러 태스크 사이의 상호 배제를 한다. 만료 판단은 태스크마다 다른 앱 시계가 아니라 DB now() 로 한다.
 * 문장마다 따로 커밋되므로 PgBouncer transaction pooling 에서도 동작한다.
 */
@Component
public class SchedulerLock {

    // 동시에 같은 이름을 INSERT 하면 한쪽이 상대 커밋을 기다린 뒤 갱신된 행으로 WHERE 를 다시 평가해 실패한다.
    private static final String ACQUIRE = """
            INSERT INTO scheduler_lock (name, owner, locked_until)
            VALUES (?, ?, now() + ? * interval '1 millisecond')
            ON CONFLICT (name) DO UPDATE SET owner = excluded.owner, locked_until = excluded.locked_until
            WHERE scheduler_lock.locked_until < now()
            """;
    private static final String EXTEND = """
            UPDATE scheduler_lock SET locked_until = now() + ? * interval '1 millisecond'
            WHERE name = ? AND owner = ?
            """;
    private static final String RELEASE = "DELETE FROM scheduler_lock WHERE name = ? AND owner = ?";

    private static final Logger log = LoggerFactory.getLogger(SchedulerLock.class);
    private static final Duration RENEWER_STOP_TIMEOUT = Duration.ofSeconds(10);

    private final JdbcTemplate jdbc;

    public SchedulerLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 비어 있거나 만료된 잠금이면 owner 가 ttl 동안 갖고 true. */
    public boolean acquire(String name, UUID owner, Duration ttl) {
        return jdbc.update(ACQUIRE, name, owner, ttl.toMillis()) == 1;
    }

    /** owner 가 아직 갖고 있으면 지금부터 ttl 로 늘리고 true. false 면 잠금을 잃은 것이다. */
    public boolean extend(String name, UUID owner, Duration ttl) {
        return jdbc.update(EXTEND, ttl.toMillis(), name, owner) == 1;
    }

    /** owner 가 갖고 있을 때만 지운다. */
    public boolean release(String name, UUID owner) {
        return jdbc.update(RELEASE, name, owner) == 1;
    }

    /**
     * 새 소유자로 잠금을 잡고, 닫거나 maxHold 가 지날 때까지 ttl/3 마다 별도 스레드에서 연장한다.
     * 이미 다른 소유자가 갖고 있으면 empty. 닫으면 연장을 멈추고 해제한다.
     */
    public Optional<Lease> lease(String name, Duration ttl, Duration maxHold) {
        UUID owner = UUID.randomUUID();
        if (!acquire(name, owner, ttl)) {
            return Optional.empty();
        }
        ScheduledExecutorService renewer = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("scheduler-lock-" + name).daemon().factory());
        long period = ttl.toMillis() / 3;
        long start = System.nanoTime();
        renewer.scheduleAtFixedRate(() -> {
            // 멈춘 (hung) 실행이 잠금을 영원히 쥐지 않게 한다. 그 뒤 중복 실행은 실행 행의 stale 판정이 막는다.
            if (System.nanoTime() - start > maxHold.toNanos()) {
                log.warn("Stopped renewing scheduler lock {} (owner {}) after holding it for {}", name, owner,
                        maxHold);
                renewer.shutdown();
                return;
            }
            renew(name, owner, ttl);
        }, period, period, TimeUnit.MILLISECONDS);
        return Optional.of(new Lease(name, owner, renewer));
    }

    // 예외가 나가면 ScheduledExecutorService 가 이후 연장을 조용히 멈추므로 여기서 기록하고 다음 주기에 다시 시도한다.
    private void renew(String name, UUID owner, Duration ttl) {
        try {
            if (!extend(name, owner, ttl)) {
                log.error("Lost scheduler lock {} (owner {}): another task may run concurrently", name, owner);
            }
        } catch (RuntimeException e) {
            log.error("Failed to extend scheduler lock {} (owner {})", name, owner, e);
        }
    }

    /** 잡은 잠금. close 는 연장을 멈추고 해제하며, 해제 실패는 기록한 뒤 던진다 (try-with-resources 가 원래 예외에 붙인다). */
    public final class Lease implements AutoCloseable {

        private final String name;
        private final UUID owner;
        private final ScheduledExecutorService renewer;

        private Lease(String name, UUID owner, ScheduledExecutorService renewer) {
            this.name = name;
            this.owner = owner;
            this.renewer = renewer;
        }

        @Override
        public void close() {
            renewer.shutdown();
            try {
                if (!renewer.awaitTermination(RENEWER_STOP_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                    log.warn("Renewer of scheduler lock {} did not stop within {}", name, RENEWER_STOP_TIMEOUT);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            try {
                if (!release(name, owner)) {
                    log.error("Scheduler lock {} (owner {}) was already lost when released", name, owner);
                }
            } catch (DataAccessException e) {
                log.error("Failed to release scheduler lock {} (owner {})", name, owner, e);
                throw e;
            }
        }
    }
}
