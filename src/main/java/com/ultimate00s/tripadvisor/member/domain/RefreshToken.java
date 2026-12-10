package com.ultimate00s.tripadvisor.member.domain;

import java.time.OffsetDateTime;

/** 토큰 원문은 저장하지 않는다. tokenHash 는 SHA-256 hex. */
public record RefreshToken(
        Long refreshTokenId, Long memberId, String tokenHash, OffsetDateTime expiresAt, OffsetDateTime revokedAt) {
}
