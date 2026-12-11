package com.ultimate00s.tripadvisor.place.infrastructure.batch;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 관광지 동기화 설정. cron 은 {@code @Scheduled} 가 직접 읽고, 여기서는 모르는 키 거부를 위해서만 받는다.
 * lockTtl 이 없거나 1초 미만이면 바인딩 단계에서 기동을 멈춘다.
 */
@ConfigurationProperties(prefix = "app.place-sync", ignoreUnknownFields = false)
public record PlaceSyncProperties(String cron, Duration lockTtl) {

    public PlaceSyncProperties {
        // 연장 주기가 ttl/3 (밀리초) 이라 너무 짧으면 0 이 되고, DB 왕복보다 짧은 잠금은 의미가 없다.
        if (lockTtl == null || lockTtl.compareTo(Duration.ofSeconds(1)) < 0) {
            throw new IllegalArgumentException("app.place-sync.lock-ttl must be at least 1s");
        }
    }
}
