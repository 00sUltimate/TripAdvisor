package com.ultimate00s.tripadvisor.place.domain;

/** keyword 는 LIKE 메타문자를 이스케이프한 부분 일치 값이고, 필터가 없는 항목은 null 이다. */
public record PlaceFilter(int areaCode, Integer sigunguCode, Integer contentTypeId, String keyword) {
}
