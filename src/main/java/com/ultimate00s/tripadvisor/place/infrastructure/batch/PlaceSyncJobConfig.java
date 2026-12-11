package com.ultimate00s.tripadvisor.place.infrastructure.batch;

import com.ultimate00s.tripadvisor.place.domain.AreaCode;
import com.ultimate00s.tripadvisor.place.domain.PlaceRepository;
import com.ultimate00s.tripadvisor.place.domain.SourcePlace;
import com.ultimate00s.tripadvisor.place.infrastructure.external.TourApiClient;
import com.ultimate00s.tripadvisor.place.infrastructure.external.TourPage;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * placeSyncJob = areaCodeStep → placeStep → overviewStep. TourAPI 오류는 step 실패로 job 을 FAILED 로 끝낸다.
 * 각 step 은 페이지 · 묶음마다 커밋해, 중간에 실패해도 앞서 받은 것은 남는다.
 */
@Configuration
public class PlaceSyncJobConfig {

    static final String JOB_NAME = "placeSyncJob";
    static final String PLACE_STEP = "placeStep";
    static final int OVERVIEW_BATCH = 100;

    @Bean
    Clock placeSyncClock() {
        return Clock.system(PlaceSyncPlan.KST);
    }

    @Bean
    Job placeSyncJob(JobRepository jobRepository, PlatformTransactionManager tx, TourApiClient client,
                     PlaceRepository places) {
        Step areaCodeStep = new StepBuilder("areaCodeStep", jobRepository)
                .tasklet(new PagedTasklet(parameters -> List.of(
                        page -> saveAreaCodes(places, client.sidoCodes(page)),
                        page -> saveAreaCodes(places, client.sigunguCodes(page)))), tx)
                .build();
        Step placeStep = new StepBuilder(PLACE_STEP, jobRepository)
                .tasklet(new PagedTasklet(parameters -> {
                    PlaceSyncPlan plan = PlaceSyncPlan.from(parameters);
                    if (plan.mode() == PlaceSyncPlan.Mode.FULL) {
                        return List.of(page -> savePlaces(places, client.areaBasedList(page)));
                    }
                    return plan.days().stream()
                            .<PagedTasklet.PageLoader>map(day -> page -> savePlaces(places, client.areaBasedSyncList(day, page)))
                            .toList();
                }), tx)
                .build();
        Step overviewStep = new StepBuilder("overviewStep", jobRepository)
                .tasklet((contribution, chunkContext) -> {
                    List<Long> ids = places.findIdsWithoutOverview(OVERVIEW_BATCH);
                    if (ids.isEmpty()) {
                        return RepeatStatus.FINISHED;
                    }
                    for (long id : ids) {
                        places.updateOverview(id, client.overview(id));
                    }
                    contribution.incrementWriteCount(ids.size());
                    return RepeatStatus.CONTINUABLE;
                }, tx)
                .build();
        return new JobBuilder(JOB_NAME, jobRepository).start(areaCodeStep).next(placeStep).next(overviewStep).build();
    }

    private static TourPage<AreaCode> saveAreaCodes(PlaceRepository places, TourPage<AreaCode> page) {
        // 한 INSERT ... ON CONFLICT 가 같은 키를 두 번 갱신하면 PostgreSQL 이 거부하므로 마지막 값만 남긴다.
        Map<List<Integer>, AreaCode> unique = new LinkedHashMap<>();
        page.items().forEach(a -> unique.put(List.of(a.areaCode(), a.sigunguCode()), a));
        if (!unique.isEmpty()) {
            places.upsertAreaCodes(List.copyOf(unique.values()));
        }
        return page;
    }

    private static TourPage<SourcePlace> savePlaces(PlaceRepository places, TourPage<SourcePlace> page) {
        Map<Long, SourcePlace> unique = new LinkedHashMap<>();
        page.items().forEach(p -> unique.put(p.placeId(), p));
        if (!unique.isEmpty()) {
            places.upsertPlaces(List.copyOf(unique.values()));
        }
        return page;
    }
}
