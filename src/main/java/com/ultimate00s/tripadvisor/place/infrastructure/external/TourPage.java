package com.ultimate00s.tripadvisor.place.infrastructure.external;

import java.util.List;

/**
 * TourAPI 목록 한 페이지. received 는 응답의 항목 수 (건너뛴 것 포함), skipped 는 변환하지 못해 뺀 수.
 * 페이지 순회는 누적 received 가 totalCount 이상이거나 received 가 0 이면 끝낸다.
 */
public record TourPage<T>(List<T> items, int received, int skipped, int totalCount) {
}
