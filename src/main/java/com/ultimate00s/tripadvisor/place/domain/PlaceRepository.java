package com.ultimate00s.tripadvisor.place.domain;

import java.util.List;

/** TourAPI 동기화용 쓰기. 목록은 비어 있지 않아야 하고 같은 키가 두 번 들어 있으면 안 된다. */
public interface PlaceRepository {

    /** (area_code, sigungu_code) 가 있으면 이름만 갱신한다. */
    void upsertAreaCodes(List<AreaCode> areaCodes);

    /**
     * 원본 필드 · is_visible · source_modified_at · synced_at 을 갱신한다. review_count · rating_sum 은 건드리지 않고,
     * source_modified_at 이 바뀐 행은 overview 를 NULL 로 되돌려 다시 받게 한다.
     */
    void upsertPlaces(List<SourcePlace> places);

    /** overview 가 NULL 인 공개 관광지의 place_id 를 오름차순으로. */
    List<Long> findIdsWithoutOverview(int limit);

    void updateOverview(long placeId, String overview);
}
