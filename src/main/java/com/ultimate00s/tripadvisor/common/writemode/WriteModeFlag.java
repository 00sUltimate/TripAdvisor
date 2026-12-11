package com.ultimate00s.tripadvisor.common.writemode;

import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Redis 플래그 app:write-mode 를 5초 캐시로 읽는다 (명세 4-2 · 1-10). 장애 · 키 없음 · 모르는 값은 NORMAL 이다. */
@Component
public class WriteModeFlag {

    static final String KEY = "app:write-mode";
    static final long CACHE_NANOS = 5_000_000_000L;
    private static final String READ_ONLY = "READ_ONLY_NON_CRITICAL";
    private static final String NORMAL = "NORMAL";

    private static final Logger log = LoggerFactory.getLogger(WriteModeFlag.class);

    private record Snapshot(boolean readOnly, long expiresAtNanos) {
    }

    private final StringRedisTemplate redis;
    private final LongSupplier nanoTime;
    // 불변 스냅샷 하나를 volatile 로 교체한다. 동시 갱신은 중복 GET 만 낳고 값은 어느 쪽이든 유효하다.
    // null 은 아직 읽지 않음 (항상 만료) 이다. nanoTime 의 원점이 임의라 sentinel 시각을 쓰지 않는다.
    private volatile Snapshot snapshot;

    @Autowired
    public WriteModeFlag(StringRedisTemplate redis) {
        this(redis, System::nanoTime);
    }

    WriteModeFlag(StringRedisTemplate redis, LongSupplier nanoTime) {
        this.redis = redis;
        this.nanoTime = nanoTime;
    }

    public boolean isReadOnly() {
        // 벽시계는 NTP 보정으로 뒤로 갈 수 있어 단조 시간을 쓴다. 비교는 오버플로에 안전한 차이 형태다.
        long now = nanoTime.getAsLong();
        Snapshot current = snapshot;
        if (current != null && now - current.expiresAtNanos() < 0) {
            return current.readOnly();
        }
        // 갱신은 5초에 한 번뿐이라 실패 WARN 도 5초에 한 번 (인스턴스당) 이다.
        Snapshot fresh = new Snapshot(read(), now + CACHE_NANOS);
        snapshot = fresh;
        return fresh.readOnly();
    }

    private boolean read() {
        String value;
        try {
            value = redis.opsForValue().get(KEY);
        } catch (RuntimeException e) {
            // 명세가 장애 시 NORMAL (fail-open) 을 정했으므로 예외를 로그만 남기고 쓰기를 허용한다.
            log.warn("Write mode flag read failed; treating as NORMAL", e);
            return false;
        }
        if (value == null || NORMAL.equals(value)) {
            return false;
        }
        if (READ_ONLY.equals(value)) {
            return true;
        }
        log.warn("Unknown write mode flag value {}; treating as NORMAL", value);
        return false;
    }
}
