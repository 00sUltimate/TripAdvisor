package com.ultimate00s.tripadvisor.member.application;

import com.ultimate00s.tripadvisor.common.config.JwtProperties;
import com.ultimate00s.tripadvisor.common.error.BusinessException;
import com.ultimate00s.tripadvisor.common.error.ErrorCode;
import com.ultimate00s.tripadvisor.common.validation.InputText;
import com.ultimate00s.tripadvisor.member.domain.Member;
import com.ultimate00s.tripadvisor.member.domain.MemberRepository;
import com.ultimate00s.tripadvisor.member.domain.RefreshToken;
import com.ultimate00s.tripadvisor.member.domain.RefreshTokenRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final int REFRESH_TOKEN_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final MemberRepository members;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final JwtProperties jwtProperties;
    // 없는 이메일도 BCrypt 비교를 한 번 해서 응답 시간으로 가입 여부가 드러나지 않게 한다.
    private final String dummyHash;

    public AuthService(MemberRepository members, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
            JwtEncoder jwtEncoder, JwtProperties jwtProperties) {
        this.members = members;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.jwtProperties = jwtProperties;
        this.dummyHash = passwordEncoder.encode("timing-equalizer-password");
    }

    /** email 은 호출자가 정규화해 넘긴다. 이메일 없음과 비밀번호 불일치를 구분하지 않는다. */
    public TokenPair login(String email, String password) {
        // BCrypt 는 72바이트 너머를 잘라 비교하므로, 앞부분이 같은 긴 입력이 통과하지 않게 막는다.
        if (!InputText.fitsBcrypt(password)) {
            throw new BusinessException(ErrorCode.ERR_LOGIN_FAILED, ErrorCode.ERR_LOGIN_FAILED.message());
        }
        Optional<Member> member = members.findByEmail(email);
        boolean matches = passwordEncoder.matches(password, member.map(Member::passwordHash).orElse(dummyHash));
        if (member.isEmpty() || !matches) {
            throw new BusinessException(ErrorCode.ERR_LOGIN_FAILED, ErrorCode.ERR_LOGIN_FAILED.message());
        }
        return issue(member.get());
    }

    /**
     * Rotation. 행 잠금으로 같은 토큰의 동시 갱신을 직렬화한다.
     * 재사용 감지 시의 전체 폐기는 401 을 던진 뒤에도 남아야 하므로 BusinessException 으로는 롤백하지 않는다.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public TokenPair refresh(String refreshToken) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        RefreshToken stored = refreshTokens.findByHashForUpdate(sha256Hex(refreshToken))
                .orElseThrow(AuthService::invalidToken);
        if (stored.revokedAt() != null) {
            refreshTokens.revokeAllByMemberId(stored.memberId(), now);
            log.warn("Revoked refresh token reused; revoked all tokens of member {}", stored.memberId());
            throw invalidToken();
        }
        if (!stored.expiresAt().isAfter(now)) {
            throw invalidToken();
        }
        refreshTokens.revoke(stored.refreshTokenId(), now);
        Member member = members.findById(stored.memberId()).orElseThrow(AuthService::invalidToken);
        return issue(member);
    }

    /** 남의 토큰 · 없는 토큰이어도 조용히 끝낸다 (토큰 존재 여부를 드러내지 않는다). */
    public void logout(Long memberId, String refreshToken) {
        refreshTokens.revokeByHashAndMemberId(sha256Hex(refreshToken), memberId, OffsetDateTime.now(ZoneOffset.UTC));
    }

    private TokenPair issue(Member member) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(String.valueOf(member.memberId()))
                .claim("role", member.role().name())
                .issuedAt(now)
                .expiresAt(now.plus(jwtProperties.accessTokenTtl()))
                .build();
        String accessToken = jwtEncoder
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();

        byte[] raw = new byte[REFRESH_TOKEN_BYTES];
        RANDOM.nextBytes(raw);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        refreshTokens.insert(member.memberId(), sha256Hex(refreshToken),
                OffsetDateTime.ofInstant(now.plus(jwtProperties.refreshTokenTtl()), ZoneOffset.UTC));

        return new TokenPair(accessToken, jwtProperties.accessTokenTtl().toSeconds(),
                refreshToken, jwtProperties.refreshTokenTtl().toSeconds());
    }

    static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            // 모든 JDK 가 SHA-256 을 제공해야 하므로 여기 오면 런타임 자체가 잘못된 것이다.
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static BusinessException invalidToken() {
        return new BusinessException(ErrorCode.ERR_INVALID_TOKEN, ErrorCode.ERR_INVALID_TOKEN.message());
    }
}
