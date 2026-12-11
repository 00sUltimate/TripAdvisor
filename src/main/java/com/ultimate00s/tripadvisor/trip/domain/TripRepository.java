package com.ultimate00s.tripadvisor.trip.domain;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 일정 (trip_plan) 과 항목 (trip_item) 을 다룬다.
 * 쓰기는 모두 trip_plan 행을 먼저 잠그고 (또는 새로 넣고) trip_item 을 나중에 건드린다. place 행은 잠그지 않는다.
 */
public interface TripRepository {

    /** 트랜잭션의 첫 문장으로만 호출한다 (SET TRANSACTION). 이후 읽기가 한 스냅숏을 본다. */
    void useRepeatableRead();

    /** 없는 member 면 DataIntegrityViolationException. 생성된 planId 를 돌려준다. */
    Long insertPlan(Long memberId, String title, LocalDate startDate, LocalDate endDate);

    Optional<TripPlan> findPlanById(Long planId);

    /** trip_plan 행을 잠근다 (SELECT ... FOR UPDATE). 트랜잭션 안에서만 호출한다. */
    Optional<TripPlan> findPlanByIdForUpdate(Long planId);

    /** updated_at 은 now(). */
    void updatePlan(Long planId, String title, LocalDate startDate, LocalDate endDate);

    /** 항목은 FK CASCADE 로 함께 지워진다. */
    void deletePlan(Long planId);

    /** 본인 일정만, created_at DESC, plan_id DESC. */
    List<TripPlanSummary> findPlansByMemberId(Long memberId);

    /** day_no, seq 오름차순. */
    List<TripItem> findItemsByPlanId(Long planId);

    /**
     * placeIds 중 쓸 수 있는 관광지 (공개, 또는 planId 일정에 이미 들어 있는 것) 의 수.
     * planId 가 null 이면 공개 관광지만 센다. placeIds 는 비어 있지 않아야 하고 중복이 없어야 한다.
     */
    int countUsablePlaces(Long planId, Collection<Long> placeIds);

    /** items 는 비어 있지 않아야 한다. 없는 place 면 DataIntegrityViolationException. */
    void insertItems(Long planId, List<NewTripItem> items);

    void deleteItemsByPlanId(Long planId);

    int countItemsOfDay(Long planId, int dayNo);

    /** 그 일차의 COALESCE(max(seq), 0) + 1. */
    int nextSeq(Long planId, int dayNo);

    /** 없는 place 면 DataIntegrityViolationException. 생성된 itemId 를 돌려준다. */
    Long insertItem(Long planId, int dayNo, int seq, Long placeId, String memo);
}
