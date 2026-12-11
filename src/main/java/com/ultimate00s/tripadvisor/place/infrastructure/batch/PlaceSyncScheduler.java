package com.ultimate00s.tripadvisor.place.infrastructure.batch;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobExecutionException;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * placeSyncJob 을 매일 실행한다 (app.place-sync.cron, "-" 이면 끈다). 실행마다 새 JobInstance 를 만들고
 * FAILED 인스턴스는 재시작하지 않는다 — 다음 실행이 마지막 완료 placeStep 기준으로 범위를 다시 잡는다.
 */
@Component
@EnableScheduling
@EnableConfigurationProperties(PlaceSyncProperties.class)
public class PlaceSyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(PlaceSyncScheduler.class);
    // 정상 실행은 이보다 훨씬 자주 커밋한다. 넘으면 프로세스가 죽어 남은 실행으로 본다.
    private static final Duration STALE_AFTER = Duration.ofHours(1);

    // Spring Batch 는 시작 시각을 JVM 기본 시간대의 LocalDateTime 으로 TIMESTAMP 컬럼에 쓴다.
    private static final String LAST_COMPLETED_PLACE_STEP_START = """
            SELECT max(s.start_time)
            FROM batch_step_execution s
            JOIN batch_job_execution e ON e.job_execution_id = s.job_execution_id
            JOIN batch_job_instance i ON i.job_instance_id = e.job_instance_id
            WHERE i.job_name = ? AND s.step_name = ? AND s.status = 'COMPLETED'
            """;

    private final JobOperator jobOperator;
    private final JobRepository jobRepository;
    private final Job placeSyncJob;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final SchedulerLock lock;
    private final PlaceSyncProperties properties;

    public PlaceSyncScheduler(JobOperator jobOperator, JobRepository jobRepository, Job placeSyncJob,
                              JdbcTemplate jdbc, @Qualifier(PlaceSyncJobConfig.CLOCK) Clock clock,
                              SchedulerLock lock, PlaceSyncProperties properties) {
        this.jobOperator = jobOperator;
        this.jobRepository = jobRepository;
        this.placeSyncJob = placeSyncJob;
        this.jdbc = jdbc;
        this.clock = clock;
        this.lock = lock;
        this.properties = properties;
    }

    @Scheduled(cron = "${app.place-sync.cron}", zone = "Asia/Seoul")
    public void scheduled() throws JobExecutionException {
        launch();
    }

    /**
     * 다른 태스크가 잠금 (scheduler_lock) 을 갖고 있거나 실행 중인 placeSyncJob 이 있으면 건너뛰고 empty.
     * 단 STALE_AFTER 넘게 갱신이 없는 실행은 죽은 것으로 보고 FAILED 로 정리한 뒤 진행한다.
     * 동기 실행이라 끝난 JobExecution 을 돌려준다. 확인부터 끝날 때까지 잠금을 쥔다.
     */
    public Optional<JobExecution> launch() throws JobExecutionException {
        Optional<SchedulerLock.Lease> lease = lock.lease(PlaceSyncJobConfig.JOB_NAME, properties.lockTtl(),
                STALE_AFTER);
        if (lease.isEmpty()) {
            log.warn("Skipped {}: scheduler lock is held by another launch", PlaceSyncJobConfig.JOB_NAME);
            return Optional.empty();
        }
        SchedulerLock.Lease held = lease.get();
        try (held) {
            return launchLocked();
        }
    }

    private Optional<JobExecution> launchLocked() throws JobExecutionException {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneId.systemDefault());
        for (JobExecution running : jobRepository.findRunningJobExecutions(PlaceSyncJobConfig.JOB_NAME)) {
            // 목록 조회 결과는 step 실행을 다 싣지 않을 수 있어 다시 읽는다.
            JobExecution execution = jobRepository.getJobExecution(running.getId());
            if (lastTouched(execution).isAfter(now.minus(STALE_AFTER))) {
                log.warn("Skipped {}: execution {} is still running", PlaceSyncJobConfig.JOB_NAME, execution.getId());
                return Optional.empty();
            }
            markStale(execution, now);
        }
        LocalDateTime lastStart = jdbc.queryForObject(LAST_COMPLETED_PLACE_STEP_START, LocalDateTime.class,
                PlaceSyncJobConfig.JOB_NAME, PlaceSyncJobConfig.PLACE_STEP);
        PlaceSyncPlan plan = PlaceSyncPlan.of(
                Optional.ofNullable(lastStart).map(t -> t.atZone(ZoneId.systemDefault()).toInstant()), clock);
        log.info("Starting {} mode={} from={} to={}", PlaceSyncJobConfig.JOB_NAME, plan.mode(), plan.fromDate(),
                plan.toDate());
        JobExecution execution = jobOperator.start(placeSyncJob, plan.toJobParameters(clock.instant()));
        log.info("Finished {} status={}", PlaceSyncJobConfig.JOB_NAME, execution.getStatus());
        return Optional.of(execution);
    }

    // 정상 실행은 페이지 · 건마다 커밋하며 step 실행의 last_updated 를 갱신한다.
    private static LocalDateTime lastTouched(JobExecution execution) {
        return Stream.concat(
                        Stream.of(execution.getLastUpdated(), execution.getStartTime(), execution.getCreateTime()),
                        execution.getStepExecutions().stream()
                                .flatMap(step -> Stream.of(step.getLastUpdated(), step.getStartTime())))
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(LocalDateTime.MIN);
    }

    private void markStale(JobExecution execution, LocalDateTime now) {
        String description = "stale: no update for over " + STALE_AFTER + ", marked FAILED before a new launch";
        for (StepExecution step : execution.getStepExecutions()) {
            if (step.getStatus().isRunning()) {
                step.setStatus(BatchStatus.FAILED);
                step.setEndTime(now);
                step.setExitStatus(ExitStatus.FAILED.addExitDescription(description));
                jobRepository.update(step);
            }
        }
        execution.setStatus(BatchStatus.FAILED);
        execution.setEndTime(now);
        execution.setExitStatus(ExitStatus.FAILED.addExitDescription(description));
        jobRepository.update(execution);
        log.warn("Marked stale {} execution {} as FAILED (last update {})", PlaceSyncJobConfig.JOB_NAME,
                execution.getId(), lastTouched(execution));
    }
}
