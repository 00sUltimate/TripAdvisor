CREATE TABLE member (
    member_id     BIGSERIAL    PRIMARY KEY,
    email         VARCHAR(255) NOT NULL UNIQUE,      -- 소문자 정규화
    password_hash VARCHAR(100) NOT NULL,             -- BCrypt
    nickname      VARCHAR(30)  NOT NULL,
    role          VARCHAR(20)  NOT NULL DEFAULT 'USER',  -- USER | ADMIN (ADMIN 은 환경변수 부트스트랩)
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE refresh_token (
    refresh_token_id BIGSERIAL   PRIMARY KEY,
    member_id        BIGINT      NOT NULL REFERENCES member(member_id) ON DELETE CASCADE,
    token_hash       CHAR(64)    NOT NULL UNIQUE,    -- SHA-256 hex
    expires_at       TIMESTAMPTZ NOT NULL,
    revoked_at       TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 재사용 감지 시 회원의 토큰 전부 폐기 (revokeAllByMemberId) 를 위한 인덱스
CREATE INDEX idx_refresh_token_member_id ON refresh_token (member_id);
