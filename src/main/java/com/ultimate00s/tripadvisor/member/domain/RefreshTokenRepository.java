package com.ultimate00s.tripadvisor.member.domain;

import java.time.OffsetDateTime;
import java.util.Optional;

public interface RefreshTokenRepository {

    void insert(Long memberId, String tokenHash, OffsetDateTime expiresAt);

    /** 행 잠금 (SELECT ... FOR UPDATE). 트랜잭션 안에서만 호출한다. */
    Optional<RefreshToken> findByHashForUpdate(String tokenHash);

    void revoke(Long refreshTokenId, OffsetDateTime revokedAt);

    void revokeAllByMemberId(Long memberId, OffsetDateTime revokedAt);

    void revokeByHashAndMemberId(String tokenHash, Long memberId, OffsetDateTime revokedAt);
}
