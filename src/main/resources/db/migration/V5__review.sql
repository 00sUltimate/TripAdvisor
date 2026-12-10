CREATE TABLE review (
    review_id  BIGSERIAL   PRIMARY KEY,
    place_id   BIGINT      NOT NULL REFERENCES place(place_id),
    member_id  BIGINT      NOT NULL REFERENCES member(member_id) ON DELETE CASCADE,
    rating     SMALLINT    NOT NULL CHECK (rating BETWEEN 1 AND 5),
    content    VARCHAR(1000) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (member_id, place_id)
);

-- 관광지별 리뷰 목록 (최신순 페이지) 조회용
CREATE INDEX idx_review_place_created ON review (place_id, created_at DESC, review_id DESC);
