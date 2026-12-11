package com.ultimate00s.tripadvisor.common.writemode;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Redis 플래그 app:write-mode 를 5초 캐시로 읽는다 (명세 7-1). 장애 · 키 없음 · 모르는 값은 NORMAL 이다. */
@Component
public class WriteModeFlag {

    static final String KEY = "app:write-mode";
    static final long CACHE_MILLIS = 5_000;
    private static final String READ_ONLY = "READ_ONLY_NON_CRITICAL";
    private static final String NORMAL = "NORMAL";

    private static final Logger log = LoggerFactory.getLogger(WriteModeFlag.class);

    private record Snapshot(boolean readOnly, long expiresAtMillis) {
    }

    private final StringRedisTemplate redis;
    private final Clock clock;
    // 불변 스냅샷 하나를 volatile 로 교체한다. 동시 갱신은 중복 GET 만 낳고 값은 어느 쪽이든 유효하다.
    private volatile Snapshot snapshot = new Snapshot(false, Long.MIN_VALUE);

    @Autowired
    public WriteModeFlag(StringRedisTemplate redis) {
        this(redis, Clock.systemUTC());
    }

    WriteModeFlag(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    public boolean isReadOnly() {
        long now = clock.millis();
        Snapshot current = snapshot;
        if (now < current.expiresAtMillis()) {
            return current.readOnly();
        }
        // 갱신은 5초에 한 번뿐이라 실패 WARN 도 5초에 한 번 (인스턴스당) 이다.
        Snapshot fresh = new Snapshot(read(), now + CACHE_MILLIS);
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
