package com.ultimate00s.tripadvisor.review.presentation;

import com.ultimate00s.tripadvisor.common.error.BusinessException;
import com.ultimate00s.tripadvisor.common.error.ErrorCode;
import com.ultimate00s.tripadvisor.common.validation.InputText;
import com.ultimate00s.tripadvisor.common.writemode.NonCriticalWrite;
import com.ultimate00s.tripadvisor.review.application.ReviewPage;
import com.ultimate00s.tripadvisor.review.application.ReviewService;
import com.ultimate00s.tripadvisor.review.domain.Review;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ReviewController {

    private static final int CONTENT_MAX_LENGTH = 1000;

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping("/places/{placeId}/reviews")
    public ReviewPage list(
            @PathVariable Long placeId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return reviewService.list(placeId, page, size);
    }

    @NonCriticalWrite
    @PostMapping("/places/{placeId}/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    public Review create(
            @PathVariable Long placeId, @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateReviewRequest request) {
        return reviewService.create(placeId, Long.valueOf(jwt.getSubject()), request.rating(), request.content());
    }

    @NonCriticalWrite
    @PatchMapping("/reviews/{reviewId}")
    public Review update(
            @PathVariable Long reviewId, @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody UpdateReviewRequest request) {
        if (request.rating() == null && request.content() == null) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT, "At least one of rating or content is required");
        }
        return reviewService.update(reviewId, Long.valueOf(jwt.getSubject()), request.rating(), request.content());
    }

    @NonCriticalWrite
    @DeleteMapping("/reviews/{reviewId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long reviewId, @AuthenticationPrincipal Jwt jwt) {
        reviewService.delete(reviewId, Long.valueOf(jwt.getSubject()));
    }

    /** content 는 앞뒤 공백을 걷어낸 뒤 검증한다 (공백만인 내용은 빈 문자열이 되어 거부). */
    public record CreateReviewRequest(@NotNull @Min(1) @Max(5) Integer rating, @NotNull String content) {

        public CreateReviewRequest {
            content = content == null ? null : content.strip();
        }

        @AssertTrue(message = "content must be 1 to 1000 characters without NUL or unpaired surrogates")
        public boolean isContentValid() {
            return content == null || InputText.isValidText(content, CONTENT_MAX_LENGTH);
        }
    }

    /** 둘 다 선택이지만 하나는 있어야 한다. 있는 값은 작성과 같은 규칙으로 검증한다. */
    public record UpdateReviewRequest(@Min(1) @Max(5) Integer rating, String content) {

        public UpdateReviewRequest {
            content = content == null ? null : content.strip();
        }

        @AssertTrue(message = "content must be 1 to 1000 characters without NUL or unpaired surrogates")
        public boolean isContentValid() {
            return content == null || InputText.isValidText(content, CONTENT_MAX_LENGTH);
        }
    }
}
