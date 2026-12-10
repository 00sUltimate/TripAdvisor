package com.ultimate00s.tripadvisor.trip.domain;

import java.math.BigDecimal;

/** title · lat · lng 는 place 에서 join 해 온 표시용 값이다 (lat · lng 는 NULL 일 수 있다). */
public record TripItem(
        Long itemId, Integer dayNo, Integer seq, Long placeId, String title, BigDecimal lat, BigDecimal lng, String memo) {
}
