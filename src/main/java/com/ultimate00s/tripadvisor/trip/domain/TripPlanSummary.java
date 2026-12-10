package com.ultimate00s.tripadvisor.trip.domain;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** placeCount 는 일정에 담긴 항목 수다 (같은 관광지가 두 번 들어 있으면 2). */
public record TripPlanSummary(
        Long planId, String title, LocalDate startDate, LocalDate endDate, Integer placeCount, OffsetDateTime createdAt) {
}
