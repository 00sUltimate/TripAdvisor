package com.ultimate00s.tripadvisor.trip.application;

import java.time.LocalDate;
import java.util.List;

/** 생성 · 전체 수정 본문. 형식 (필수값 · 제목 · 메모) 은 호출자가 검증했고, 일정 규칙은 TripService 가 검증한다. */
public record PlanInput(String title, LocalDate startDate, LocalDate endDate, List<Day> days) {

    public record Day(int dayNo, List<Item> items) {
    }

    public record Item(Long placeId, String memo) {
    }
}
