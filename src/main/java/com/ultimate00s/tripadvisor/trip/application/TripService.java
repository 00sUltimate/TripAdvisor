package com.ultimate00s.tripadvisor.trip.application;

import com.ultimate00s.tripadvisor.common.error.BusinessException;
import com.ultimate00s.tripadvisor.common.error.ErrorCode;
import com.ultimate00s.tripadvisor.trip.domain.NewTripItem;
import com.ultimate00s.tripadvisor.trip.domain.TripItem;
import com.ultimate00s.tripadvisor.trip.domain.TripPlan;
import com.ultimate00s.tripadvisor.trip.domain.TripPlanSummary;
import com.ultimate00s.tripadvisor.trip.domain.TripRepository;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.Assert;

/**
 * 일정과 항목 쓰기를 한 트랜잭션으로 묶는다. 입력 형식은 호출자가 검증해 넘기고, 일정 규칙 (기간 · 일차 · 항목 수 · 관광지) 은 여기서 본다.
 * 잠금 순서는 모든 쓰기에서 trip_plan 행 → trip_item 이다. place 행은 잠그지 않는다 (FK 확인만).
 */
@Service
public class TripService {

    static final int MAX_DAYS = 30;
    static final int MAX_ITEMS_PER_DAY = 20;

    // V6 의 FK 에 PostgreSQL 이 붙인 기본 이름
    private static final String MEMBER_FK = "trip_plan_member_id_fkey";
    private static final String PLACE_FK = "trip_item_place_id_fkey";

    private final TripRepository trips;

    public TripService(TripRepository trips) {
        this.trips = trips;
    }

    public List<TripPlanSummary> list(Long memberId) {
        return trips.findPlansByMemberId(memberId);
    }

    // 일정과 항목을 두 번에 읽으므로 같은 스냅숏을 보도록 REPEATABLE READ 로 읽는다.
    // readOnly 로 두면 복제본의 옛 내용을 읽고, 그것을 편집해 PUT 하면 방금 추가한 항목이 지워진다. 그래서 주 DB 에서 읽는다.
    @Transactional
    public PlanDetail get(Long planId, Long memberId) {
        // isolation 속성은 PgBouncer 에서 세션 설정이 새므로 쓰지 않는다 (D-015).
        // 트랜잭션 밖에서는 PostgreSQL 이 WARNING 만 남기고 효과가 없으므로 조용히 넘어가지 않게 한다.
        Assert.state(TransactionSynchronizationManager.isActualTransactionActive(), "get must run in a transaction");
        trips.useRepeatableRead();
        return detail(owned(trips.findPlanById(planId).orElse(null), memberId));
    }

    /** 없는 회원 (토큰은 유효) 은 401. 사전 확인 뒤 사라진 관광지는 ERR_INVALID_PLAN 으로 던져 전체를 롤백한다. */
    @Transactional
    public PlanDetail create(Long memberId, PlanInput input) {
        validate(null, input);
        Long planId;
        try {
            planId = trips.insertPlan(memberId, input.title(), input.startDate(), input.endDate());
        } catch (DataIntegrityViolationException e) {
            // 토큰은 유효한데 회원이 없으면 MemberService.get 과 같이 인증 실패로 본다.
            if (violates(e, MEMBER_FK)) {
                throw new BusinessException(ErrorCode.ERR_UNAUTHORIZED);
            }
            throw e;
        }
        insertItems(planId, input);
        return detail(trips.findPlanById(planId).orElseThrow());
    }

    /** 항목은 전부 지우고 요청대로 다시 넣는다. 이미 들어 있던 관광지는 비공개가 됐어도 다시 넣을 수 있다. */
    @Transactional
    public PlanDetail update(Long planId, Long memberId, PlanInput input) {
        lockOwned(planId, memberId);
        validate(planId, input);
        trips.updatePlan(planId, input.title(), input.startDate(), input.endDate());
        trips.deleteItemsByPlanId(planId);
        insertItems(planId, input);
        return detail(trips.findPlanById(planId).orElseThrow());
    }

    @Transactional
    public void delete(Long planId, Long memberId) {
        lockOwned(planId, memberId);
        trips.deletePlan(planId);
    }

    /** 일정 행 잠금으로 같은 일정의 동시 추가 · 수정을 직렬화해 seq 가 겹치지 않는다. 새로 넣는 관광지는 공개여야 한다. */
    @Transactional
    public AddedItem addItem(Long planId, Long memberId, int dayNo, Long placeId, String memo) {
        TripPlan plan = lockOwned(planId, memberId);
        if (dayNo < 1 || dayNo > days(plan.startDate(), plan.endDate())) {
            throw invalidPlan("dayNo must be within the plan period");
        }
        if (trips.countItemsOfDay(planId, dayNo) >= MAX_ITEMS_PER_DAY) {
            throw invalidPlan("A day can hold at most " + MAX_ITEMS_PER_DAY + " items");
        }
        if (trips.countUsablePlaces(null, Set.of(placeId)) == 0) {
            throw invalidPlan("Place does not exist");
        }
        int seq = trips.nextSeq(planId, dayNo);
        try {
            return new AddedItem(trips.insertItem(planId, dayNo, seq, placeId, memo), dayNo, seq, placeId);
        } catch (DataIntegrityViolationException e) {
            throw placeGone(e);
        }
    }

