package com.ultimate00s.tripadvisor.place.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** TourAPI 에서 받아 place 에 적재할 원본 필드. 리뷰 집계 · overview 는 담지 않는다. */
public record SourcePlace(
        long placeId, int contentTypeId, String title, String addr, int areaCode, Integer sigunguCode,
        BigDecimal lat, BigDecimal lng, String thumbnailUrl, boolean visible, OffsetDateTime sourceModifiedAt) {
}
