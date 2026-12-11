package com.ultimate00s.tripadvisor.place.application;

import com.ultimate00s.tripadvisor.place.domain.PlaceSummary;
import java.math.BigDecimal;

public record PlaceItem(
        Long placeId, Integer contentTypeId, String title, String addr, BigDecimal lat, BigDecimal lng,
        String thumbnailUrl, BigDecimal avgRating, Integer reviewCount) {

    static PlaceItem from(PlaceSummary p) {
        return new PlaceItem(p.placeId(), p.contentTypeId(), p.title(), p.addr(), p.lat(), p.lng(), p.thumbnailUrl(),
                PlaceSummary.averageRating(p.reviewCount(), p.ratingSum()), p.reviewCount());
    }
}
