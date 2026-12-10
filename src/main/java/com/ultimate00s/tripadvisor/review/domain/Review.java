package com.ultimate00s.tripadvisor.review.domain;

import java.time.OffsetDateTime;

/** nickname 은 member 에서 join 해 온 표시용 값이다. */
public record Review(
        Long reviewId, Long placeId, Long memberId, String nickname, Integer rating, String content,
        OffsetDateTime createdAt, OffsetDateTime updatedAt) {
}
