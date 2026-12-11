package com.ultimate00s.tripadvisor.common.writemode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class WriteModeFlagTests {

    /** 시각을 테스트가 직접 움직인다. */
    static final class MutableClock extends Clock {
        final AtomicLong millis = new AtomicLong(1_000_000);

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis.get());
        }

        @Override
        public long millis() {
            return millis.get();
        }
    }

    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> ops = mock(ValueOperations.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final MutableClock clock = new MutableClock();
    private final WriteModeFlag flag = new WriteModeFlag(redis, clock);

    WriteModeFlagTests() {
        when(redis.opsForValue()).thenReturn(ops);
    }

    @Test
    void changeIsPickedUpOnlyAfterFiveSeconds() {
        when(ops.get(WriteModeFlag.KEY)).thenReturn("NORMAL");
        assertThat(flag.isReadOnly()).isFalse();

        when(ops.get(WriteModeFlag.KEY)).thenReturn("READ_ONLY_NON_CRITICAL");
        clock.millis.addAndGet(WriteModeFlag.CACHE_MILLIS - 1);
        assertThat(flag.isReadOnly()).as("still cached").isFalse();
        verify(ops, times(1)).get(WriteModeFlag.KEY);

        clock.millis.addAndGet(1);
        assertThat(flag.isReadOnly()).as("refreshed").isTrue();
        verify(ops, times(2)).get(WriteModeFlag.KEY);
    }

    @Test
    void missingKeyUnknownValueAndRedisFailureAreNormal() {
        when(ops.get(anyString())).thenReturn(null);
        assertThat(flag.isReadOnly()).isFalse();

        when(ops.get(anyString())).thenReturn("MAINTENANCE");
        clock.millis.addAndGet(WriteModeFlag.CACHE_MILLIS);
        assertThat(flag.isReadOnly()).isFalse();

        when(ops.get(anyString())).thenReturn("READ_ONLY_NON_CRITICAL");
        clock.millis.addAndGet(WriteModeFlag.CACHE_MILLIS);
        assertThat(flag.isReadOnly()).isTrue();

        when(ops.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        clock.millis.addAndGet(WriteModeFlag.CACHE_MILLIS);
        assertThat(flag.isReadOnly()).isFalse();
    }
}
