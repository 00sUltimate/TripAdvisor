package com.ultimate00s.tripadvisor.place.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 상세용 관광지. 평균 별점 계산은 {@link PlaceSummary#averageRating} 을 쓴다. */
public record Place(
        Long placeId, Integer contentTypeId, String title, String addr, Integer sigunguCode, BigDecimal lat,
        BigDecimal lng, String thumbnailUrl, String overview, Integer reviewCount, Integer ratingSum,
        OffsetDateTime syncedAt) {
}
