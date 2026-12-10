CREATE TABLE trip_plan (
    plan_id    BIGSERIAL    PRIMARY KEY,
    member_id  BIGINT       NOT NULL REFERENCES member(member_id) ON DELETE CASCADE,
    title      VARCHAR(100) NOT NULL,
    start_date DATE         NOT NULL,
    end_date   DATE         NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (end_date >= start_date AND end_date - start_date < 30)
);

CREATE TABLE trip_item (
    item_id    BIGSERIAL   PRIMARY KEY,
    plan_id    BIGINT      NOT NULL REFERENCES trip_plan(plan_id) ON DELETE CASCADE,
    day_no     INT         NOT NULL CHECK (day_no >= 1),
    seq        INT         NOT NULL CHECK (seq >= 1),
    place_id   BIGINT      NOT NULL REFERENCES place(place_id),
    memo       VARCHAR(200),
    UNIQUE (plan_id, day_no, seq)
);

-- 회원별 일정 목록 (최신순) 조회용. trip_item 은 UNIQUE (plan_id, day_no, seq) 가 조회 인덱스를 겸한다.
CREATE INDEX idx_trip_plan_member_created ON trip_plan (member_id, created_at DESC, plan_id DESC);
