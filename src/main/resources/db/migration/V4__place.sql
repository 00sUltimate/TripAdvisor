CREATE TABLE place (
    place_id        BIGINT        PRIMARY KEY,       -- TourAPI contentid
    content_type_id INT           NOT NULL,          -- 12 관광지, 14 문화시설, 15 축제, 25 여행코스, 28 레포츠, 32 숙박, 38 쇼핑, 39 음식점
    title           VARCHAR(200)  NOT NULL,
    addr            VARCHAR(300),
    area_code       INT           NOT NULL,
    sigungu_code    INT,
    lat             NUMERIC(10,7),                   -- TourAPI mapy, 없으면 NULL (마커 없음)
    lng             NUMERIC(10,7),                   -- TourAPI mapx, 없으면 NULL
    thumbnail_url   VARCHAR(500),
    overview        TEXT,                            -- NULL 이면 overview step 이 채움
    is_visible      BOOLEAN       NOT NULL DEFAULT true,  -- TourAPI showflag 비공개 → false (삭제 안 함)
    review_count    INT           NOT NULL DEFAULT 0,
    rating_sum      INT           NOT NULL DEFAULT 0,
    source_modified_at TIMESTAMPTZ NOT NULL,         -- TourAPI modifiedtime
    synced_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_place_area_type ON place (area_code, content_type_id, review_count DESC) WHERE is_visible;
