-- 지역 코드는 TourAPI 의 법정동 코드 (lDongRegnCd · lDongSignguCd) 다. TourAPI 의 areacode · sigungucode 는 빈 값으로 온다.
CREATE TABLE area_code (
    area_code    INT         NOT NULL,           -- 법정동 시도 코드 (lDongRegnCd)
    sigungu_code INT         NOT NULL DEFAULT 0, -- 법정동 시군구 코드 (lDongSignguCd). 0 은 시도 자체
    name         VARCHAR(50) NOT NULL,
    PRIMARY KEY (area_code, sigungu_code)
);
