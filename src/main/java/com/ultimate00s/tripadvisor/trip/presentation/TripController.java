package com.ultimate00s.tripadvisor.trip.presentation;

import com.ultimate00s.tripadvisor.common.validation.InputText;
import com.ultimate00s.tripadvisor.common.writemode.NonCriticalWrite;
import com.ultimate00s.tripadvisor.trip.application.AddedItem;
import com.ultimate00s.tripadvisor.trip.application.PlanDetail;
import com.ultimate00s.tripadvisor.trip.application.PlanInput;
import com.ultimate00s.tripadvisor.trip.application.TripService;
import com.ultimate00s.tripadvisor.trip.domain.TripPlanSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/plans")
public class TripController {

    private static final int TITLE_MAX_LENGTH = 100;
    private static final int MEMO_MAX_LENGTH = 200;
    private static final int MIN_YEAR = 1;
    private static final int MAX_YEAR = 9999;

    private final TripService tripService;

    public TripController(TripService tripService) {
        this.tripService = tripService;
    }

    @GetMapping
    public PlanList list(@AuthenticationPrincipal Jwt jwt) {
        return new PlanList(tripService.list(memberId(jwt)));
    }

    @NonCriticalWrite
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PlanDetail create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PlanRequest request) {
        return tripService.create(memberId(jwt), request.toInput());
    }

    @GetMapping("/{planId}")
    public PlanDetail get(@PathVariable Long planId, @AuthenticationPrincipal Jwt jwt) {
        return tripService.get(planId, memberId(jwt));
    }

    @NonCriticalWrite
    @PutMapping("/{planId}")
    public PlanDetail update(
            @PathVariable Long planId, @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PlanRequest request) {
        return tripService.update(planId, memberId(jwt), request.toInput());
    }

    @NonCriticalWrite
    @DeleteMapping("/{planId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long planId, @AuthenticationPrincipal Jwt jwt) {
        tripService.delete(planId, memberId(jwt));
    }

    @NonCriticalWrite
    @PostMapping("/{planId}/items")
    @ResponseStatus(HttpStatus.CREATED)
    public AddedItem addItem(
            @PathVariable Long planId, @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AddItemRequest request) {
        return tripService.addItem(planId, memberId(jwt), request.dayNo(), request.placeId(), request.memo());
    }

    private static Long memberId(Jwt jwt) {
        return Long.valueOf(jwt.getSubject());
    }

    static boolean isSupportedDate(LocalDate date) {
        return date == null || (date.getYear() >= MIN_YEAR && date.getYear() <= MAX_YEAR);
    }

    // 메모는 선택이라 앞뒤 공백을 걷어내고 비면 없는 것으로 본다.
    static String normalizeMemo(String memo) {
        String stripped = memo == null ? null : memo.strip();
        return stripped == null || stripped.isEmpty() ? null : stripped;
    }

    public record PlanList(List<TripPlanSummary> items) {
    }

    /** title 은 앞뒤 공백을 걷어낸 뒤 검증한다. 일정 규칙 (기간 · 일차 · 항목 수) 은 서비스가 ERR_INVALID_PLAN 으로 본다. */
    public record PlanRequest(
            @NotNull String title, @NotNull LocalDate startDate, @NotNull LocalDate endDate,
            @NotNull List<@NotNull @Valid DayRequest> days) {

        public PlanRequest {
            title = title == null ? null : title.strip();
        }

        @AssertTrue(message = "title must be 1 to 100 characters without NUL or unpaired surrogates")
        public boolean isTitleValid() {
            return title == null || InputText.isValidText(title, TITLE_MAX_LENGTH);
        }

        // ISO 형식은 ±연도를 9자리까지 받지만 PostgreSQL date 범위 밖이거나 infinity 로 바뀌어 500 이 된다.
        @AssertTrue(message = "startDate and endDate must be within years 1 to 9999")
        public boolean isDateRangeValid() {
            return isSupportedDate(startDate) && isSupportedDate(endDate);
        }

        PlanInput toInput() {
            return new PlanInput(title, startDate, endDate, days.stream()
                    .map(day -> new PlanInput.Day(day.dayNo(), day.items().stream()
                            .map(item -> new PlanInput.Item(item.placeId(), item.memo()))
                            .toList()))
                    .toList());
        }
    }

    public record DayRequest(@NotNull Integer dayNo, @NotNull List<@NotNull @Valid ItemRequest> items) {
    }

    public record ItemRequest(@NotNull Long placeId, String memo) {

        public ItemRequest {
            memo = normalizeMemo(memo);
        }

        @AssertTrue(message = "memo must be at most 200 characters without NUL or unpaired surrogates")
        public boolean isMemoValid() {
            return memo == null || InputText.isValidText(memo, MEMO_MAX_LENGTH);
        }
    }

    public record AddItemRequest(@NotNull Integer dayNo, @NotNull Long placeId, String memo) {

        public AddItemRequest {
            memo = normalizeMemo(memo);
        }

        @AssertTrue(message = "memo must be at most 200 characters without NUL or unpaired surrogates")
        public boolean isMemoValid() {
            return memo == null || InputText.isValidText(memo, MEMO_MAX_LENGTH);
        }
    }
}
