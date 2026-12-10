package com.ultimate00s.tripadvisor.review.domain;

import java.util.List;
import java.util.Optional;

/**
 * 리뷰와 관광지 집계 (place.review_count · rating_sum) 를 다룬다.
 * 집계 갱신은 모두 원자적 증감이며 리뷰 쓰기와 같은 트랜잭션에서, 리뷰 행을 쓰거나 잠근 뒤에 호출한다.
 */
public interface ReviewRepository {

    boolean existsVisiblePlace(Long placeId);

    /** 공개 (is_visible) 관광지의 집계에 리뷰 1건을 더한다. 갱신된 행 수 (0 이면 공개 관광지 없음) 를 돌려준다. */
    int addReviewToVisiblePlace(Long placeId, int rating);

    /** 공개 여부와 무관하게 집계를 증감한다 (비공개 전환된 관광지의 리뷰 수정 · 삭제). */
    void adjustPlaceStats(Long placeId, int countDelta, int ratingDelta);

    /** (member_id, place_id) UNIQUE 위반이면 DuplicateKeyException, 없는 place · member 면 DataIntegrityViolationException. 생성된 reviewId 를 돌려준다. */
    Long insert(Long placeId, Long memberId, int rating, String content);

    Optional<Review> findById(Long reviewId);

    /** 리뷰 행만 잠근다 (SELECT ... FOR UPDATE OF review). 트랜잭션 안에서만 호출한다. */
    Optional<Review> findByIdForUpdate(Long reviewId);

    /** null 인 값은 바꾸지 않는다. updated_at 은 now(). */
    void update(Long reviewId, Integer rating, String content);

    void delete(Long reviewId);

    /** created_at DESC, review_id DESC. */
    List<Review> findByPlaceId(Long placeId, int limit, long offset);

    long countByPlaceId(Long placeId);
}
