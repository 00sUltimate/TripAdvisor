package com.ultimate00s.tripadvisor.place.domain;

import java.util.List;
import java.util.Optional;

/** 관광지 · 지역 조회 전용 (쓰기는 {@link PlaceRepository}). 관광지는 모두 is_visible 만 본다. */
public interface PlaceQueryRepository {

    boolean existsArea(int areaCode, int sigunguCode);

    /** review_count DESC, place_id ASC. */
    List<PlaceSummary> search(PlaceFilter filter, int limit, long offset);

    long count(PlaceFilter filter);

    Optional<Place> findVisibleById(Long placeId);

    /** area_code, sigungu_code 오름차순. 시도는 sigunguCode 0. */
    List<AreaCode> findAllAreaCodes();
}
