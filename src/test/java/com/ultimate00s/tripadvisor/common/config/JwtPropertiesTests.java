package com.ultimate00s.tripadvisor.common.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class JwtPropertiesTests {

    private static final Duration ACCESS = Duration.ofMinutes(30);
    private static final Duration REFRESH = Duration.ofDays(14);

    @Test
    void rejectsMissingOrShortSecret() {
        assertThatThrownBy(() -> new JwtProperties(null, ACCESS, REFRESH)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JwtProperties("x".repeat(31), ACCESS, REFRESH))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void accepts32ByteSecret() {
        assertThatCode(() -> new JwtProperties("x".repeat(32), ACCESS, REFRESH)).doesNotThrowAnyException();
    }
}
