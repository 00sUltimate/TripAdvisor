-- 여러 WAS 태스크 중 한 곳만 스케줄 작업을 돌리게 하는 잠금 (lease). PgBouncer transaction pooling 이라 세션 advisory lock 은 쓰지 않는다.
CREATE TABLE scheduler_lock (
    name         VARCHAR(100) PRIMARY KEY,
    owner        UUID         NOT NULL,  -- 실행마다 새로 만드는 소유자 ID
    locked_until TIMESTAMPTZ  NOT NULL   -- DB now() 기준 만료 시각. 지나면 다른 소유자가 가져간다
);
