package com.ultimate00s.tripadvisor.common.config;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * HS256 서명키와 토큰 유효기간. 잘못된 값이면 바인딩 단계에서 기동을 멈춘다.
 * 서명키는 secret 문자열의 UTF-8 바이트를 그대로 쓴다 (base64 디코딩 안 함).
 */
@ConfigurationProperties(prefix = "app.jwt", ignoreUnknownFields = false)
public record JwtProperties(String secret, Duration accessTokenTtl, Duration refreshTokenTtl) {

    // HS256 은 256비트 이상의 키가 필요하다 (RFC 7518 3.2).
    static final int MIN_SECRET_BYTES = 32;

    public JwtProperties {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException("app.jwt.secret (JWT_SECRET) must be at least 32 bytes");
        }
        Objects.requireNonNull(accessTokenTtl, "app.jwt.access-token-ttl is required");
        Objects.requireNonNull(refreshTokenTtl, "app.jwt.refresh-token-ttl is required");
    }
}
