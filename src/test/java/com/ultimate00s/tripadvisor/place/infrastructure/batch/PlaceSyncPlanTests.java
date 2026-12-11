package com.ultimate00s.tripadvisor.place.infrastructure.batch;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PlaceSyncPlanTests {

    private static Clock at(String instant) {
        return Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
    }

    @Test
    void fullWhenNoCompletedPlaceStep() {
        PlaceSyncPlan plan = PlaceSyncPlan.of(Optional.empty(), at("2026-12-11T00:00:00Z"));
        assertThat(plan.mode()).isEqualTo(PlaceSyncPlan.Mode.FULL);
        assertThat(PlaceSyncPlan.from(plan.toJobParameters(Instant.EPOCH))).isEqualTo(plan);
    }

    @Test
    void incrementalUsesKstDatesOfLastStartAndToday() {
        // 2026-12-09T15:30Z = KST 12-10 00:30, 2026-12-11T14:59Z = KST 12-11 23:59
        PlaceSyncPlan plan = PlaceSyncPlan.of(Optional.of(Instant.parse("2026-12-09T15:30:00Z")),
                at("2026-12-11T14:59:59Z"));
        assertThat(plan.mode()).isEqualTo(PlaceSyncPlan.Mode.INCREMENTAL);
        assertThat(plan.days()).containsExactly(LocalDate.parse("2026-12-10"), LocalDate.parse("2026-12-11"));

        // KST 자정을 넘기면 오늘이 하루 늘어난다. 직전 시작 시각이 KST 전날 23:59 면 그 날부터.
        PlaceSyncPlan afterMidnight = PlaceSyncPlan.of(Optional.of(Instant.parse("2026-12-09T14:59:00Z")),
                at("2026-12-11T15:00:00Z"));
        assertThat(afterMidnight.days()).containsExactly(LocalDate.parse("2026-12-09"),
                LocalDate.parse("2026-12-10"), LocalDate.parse("2026-12-11"), LocalDate.parse("2026-12-12"));
        assertThat(PlaceSyncPlan.from(afterMidnight.toJobParameters(Instant.EPOCH))).isEqualTo(afterMidnight);
    }

    @Test
    void lastStartInTheFutureStillSyncsToday() {
        PlaceSyncPlan plan = PlaceSyncPlan.of(Optional.of(Instant.parse("2026-12-20T00:00:00Z")),
                at("2026-12-11T00:00:00Z"));
        assertThat(plan.days()).isEqualTo(List.of(LocalDate.parse("2026-12-11")));
    }
}
