package com.ultimate00s.tripadvisor.trip.domain;

import java.time.LocalDate;
import java.time.OffsetDateTime;

public record TripPlan(
        Long planId, Long memberId, String title, LocalDate startDate, LocalDate endDate, OffsetDateTime createdAt) {
}
