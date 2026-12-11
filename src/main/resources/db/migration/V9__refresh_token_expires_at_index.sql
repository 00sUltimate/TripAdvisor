-- 만료된 토큰 정리 (expires_at < now) 가 전체 스캔을 하지 않게 한다
CREATE INDEX idx_refresh_token_expires_at ON refresh_token (expires_at);
