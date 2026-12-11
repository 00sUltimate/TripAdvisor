package com.ultimate00s.tripadvisor.common.writemode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class WriteModeFlagTests {

    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> ops = mock(ValueOperations.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final AtomicLong nanos = new AtomicLong(Long.MAX_VALUE - 1_000); // 오버플로 경계에서도 만료 비교가 맞아야 한다
    private final WriteModeFlag flag = new WriteModeFlag(redis, nanos::get);

    WriteModeFlagTests() {
        when(redis.opsForValue()).thenReturn(ops);
    }

    @Test
    void changeIsPickedUpOnlyAfterFiveSeconds() {
        when(ops.get(WriteModeFlag.KEY)).thenReturn("NORMAL");
        assertThat(flag.isReadOnly()).isFalse();

        when(ops.get(WriteModeFlag.KEY)).thenReturn("READ_ONLY_NON_CRITICAL");
        nanos.addAndGet(WriteModeFlag.CACHE_NANOS - 1);
        assertThat(flag.isReadOnly()).as("still cached").isFalse();
        verify(ops, times(1)).get(WriteModeFlag.KEY);

        nanos.addAndGet(1);
        assertThat(flag.isReadOnly()).as("refreshed").isTrue();
        verify(ops, times(2)).get(WriteModeFlag.KEY);
    }

    @Test
    void missingKeyUnknownValueAndRedisFailureAreNormal() {
        when(ops.get(anyString())).thenReturn(null);
        assertThat(flag.isReadOnly()).isFalse();

        when(ops.get(anyString())).thenReturn("MAINTENANCE");
        nanos.addAndGet(WriteModeFlag.CACHE_NANOS);
        assertThat(flag.isReadOnly()).isFalse();

        when(ops.get(anyString())).thenReturn("READ_ONLY_NON_CRITICAL");
        nanos.addAndGet(WriteModeFlag.CACHE_NANOS);
        assertThat(flag.isReadOnly()).isTrue();

        when(ops.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        nanos.addAndGet(WriteModeFlag.CACHE_NANOS);
        assertThat(flag.isReadOnly()).isFalse();
    }
}
