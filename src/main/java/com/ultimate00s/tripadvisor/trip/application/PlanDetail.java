package com.ultimate00s.tripadvisor.trip.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** 명세 4-6 의 생성 · 상세 · 수정 응답. days 는 항목이 있는 일차만 dayNo 오름차순이다. */
public record PlanDetail(
        Long planId, String title, LocalDate startDate, LocalDate endDate, List<Day> days, OffsetDateTime createdAt) {

    public record Day(int dayNo, List<Item> items) {
    }

    public record Item(Long itemId, Integer seq, Long placeId, String title, BigDecimal lat, BigDecimal lng, String memo) {
    }
}
