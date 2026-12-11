package com.ultimate00s.tripadvisor.place.infrastructure.batch;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobExecutionException;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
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
public class PlaceSyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(PlaceSyncScheduler.class);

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

    public PlaceSyncScheduler(JobOperator jobOperator, JobRepository jobRepository, Job placeSyncJob,
                              JdbcTemplate jdbc, Clock clock) {
        this.jobOperator = jobOperator;
        this.jobRepository = jobRepository;
        this.placeSyncJob = placeSyncJob;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Scheduled(cron = "${app.place-sync.cron}", zone = "Asia/Seoul")
    public void scheduled() throws JobExecutionException {
        launch();
    }

    /** 실행 중인 placeSyncJob 이 있으면 건너뛰고 empty. 동기 실행이라 끝난 JobExecution 을 돌려준다. */
    public Optional<JobExecution> launch() throws JobExecutionException {
        if (!jobRepository.findRunningJobExecutions(PlaceSyncJobConfig.JOB_NAME).isEmpty()) {
            log.warn("Skipped {}: a previous execution is still running", PlaceSyncJobConfig.JOB_NAME);
            return Optional.empty();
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
}
