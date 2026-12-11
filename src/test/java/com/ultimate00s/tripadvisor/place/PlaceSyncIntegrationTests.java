package com.ultimate00s.tripadvisor.place;

import static com.ultimate00s.tripadvisor.place.FakeTourApi.ok;
import static com.ultimate00s.tripadvisor.place.FakeTourApi.okList;
import static com.ultimate00s.tripadvisor.place.FakeTourApi.place;
import static com.ultimate00s.tripadvisor.place.FakeTourApi.serviceError;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ultimate00s.tripadvisor.place.FakeTourApi.Reply;
import com.ultimate00s.tripadvisor.place.FakeTourApi.Request;
import com.ultimate00s.tripadvisor.place.infrastructure.batch.PlaceSyncScheduler;
import com.ultimate00s.tripadvisor.place.infrastructure.batch.SchedulerLock;
import com.ultimate00s.tripadvisor.place.infrastructure.external.TourApiException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.function.Function;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.web.util.UriUtils;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** placeSyncJob 을 실제 PostgreSQL 과 가짜 TourAPI 로 돌린다. 키 · 서명키는 테스트 전용 값이다. */
// lock-ttl 을 짧게 줘 실행 중 연장이 실제로 일어나게 한다.
@SpringBootTest(properties = {"JWT_SECRET=test-only-jwt-secret-0123456789abcdef", "app.place-sync.cron=-",
        "app.place-sync.lock-ttl=2s"})
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class PlaceSyncIntegrationTests {

    // + / = 가 원문 그대로 전달되는지, 어디에도 새지 않는지 본다.
    static final String KEY = "test+only/key==";
    static final String ENCODED_KEY = UriUtils.encode(KEY, StandardCharsets.UTF_8);
    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final String V1 = "20261201120000";
    static final String V2 = "20261210093000";
    static final FakeTourApi api = new FakeTourApi();
    static final String PLACE_SYNC_LOCK = "placeSyncJob";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void tourApi(DynamicPropertyRegistry registry) {
        registry.add("DATA_GO_KR_SERVICE_KEY", () -> KEY);
        registry.add("app.tour-api.base-url", api::baseUrl);
    }

    @Autowired
    PlaceSyncScheduler scheduler;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JobRepository jobRepository;

    @Autowired
    SchedulerLock lock;

    // KST 정오로 옮긴 시계: 테스트 도중 자정을 넘어 "오늘" 이 바뀌지 않는다. 흐르는 시계라 실행마다 requestedAt 이 다르다.
    @TestBean(name = "placeSyncClock")
    Clock placeSyncClock;

    static volatile boolean clockFails;

    static Clock placeSyncClock() {
        ZonedDateTime now = ZonedDateTime.now(KST);
        Clock noon = Clock.offset(Clock.system(KST), Duration.between(now, now.toLocalDate().atTime(12, 0).atZone(KST)));
        // clockFails 면 launch 도중 예외를 내게 한다.
        return new Clock() {
            @Override
            public ZoneId getZone() {
                return noon.getZone();
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return noon.withZone(zone);
            }

            @Override
            public Instant instant() {
                if (clockFails) {
                    throw new IllegalStateException("test clock failure");
                }
                return noon.instant();
            }
        };
    }

    volatile String overviewPrefix = "overview";

    @BeforeEach
    void reset() {
        jdbc.execute("TRUNCATE place, area_code, batch_job_instance, batch_job_execution, batch_job_execution_params,"
                + " batch_job_execution_context, batch_step_execution, batch_step_execution_context, scheduler_lock"
                + " CASCADE");
        clockFails = false;
        api.requests.clear();
        overviewPrefix = "overview";
        api.handler = full(List.of(
                // NUL 은 PostgreSQL 이 거부하므로 지워져 "title 1001" · "addr1 1001" 이 된다.
                List.of(place(1001, "title\\u0000 1001", "addr1 1001", "\\u0000", "11", "110", V1, null,
                                "https://example.com/1001.jpg"),
                        place(1002, "😀".repeat(201), "a".repeat(200), "b".repeat(100), "41", "", V1, null,
                                "https://example.com/" + "x".repeat(481))),
                List.of(place(1003, "41", "360", V1, null),
                        place(1004, "", "", V1, null))), 4);
    }

    /** areaBasedList2 는 pages 를 차례로 (numOfRows 보다 적게) 주고, 나머지는 정상 고정 응답. */
    Function<Request, Reply> full(List<List<String>> pages, int totalCount) {
        return request -> switch (request.operation()) {
            case "ldongCode2" -> "Y".equals(request.param("lDongListYn"))
                    ? ok(2, """
                        {"item":[{"lDongRegnCd":"11","lDongRegnNm":"서울특별시","lDongSignguCd":"110",\
                        "lDongSignguNm":"종로구","rnum":1},{"lDongRegnCd":"41","lDongRegnNm":"경기도",\
                        "lDongSignguCd":"360","lDongSignguNm":"남양주시","rnum":2}]}""")
                    // 1건이면 item 이 배열이 아니라 객체로 온다.
                    : ok(1, "{\"item\":{\"rnum\":1,\"code\":\"11\",\"name\":\"서울\\u0000특별시\"}}");
            case "areaBasedList2" -> okList(totalCount, pages.get(request.pageNo() - 1));
            case "areaBasedSyncList2" -> okList(0, List.of());
            case "detailCommon2" -> switch (request.param("contentId")) {
                case "1003" -> okList(0, List.of());
                // 게이트웨이는 정상이고 그 contentId 만 거부된 경우
                case "1002" -> FakeTourApi.json(200, "{\"response\":{\"header\":{\"resultCode\":\"10\","
                        + "\"resultMsg\":\"INVALID_REQUEST_PARAMETER_ERROR\"}}}");
                default -> okList(1, List.of("{\"contentid\":\"%s\",\"overview\":\"%s\\u0000 %s\"}"
                            .formatted(request.param("contentId"), overviewPrefix, request.param("contentId"))));
            };
            default -> throw new IllegalStateException(request.operation());
        };
    }

    @Test
    void fullSyncLoadsAreaCodesPlacesAndOverviews(CapturedOutput output) throws Exception {
        JobExecution execution = scheduler.launch().orElseThrow();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(execution.getJobParameters().getString("mode")).isEqualTo("FULL");
        assertThat(jdbc.queryForList("SELECT area_code || '/' || sigungu_code || '/' || name FROM area_code"
                + " ORDER BY area_code, sigungu_code", String.class))
                .containsExactly("11/0/서울특별시", "11/110/종로구", "41/360/남양주시");

        Map<String, Object> a = jdbc.queryForMap("SELECT * FROM place WHERE place_id = 1001");
        assertThat(a).containsEntry("content_type_id", 12).containsEntry("title", "title 1001")
                .containsEntry("addr", "addr1 1001").containsEntry("area_code", 11).containsEntry("sigungu_code", 110)
                .containsEntry("thumbnail_url", "https://example.com/1001.jpg").containsEntry("is_visible", true)
                .containsEntry("overview", "overview 1001");
        assertThat(a.get("lat").toString()).isEqualTo("37.6475770");
        assertThat(a.get("lng").toString()).isEqualTo("127.0155843");
        assertThat(jdbc.queryForObject("SELECT source_modified_at = '2026-12-01T12:00:00+09:00' FROM place"
                + " WHERE place_id = 1001", Boolean.class)).isTrue();

        // 길이 초과: title · addr 는 code point 기준으로 자르고 thumbnail 은 버린다. 빈 시군구는 NULL.
        Map<String, Object> b = jdbc.queryForMap("SELECT title, addr, thumbnail_url, sigungu_code,"
                + " char_length(title) AS title_len, char_length(addr) AS addr_len FROM place WHERE place_id = 1002");
        assertThat(b).containsEntry("title_len", 200).containsEntry("addr_len", 300)
                .containsEntry("thumbnail_url", null).containsEntry("sigungu_code", null);
        assertThat((String) b.get("title")).isEqualTo("😀".repeat(200));
        assertThat((String) b.get("addr")).isEqualTo("a".repeat(200) + " " + "b".repeat(99));

        // lDongRegnCd 가 빈 1004 는 건너뛰고, overview 가 없는 1003 은 "" 로 채운다.
        assertThat(jdbc.queryForList("SELECT place_id FROM place ORDER BY place_id", Long.class))
                .containsExactly(1001L, 1002L, 1003L);
        assertThat(jdbc.queryForObject("SELECT overview FROM place WHERE place_id = 1003", String.class)).isEmpty();
        // 1002 만 거부 (resultCode 10) 되면 "" 로 저장하고 step 은 계속한다.
        assertThat(jdbc.queryForObject("SELECT overview FROM place WHERE place_id = 1002", String.class)).isEmpty();
        StepExecution overviewStep = step(execution, "overviewStep");
        assertThat(overviewStep.getWriteCount()).isEqualTo(2);
        assertThat(overviewStep.getProcessSkipCount()).isEqualTo(1);
        assertThat(output).contains("Skipped overview of place 1002: TourAPI result code 10");
        StepExecution placeStep = step(execution, "placeStep");
        assertThat(placeStep.getWriteCount()).isEqualTo(3);
        assertThat(placeStep.getProcessSkipCount()).isEqualTo(1);
        assertThat(output).contains("contentid=1004");

        // 누적 건수가 totalCount 에 닿으면 멈춘다 (3페이지를 요청하지 않는다).
        assertThat(api.requests("areaBasedList2")).extracting(Request::pageNo).containsExactly(1, 2);
        assertThat(api.requests).allSatisfy(request -> {
            assertThat(request.param("serviceKey")).isEqualTo(KEY);
            assertThat(request.params()).containsEntry("MobileOS", "ETC").containsEntry("MobileApp", "TripAdvisor")
                    .containsEntry("_type", "json").containsEntry("numOfRows", "1000");
        });
    }

    @Test
    void secondRunIsIncrementalFromLastCompletedPlaceStepDay() throws Exception {
        assertThat(scheduler.launch().orElseThrow().getStatus()).isEqualTo(BatchStatus.COMPLETED);
        jdbc.update("UPDATE place SET review_count = 3, rating_sum = 12 WHERE place_id = 1001");
        // 직전 완료 placeStep 을 이틀 전으로 옮긴다. Spring Batch 는 JVM 기본 시간대의 벽시계로 기록한다.
        LocalDateTime lastStart = LocalDateTime.now().minusDays(2);
        jdbc.update("UPDATE batch_step_execution SET start_time = ? WHERE step_name = 'placeStep'", lastStart);
        LocalDate from = LocalDate.ofInstant(lastStart.atZone(ZoneId.systemDefault()).toInstant(), KST);
        LocalDate today = LocalDate.now(placeSyncClock);
        String todayParam = today.format(DateTimeFormatter.BASIC_ISO_DATE);
        api.requests.clear();
        overviewPrefix = "v2";
        Function<Request, Reply> base = api.handler;
        api.handler = request -> "areaBasedSyncList2".equals(request.operation())
                && todayParam.equals(request.param("modifiedtime"))
                ? okList(3, List.of(place(1001, "11", "110", V2, "1"), place(1002, "41", "", V1, "0"),
                        // 비공개 항목은 필수 값이 비어 변환하지 못해도 숨긴다.
                        place(1003, "", "", "", "", "", V1, "0", "")))
                : base.apply(request);

        JobExecution execution = scheduler.launch().orElseThrow();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(execution.getJobParameters().getString("mode")).isEqualTo("INCREMENTAL");
        assertThat(api.requests("areaBasedList2")).isEmpty();
        List<String> expectedDays = from.datesUntil(today.plusDays(1))
                .map(d -> d.format(DateTimeFormatter.BASIC_ISO_DATE)).toList();
        assertThat(expectedDays).hasSize(3);
        assertThat(api.requests("areaBasedSyncList2")).extracting(r -> r.param("modifiedtime"))
                .containsExactlyElementsOf(expectedDays);

        Map<String, Object> a = jdbc.queryForMap("SELECT * FROM place WHERE place_id = 1001");
        assertThat(a).containsEntry("review_count", 3).containsEntry("rating_sum", 12)
                .containsEntry("overview", "v2 1001").containsEntry("is_visible", true);
        // showflag 0 → 비공개. modifiedtime 이 같으니 overview 는 그대로 둔다.
        Map<String, Object> b = jdbc.queryForMap("SELECT * FROM place WHERE place_id = 1002");
        assertThat(b).containsEntry("is_visible", false).containsEntry("overview", "");
        assertThat(jdbc.queryForObject("SELECT is_visible FROM place WHERE place_id = 1003", Boolean.class)).isFalse();
        assertThat(api.requests("detailCommon2")).extracting(r -> r.param("contentId")).containsExactly("1001");
    }

    @Test
    void apiErrorsFailTheJobWithoutLeakingTheServiceKey(CapturedOutput output) throws Exception {
        List<Reply> errors = List.of(
                FakeTourApi.json(200, "{\"response\":{\"header\":{\"resultCode\":\"10\","
                        + "\"resultMsg\":\"INVALID_REQUEST_PARAMETER_ERROR\"}}}"),
                serviceError(403, "30", "SERVICE_KEY_IS_NOT_REGISTERED_ERROR"),
                new Reply(200, "text/xml;charset=UTF-8", """
                        <OpenAPI_ServiceResponse><cmmMsgHeader><errMsg>SERVICE ERROR</errMsg>\
                        <returnAuthMsg>LIMITED_NUMBER_OF_SERVICE_REQUESTS_EXCEEDS_ERROR</returnAuthMsg>\
                        <returnReasonCode>22</returnReasonCode></cmmMsgHeader></OpenAPI_ServiceResponse>"""),
                // 응답 없이 끊기면 RestClient 예외 메시지에 요청 URL (키 포함) 이 담긴다.
                new Reply(200, "application/json", null),
                // 서버가 오류 메시지에 키를 되돌려 줘도 예외 · 로그에 남지 않아야 한다.
                serviceError(200, "30", KEY + " " + ENCODED_KEY),
                FakeTourApi.json(200, "{\"response\":{\"header\":{\"resultCode\":\"10\",\"resultMsg\":\""
                        + KEY + " " + ENCODED_KEY + "\"}}}"),
                // 본문이 정상이어도 HTTP 상태가 실패면 실패다.
                FakeTourApi.json(500, "{\"response\":{\"header\":{\"resultCode\":\"0000\","
                        + "\"resultMsg\":\"OK\"},"
                        + "\"body\":{\"items\":\"\",\"numOfRows\":0,\"pageNo\":1,\"totalCount\":0}}}"));
        List<String> codes = new ArrayList<>();
        for (Reply error : errors) {
            api.handler = request -> error;
            JobExecution execution = scheduler.launch().orElseThrow();

            assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
            assertThat(step(execution, "areaCodeStep").getStatus()).isEqualTo(BatchStatus.FAILED);
            List<Throwable> failures = execution.getAllFailureExceptions();
            assertThat(failures).isNotEmpty().allSatisfy(failure -> {
                for (Throwable t = failure; t != null; t = t.getCause()) {
                    assertThat(String.valueOf(t)).doesNotContain(KEY).doesNotContain(ENCODED_KEY);
                }
            });
            assertThat(failures).hasAtLeastOneElementOfType(TourApiException.class);
            failures.stream().filter(TourApiException.class::isInstance)
                    .forEach(f -> codes.add(((TourApiException) f).code()));
            assertThat(execution.getExitStatus().getExitDescription()).doesNotContain(KEY).doesNotContain(ENCODED_KEY);
        }
        assertThat(codes).containsExactly("10", "30", "22", null, "30", "10", "0000");
        assertThat(api.requests).isNotEmpty()
                .allSatisfy(request -> assertThat(request.param("serviceKey")).isEqualTo(KEY));
        assertThat(output).doesNotContain(KEY).doesNotContain(ENCODED_KEY);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM batch_step_execution WHERE exit_message LIKE ?"
                + " OR exit_message LIKE ?", Integer.class, "%" + KEY + "%", "%" + ENCODED_KEY + "%")).isZero();
    }

    @Test
    void overviewQuotaFailureIsResumedByNextIncrementalRun() throws Exception {
        List<String> places = LongStream.rangeClosed(2001, 2150).mapToObj(id -> place(id, "11", "110", V1, null))
                .toList();
        Function<Request, Reply> normal = full(List.of(places), places.size());
        // 건마다 커밋하므로 2121 에서 한도 초과가 나도 2001~2120 은 남는다.
        api.handler = request -> "detailCommon2".equals(request.operation())
                && Long.parseLong(request.param("contentId")) > 2120
                ? serviceError(200, "22", "LIMITED_NUMBER_OF_SERVICE_REQUESTS_EXCEEDS_ERROR")
                : normal.apply(request);

        JobExecution first = scheduler.launch().orElseThrow();

        assertThat(first.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(step(first, "placeStep").getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(step(first, "overviewStep").getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(first.getAllFailureExceptions()).anySatisfy(f ->
                assertThat(f).isInstanceOfSatisfying(TourApiException.class, e -> assertThat(e.code()).isEqualTo("22")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM place WHERE overview IS NOT NULL", Integer.class))
                .isEqualTo(120);

        api.requests.clear();
        api.handler = normal;
        JobExecution second = scheduler.launch().orElseThrow();

        assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(second.getJobParameters().getString("mode")).isEqualTo("INCREMENTAL");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM place WHERE overview IS NULL", Integer.class)).isZero();
        assertThat(api.requests("detailCommon2")).extracting(r -> Long.parseLong(r.param("contentId")))
                .containsExactlyElementsOf(LongStream.rangeClosed(2121, 2150).boxed().toList());
    }

    @Test
    void staleRunningExecutionIsMarkedFailedAndLaunchProceeds(CapturedOutput output) throws Exception {
        JobExecution stale = runningExecution(Duration.ofHours(2));

        JobExecution execution = scheduler.launch().orElseThrow();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbc.queryForMap("SELECT status, end_time IS NOT NULL AS ended, exit_message"
                + " FROM batch_job_execution WHERE job_execution_id = ?", stale.getId()))
                .containsEntry("status", "FAILED").containsEntry("ended", true)
                .hasEntrySatisfying("exit_message", m -> assertThat((String) m).contains("stale"));
        assertThat(jdbc.queryForMap("SELECT status, end_time IS NOT NULL AS ended, exit_message"
                + " FROM batch_step_execution WHERE job_execution_id = ?", stale.getId()))
                .containsEntry("status", "FAILED").containsEntry("ended", true)
                .hasEntrySatisfying("exit_message", m -> assertThat((String) m).contains("stale"));
        assertThat(output).contains("Marked stale placeSyncJob execution " + stale.getId());
    }

    @Test
    void recentlyUpdatedRunningExecutionSkipsLaunch() throws Exception {
        JobExecution running = runningExecution(Duration.ofMinutes(10));

        assertThat(scheduler.launch()).isEmpty();

        assertThat(jdbc.queryForObject("SELECT status FROM batch_job_execution WHERE job_execution_id = ?",
                String.class, running.getId())).isEqualTo("STARTED");
        assertThat(api.requests).isEmpty();
    }

    @Test
    void lockIsTakenOnlyWhenFreeOrExpiredAndOnlyByItsOwnerExtendedOrReleased() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        Duration ttl = Duration.ofMinutes(1);
        assertThat(lock.acquire("test", a, ttl)).isTrue();
        Map<String, Object> heldByA = lockRow("test");

        assertThat(lock.acquire("test", b, ttl)).isFalse();
        assertThat(lock.extend("test", b, ttl)).isFalse();
        assertThat(lock.release("test", b)).isFalse();
        assertThat(lockRow("test")).isEqualTo(heldByA).containsEntry("owner", a);

        jdbc.update("UPDATE scheduler_lock SET locked_until = now() - interval '1 second' WHERE name = 'test'");
        assertThat(lock.acquire("test", b, ttl)).isTrue();
        Map<String, Object> heldByB = lockRow("test");
        assertThat(heldByB).containsEntry("owner", b);
        assertThat(jdbc.queryForObject("SELECT locked_until > now() FROM scheduler_lock WHERE name = 'test'",
                Boolean.class)).isTrue();

        assertThat(lock.extend("test", a, ttl)).isFalse();
        assertThat(lock.release("test", a)).isFalse();
        assertThat(lockRow("test")).isEqualTo(heldByB);

        assertThat(lock.extend("test", b, ttl)).isTrue();
        assertThat(lock.release("test", b)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scheduler_lock", Integer.class)).isZero();
    }

    @Test
    void concurrentAcquireOfFreeLockSucceedsExactlyOnce() throws Exception {
        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Boolean>> results = IntStream.range(0, threads).mapToObj(i -> pool.submit(() -> {
                start.await();
                return lock.acquire("test", UUID.randomUUID(), Duration.ofMinutes(1));
            })).toList();
            start.countDown();
            List<Boolean> acquired = new ArrayList<>();
            for (Future<Boolean> result : results) {
                acquired.add(result.get(30, TimeUnit.SECONDS));
            }
            assertThat(acquired).containsOnlyOnce(true).hasSize(threads);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void leaseStopsRenewingAfterMaxHold(CapturedOutput output) throws Exception {
        Duration ttl = Duration.ofSeconds(1);
        SchedulerLock.Lease lease = lock.lease("test", ttl, Duration.ofMillis(1500)).orElseThrow();
        try (lease) {
            // ttl 이 지났어도 maxHold 전에는 연장되어 있다.
            Thread.sleep(1_200);
            assertThat(lock.acquire("test", UUID.randomUUID(), ttl)).isFalse();
            // 연장이 멈추면 마지막 연장에서 ttl 뒤 다른 소유자가 잡는다.
            long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            boolean taken = false;
            while (!taken && System.nanoTime() < deadline) {
                Thread.sleep(100);
                taken = lock.acquire("test", UUID.randomUUID(), ttl);
            }
            assertThat(taken).isTrue();
        }
        assertThat(output).contains("Stopped renewing scheduler lock test");
    }

    @Test
    void concurrentLaunchRunsJobOnceAndLockIsRenewedWhileItRuns(CapturedOutput output) throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch proceed = new CountDownLatch(1);
        Function<Request, Reply> normal = api.handler;
        api.handler = request -> {
            entered.countDown();
            try {
                if (!proceed.await(60, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("test did not release the blocked request");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            return normal.apply(request);
        };
        ExecutorService other = Executors.newSingleThreadExecutor();
        try {
            Future<Optional<JobExecution>> first = other.submit(scheduler::launch);
            assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
            Map<String, Object> held = lockRow(PLACE_SYNC_LOCK);

            assertThat(scheduler.launch()).isEmpty();

            // ttl (2s) 을 두 번 넘게 지나도 연장되어 있어 다른 획득이 계속 실패한다.
            Thread.sleep(5_000);
            assertThat(lock.acquire(PLACE_SYNC_LOCK, UUID.randomUUID(), Duration.ofSeconds(2))).isFalse();
            assertThat(scheduler.launch()).isEmpty();
            assertThat(lockRow(PLACE_SYNC_LOCK)).containsEntry("owner", held.get("owner"));
            assertThat((BigDecimal) lockRow(PLACE_SYNC_LOCK).get("locked_until"))
                    .isGreaterThan((BigDecimal) held.get("locked_until"));

            proceed.countDown();
            assertThat(first.get(60, TimeUnit.SECONDS).orElseThrow().getStatus()).isEqualTo(BatchStatus.COMPLETED);
        } finally {
            proceed.countDown();
            other.shutdownNow();
        }
        assertThat(output).contains("Skipped placeSyncJob: scheduler lock is held by another launch")
                .doesNotContain("is still running").doesNotContain("Lost scheduler lock");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM batch_job_execution", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scheduler_lock", Integer.class)).isZero();
        assertThat(Thread.getAllStackTraces().keySet()).noneMatch(t -> t.getName().startsWith("scheduler-lock-"));
    }

    @Test
    void failedJobAndExceptionReleaseTheLock() throws Exception {
        api.handler = request -> serviceError(200, "30", "SERVICE_KEY_IS_NOT_REGISTERED_ERROR");
        assertThat(scheduler.launch().orElseThrow().getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scheduler_lock", Integer.class)).isZero();

        clockFails = true;
        assertThatThrownBy(scheduler::launch).isInstanceOf(IllegalStateException.class)
                .hasMessage("test clock failure");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM scheduler_lock", Integer.class)).isZero();
    }

    private Map<String, Object> lockRow(String name) {
        return jdbc.queryForMap("SELECT owner, extract(epoch FROM locked_until) AS locked_until FROM scheduler_lock"
                + " WHERE name = ?", name);
    }

    /** 프로세스가 죽어 STARTED 로 남은 실행을 흉내 낸다. 시각은 앱 Clock 기준 age 전으로 되돌린다. */
    private JobExecution runningExecution(Duration age) throws Exception {
        JobParameters parameters = new JobParametersBuilder().addString("requestedAt", "crashed").toJobParameters();
        JobInstance instance = jobRepository.createJobInstance("placeSyncJob", parameters);
        JobExecution execution = jobRepository.createJobExecution(instance, parameters, new ExecutionContext());
        execution.setStatus(BatchStatus.STARTED);
        execution.setStartTime(LocalDateTime.now());
        jobRepository.update(execution);
        StepExecution step = jobRepository.createStepExecution("placeStep", execution);
        step.setStatus(BatchStatus.STARTED);
        jobRepository.update(step);
        LocalDateTime then = LocalDateTime.ofInstant(placeSyncClock.instant(), ZoneId.systemDefault()).minus(age);
        jdbc.update("UPDATE batch_job_execution SET create_time = ?, start_time = ?, last_updated = ?"
                + " WHERE job_execution_id = ?", then, then, then, execution.getId());
        jdbc.update("UPDATE batch_step_execution SET create_time = ?, start_time = ?, last_updated = ?"
                + " WHERE job_execution_id = ?", then, then, then, execution.getId());
        return execution;
    }

    private static StepExecution step(JobExecution execution, String name) {
        return execution.getStepExecutions().stream().filter(s -> s.getStepName().equals(name)).findFirst()
                .orElseThrow();
    }
}
