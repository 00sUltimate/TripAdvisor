package com.ultimate00s.tripadvisor.place.infrastructure.external;

import java.util.List;

/**
 * TourAPI 목록 한 페이지. received 는 응답의 항목 수 (건너뛴 것 포함), skipped 는 변환하지 못해 뺀 수.
 * hiddenIds 는 변환은 못 했지만 비공개 (showflag != 1) 로 온 contentid — 기존 행을 숨겨야 한다.
 * 페이지 순회는 누적 received 가 totalCount 이상이거나 received 가 0 이면 끝낸다.
 */
public record TourPage<T>(List<T> items, int received, int skipped, int totalCount, List<Long> hiddenIds) {
}
