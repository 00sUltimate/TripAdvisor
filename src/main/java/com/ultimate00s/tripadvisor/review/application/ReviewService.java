package com.ultimate00s.tripadvisor.review.application;

import com.ultimate00s.tripadvisor.common.error.BusinessException;
import com.ultimate00s.tripadvisor.common.error.ErrorCode;
import com.ultimate00s.tripadvisor.review.domain.Review;
import com.ultimate00s.tripadvisor.review.domain.ReviewRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 리뷰 쓰기와 관광지 집계 갱신을 한 트랜잭션으로 묶는다. 입력 형식은 호출자가 검증해 넘긴다.
 * 모든 쓰기는 review 행을 먼저, place 행 (집계) 을 나중에 잠근다.
 */
@Service
public class ReviewService {

    // V5 의 FK 에 PostgreSQL 이 붙인 기본 이름
    private static final String PLACE_FK = "review_place_id_fkey";
    private static final String MEMBER_FK = "review_member_id_fkey";

    private final ReviewRepository reviews;

    public ReviewService(ReviewRepository reviews) {
        this.reviews = reviews;
    }

    public ReviewPage list(Long placeId, int page, int size) {
        if (!reviews.existsVisiblePlace(placeId)) {
            throw placeNotFound();
        }
        return new ReviewPage(reviews.findByPlaceId(placeId, size, (long) page * size), page, size,
                reviews.countByPlaceId(placeId));
    }

    /**
     * 잠금 순서는 모든 쓰기에서 review 행 → place 행이다 (수정 · 삭제와 같은 순서라 교착이 없다).
     * 중복은 사전 조회가 아니라 UNIQUE 제약으로 판정해 동시 작성도 409 가 된다.
     * 사전 확인 뒤 비공개 전환 · 삭제된 관광지는 404 로 던져 insert 까지 롤백한다. 없는 회원은 401.
     */
    @Transactional
    public Review create(Long placeId, Long memberId, int rating, String content) {
        if (!reviews.existsVisiblePlace(placeId)) {
            throw placeNotFound();
        }
        Long reviewId;
        try {
            reviewId = reviews.insert(placeId, memberId, rating, content);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.ERR_REVIEW_DUPLICATED, ErrorCode.ERR_REVIEW_DUPLICATED.message());
        } catch (DataIntegrityViolationException e) {
            if (violates(e, PLACE_FK)) {
                throw placeNotFound();
            }
            // 토큰은 유효한데 회원이 없으면 MemberService.get 과 같이 인증 실패로 본다.
            if (violates(e, MEMBER_FK)) {
                throw new BusinessException(ErrorCode.ERR_UNAUTHORIZED);
            }
            throw e;
        }
        if (reviews.addReviewToVisiblePlace(placeId, rating) == 0) {
            throw placeNotFound();
        }
        return reviews.findById(reviewId).orElseThrow();
    }

    /** rating · content 중 null 인 값은 바꾸지 않는다. 비공개 전환된 관광지의 리뷰도 수정할 수 있다. */
    @Transactional
    public Review update(Long reviewId, Long memberId, Integer rating, String content) {
        Review review = lockOwned(reviewId, memberId);
        if (rating != null && !rating.equals(review.rating())) {
            reviews.adjustPlaceStats(review.placeId(), 0, rating - review.rating());
        }
        reviews.update(reviewId, rating, content);
        return reviews.findById(reviewId).orElseThrow();
    }

    @Transactional
    public void delete(Long reviewId, Long memberId) {
        Review review = lockOwned(reviewId, memberId);
        reviews.delete(reviewId);
        reviews.adjustPlaceStats(review.placeId(), -1, -review.rating());
    }

    // 행 잠금 뒤에 판정해야 동시 수정 · 삭제가 같은 rating 을 두 번 반영하지 않는다.
    private Review lockOwned(Long reviewId, Long memberId) {
        Review review = reviews.findByIdForUpdate(reviewId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.ERR_REVIEW_NOT_FOUND, ErrorCode.ERR_REVIEW_NOT_FOUND.message()));
        if (!review.memberId().equals(memberId)) {
            throw new BusinessException(ErrorCode.ERR_REVIEW_FORBIDDEN, ErrorCode.ERR_REVIEW_FORBIDDEN.message());
        }
        return review;
    }

    // 드라이버가 runtime 의존성이라 제약 이름을 메시지에서 찾는다. 감싸는 따옴표는 로케일마다 달라 이름만 본다.
    private static boolean violates(DataIntegrityViolationException e, String constraint) {
        String message = e.getMostSpecificCause().getMessage();
        return message != null && message.contains(constraint);
    }

    private static BusinessException placeNotFound() {
        return new BusinessException(ErrorCode.ERR_PLACE_NOT_FOUND, ErrorCode.ERR_PLACE_NOT_FOUND.message());
    }
}
