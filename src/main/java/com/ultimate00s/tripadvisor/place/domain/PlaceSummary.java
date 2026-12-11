package com.ultimate00s.tripadvisor.place.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 목록용 관광지. 평균 별점은 {@link #averageRating} 한 곳에서만 계산한다. */
public record PlaceSummary(
        Long placeId, Integer contentTypeId, String title, String addr, BigDecimal lat, BigDecimal lng,
        String thumbnailUrl, Integer reviewCount, Integer ratingSum) {

    /** 리뷰가 없으면 null, 있으면 소수 첫째 자리 HALF_UP. */
    public static BigDecimal averageRating(int reviewCount, int ratingSum) {
        if (reviewCount == 0) {
            return null;
        }
        return BigDecimal.valueOf(ratingSum).divide(BigDecimal.valueOf(reviewCount), 1, RoundingMode.HALF_UP);
    }
}
