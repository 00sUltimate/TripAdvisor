package com.ultimate00s.tripadvisor.place.application;

import com.ultimate00s.tripadvisor.place.domain.Place;
import com.ultimate00s.tripadvisor.place.domain.PlaceSummary;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record PlaceDetail(
        Long placeId, Integer contentTypeId, String title, String addr, BigDecimal lat, BigDecimal lng,
        String thumbnailUrl, BigDecimal avgRating, Integer reviewCount, String overview, Integer sigunguCode,
        OffsetDateTime syncedAt) {

    static PlaceDetail from(Place p) {
        return new PlaceDetail(p.placeId(), p.contentTypeId(), p.title(), p.addr(), p.lat(), p.lng(),
                p.thumbnailUrl(), PlaceSummary.averageRating(p.reviewCount(), p.ratingSum()), p.reviewCount(),
                p.overview(), p.sigunguCode(), p.syncedAt());
    }
}
