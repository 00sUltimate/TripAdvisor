package com.ultimate00s.tripadvisor.place.infrastructure.batch;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;

/**
 * placeStep 의 동기화 범위. 완료된 placeStep 이 없으면 FULL (전체 목록), 있으면 INCREMENTAL:
 * 가장 최근 완료 placeStep 시작일 (KST) 부터 오늘 (KST) 까지 날짜마다 변경 목록을 받는다.
 * TourAPI 의 modifiedtime 필터는 "그 날 하루" 라 시작일 당일도 다시 받는다.
 */
record PlaceSyncPlan(Mode mode, LocalDate fromDate, LocalDate toDate) {

    enum Mode { FULL, INCREMENTAL }

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final String MODE = "mode";
    static final String FROM_DATE = "fromDate";
    static final String TO_DATE = "toDate";
    static final String REQUESTED_AT = "requestedAt";

    static PlaceSyncPlan of(Optional<Instant> lastCompletedPlaceStepStart, Clock clock) {
        if (lastCompletedPlaceStepStart.isEmpty()) {
            return new PlaceSyncPlan(Mode.FULL, null, null);
        }
        LocalDate today = LocalDate.now(clock.withZone(KST));
        LocalDate from = LocalDate.ofInstant(lastCompletedPlaceStepStart.get(), KST);
        // 시계가 뒤로 간 경우에도 오늘 하루는 받는다.
        return new PlaceSyncPlan(Mode.INCREMENTAL, from.isAfter(today) ? today : from, today);
    }

    static PlaceSyncPlan from(JobParameters parameters) {
        Mode mode = Mode.valueOf(parameters.getString(MODE));
        return new PlaceSyncPlan(mode, parameters.getLocalDate(FROM_DATE), parameters.getLocalDate(TO_DATE));
    }

    /** requestedAt 이 매번 달라 실행마다 새 JobInstance 가 된다. */
    JobParameters toJobParameters(Instant requestedAt) {
        JobParametersBuilder builder = new JobParametersBuilder()
                .addString(MODE, mode.name())
                .addString(REQUESTED_AT, requestedAt.toString());
        if (mode == Mode.INCREMENTAL) {
            builder.addLocalDate(FROM_DATE, fromDate).addLocalDate(TO_DATE, toDate);
        }
        return builder.toJobParameters();
    }

    List<LocalDate> days() {
        return fromDate.datesUntil(toDate.plusDays(1)).toList();
    }
}
