package com.ultimate00s.tripadvisor.place.domain;

import java.util.List;
import java.util.Optional;

/** TourAPI 동기화용 쓰기. 목록은 비어 있지 않아야 하고 같은 키가 두 번 들어 있으면 안 된다. */
public interface PlaceRepository {

    /** (area_code, sigungu_code) 가 있으면 이름만 갱신한다. */
    void upsertAreaCodes(List<AreaCode> areaCodes);

    /**
     * 원본 필드 · is_visible · source_modified_at · synced_at 을 갱신한다. review_count · rating_sum 은 건드리지 않고,
     * source_modified_at 이 바뀐 행은 overview 를 NULL 로 되돌려 다시 받게 한다.
     */
    void upsertPlaces(List<SourcePlace> places);

    /** 원본에서 비공개로 바뀐 관광지를 숨긴다. 없는 place_id 는 무시된다. */
    void hidePlaces(List<Long> placeIds);

    /** overview 가 NULL 인 공개 관광지 중 afterId 보다 큰 가장 작은 place_id. */
    Optional<Long> findNextIdWithoutOverview(long afterId);

    void updateOverview(long placeId, String overview);
}