    private void validate(Long planId, PlanInput input) {
        if (input.endDate().isBefore(input.startDate())) {
            throw invalidPlan("endDate must not be before startDate");
        }
        long days = days(input.startDate(), input.endDate());
        if (days > MAX_DAYS) {
            throw invalidPlan("A plan can span at most " + MAX_DAYS + " days");
        }
        Set<Integer> dayNos = new HashSet<>();
        Set<Long> placeIds = new HashSet<>();
        for (PlanInput.Day day : input.days()) {
            if (day.dayNo() < 1 || day.dayNo() > days) {
                throw invalidPlan("dayNo must be within the plan period");
            }
            if (!dayNos.add(day.dayNo())) {
                throw invalidPlan("dayNo must not repeat");
            }
            if (day.items().size() > MAX_ITEMS_PER_DAY) {
                throw invalidPlan("A day can hold at most " + MAX_ITEMS_PER_DAY + " items");
            }
            day.items().forEach(item -> placeIds.add(item.placeId()));
        }
        if (!placeIds.isEmpty() && trips.countUsablePlaces(planId, placeIds) != placeIds.size()) {
            throw invalidPlan("Plan contains a place that does not exist");
        }
    }

    private void insertItems(Long planId, PlanInput input) {
        List<NewTripItem> items = new ArrayList<>();
        for (PlanInput.Day day : input.days()) {
            int seq = 0;
            for (PlanInput.Item item : day.items()) {
                items.add(new NewTripItem(day.dayNo(), ++seq, item.placeId(), item.memo()));
            }
        }
        if (items.isEmpty()) {
            return;
        }
        try {
            trips.insertItems(planId, items);
        } catch (DataIntegrityViolationException e) {
            throw placeGone(e);
        }
    }

    private PlanDetail detail(TripPlan plan) {
        Map<Integer, List<PlanDetail.Item>> byDay = new LinkedHashMap<>();
        for (TripItem item : trips.findItemsByPlanId(plan.planId())) {
            byDay.computeIfAbsent(item.dayNo(), d -> new ArrayList<>()).add(new PlanDetail.Item(
                    item.itemId(), item.seq(), item.placeId(), item.title(), item.lat(), item.lng(), item.memo()));
        }
        List<PlanDetail.Day> days = byDay.entrySet().stream()
                .map(e -> new PlanDetail.Day(e.getKey(), e.getValue()))
                .toList();
        return new PlanDetail(plan.planId(), plan.title(), plan.startDate(), plan.endDate(), days, plan.createdAt());
    }

    // 행 잠금 뒤에 판정해야 동시 삭제 · 수정과 엇갈리지 않는다.
    private TripPlan lockOwned(Long planId, Long memberId) {
        return owned(trips.findPlanByIdForUpdate(planId).orElse(null), memberId);
    }

    private static TripPlan owned(TripPlan plan, Long memberId) {
        if (plan == null) {
            throw new BusinessException(ErrorCode.ERR_PLAN_NOT_FOUND, ErrorCode.ERR_PLAN_NOT_FOUND.message());
        }
        if (!plan.memberId().equals(memberId)) {
            throw new BusinessException(ErrorCode.ERR_PLAN_FORBIDDEN, ErrorCode.ERR_PLAN_FORBIDDEN.message());
        }
        return plan;
    }

    private static long days(LocalDate start, LocalDate end) {
        return ChronoUnit.DAYS.between(start, end) + 1;
    }

    // 사전 확인 뒤 관광지가 삭제되면 place FK 위반이다. 그 밖의 무결성 위반은 그대로 올린다.
    private static RuntimeException placeGone(DataIntegrityViolationException e) {
        return violates(e, PLACE_FK) ? invalidPlan("Plan contains a place that does not exist") : e;
    }

    // 드라이버가 runtime 의존성이라 제약 이름을 메시지에서 찾는다. 감싸는 따옴표는 로케일마다 달라 이름만 본다.
    private static boolean violates(DataIntegrityViolationException e, String constraint) {
        String message = e.getMostSpecificCause().getMessage();
        return message != null && message.contains(constraint);
    }

    private static BusinessException invalidPlan(String detail) {
        return new BusinessException(ErrorCode.ERR_INVALID_PLAN, detail);
    }
}
