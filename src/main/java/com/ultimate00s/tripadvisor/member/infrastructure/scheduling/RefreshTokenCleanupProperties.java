package com.ultimate00s.tripadvisor.member.infrastructure.scheduling;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** cron 은 {@code @Scheduled} 가 직접 읽지만 모르는 키를 거부하므로 여기서도 받는다. */
@ConfigurationProperties(prefix = "app.refresh-token-cleanup", ignoreUnknownFields = false)
public record RefreshTokenCleanupProperties(String cron) {

    public RefreshTokenCleanupProperties {
        if (cron == null || cron.isBlank()) {
            throw new IllegalArgumentException("app.refresh-token-cleanup.cron must not be blank");
        }
    }
}
