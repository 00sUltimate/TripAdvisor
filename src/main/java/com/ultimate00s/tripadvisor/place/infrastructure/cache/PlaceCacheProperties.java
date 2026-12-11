package com.ultimate00s.tripadvisor.place.infrastructure.cache;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 관광지 목록 캐시 설정. TTL 이 없거나 0 이하이면 바인딩 단계에서 기동을 멈춘다. */
@ConfigurationProperties(prefix = "app.place-cache", ignoreUnknownFields = false)
public record PlaceCacheProperties(Duration ttl) {

    public PlaceCacheProperties {
        // RedisCacheConfiguration 은 0 을 "만료 없음" 으로 해석해 무효화 없는 캐시가 영구히 남는다.
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("app.place-cache.ttl must be positive");
        }
    }
}
