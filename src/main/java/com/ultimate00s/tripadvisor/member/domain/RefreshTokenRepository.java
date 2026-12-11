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

    /** expires_at 이 now 보다 앞선 행을 최대 limit 건 지운다 (폐기 여부는 보지 않는다). 지운 건수를 돌려준다. */
    int deleteExpired(OffsetDateTime now, int limit);
}
