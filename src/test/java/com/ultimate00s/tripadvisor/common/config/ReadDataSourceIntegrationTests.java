package com.ultimate00s.tripadvisor.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ultimate00s.tripadvisor.member.application.MemberService;
import com.ultimate00s.tripadvisor.member.domain.Role;
import com.ultimate00s.tripadvisor.place.application.PlaceQueryService;
import com.ultimate00s.tripadvisor.trip.application.PlanInput;
import com.ultimate00s.tripadvisor.trip.application.TripService;
import com.zaxxer.hikari.HikariDataSource;
import java.time.LocalDate;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.jdbc.PgConnection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * DB_READ_URL 이 있으면 readOnly 트랜잭션만 읽기 DB 로 간다. 복제하지 않는 PostgreSQL 두 개에 다른 이름을 넣어 구분한다.
 * 운영처럼 DB_DIRECT_URL 도 함께 준다. 키 · 서명키는 테스트 전용 값이다.
 */
@SpringBootTest(properties = {"JWT_SECRET=test-only-jwt-secret-0123456789abcdef", "app.place-sync.cron=-",
        "DATA_GO_KR_SERVICE_KEY=test-only-service-key"})
@Testcontainers
// 캐시에 남은 컨텍스트는 JVM 종료 때 죽은 DB 로 하나씩 닫혀 surefire 의 30초 종료 한도를 넘긴다.
@DirtiesContext
class ReadDataSourceIntegrationTests {

    @Container
    @ServiceConnection
    static PostgreSQLContainer primary = new PostgreSQLContainer("postgres:16-alpine");

    @Container
    static PostgreSQLContainer replica = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void urls(DynamicPropertyRegistry registry) {
        registry.add("DB_READ_URL", replica::getJdbcUrl);
        registry.add("DB_DIRECT_URL", primary::getJdbcUrl);
    }

    @Autowired
    ApplicationContext context;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlaceQueryService placeQueryService;

    @Autowired
    TripService tripService;

    @Autowired
    MemberService memberService;

    final JdbcTemplate primaryDb = direct(primary);
    final JdbcTemplate replicaDb = direct(replica);

    @BeforeEach
    void nameEachDatabase() {
        Flyway.configure().dataSource(replicaDb.getDataSource()).load().migrate();
        name(primaryDb, "primary");
        name(replicaDb, "replica");
    }

    @Test
    void readOnlyTransactionReadsFromReplica() {
        assertThat(areaName()).isEqualTo("replica");
    }

    @Test
    void writeTransactionAndNonTransactionalQueriesStayOnPrimary() {
        Long memberId = memberService.register("read-routing@example.com", "password-1", "tester", Role.USER).memberId();
        LocalDate day = LocalDate.of(2026, 12, 1);
        // create 는 쓴 행을 같은 트랜잭션에서 다시 읽어 돌려준다.
        Long planId = tripService.create(memberId, new PlanInput("plan", day, day, List.of())).planId();

        assertThat(primaryDb.queryForList("SELECT plan_id FROM trip_plan", Long.class)).containsExactly(planId);
        assertThat(replicaDb.queryForObject("SELECT count(*) FROM trip_plan", Long.class)).isZero();
        assertThat(tripService.list(memberId)).hasSize(1);
        // 상세는 편집의 기준이라 지연된 복제본을 읽으면 안 된다.
        assertThat(tripService.get(planId, memberId).title()).isEqualTo("plan");
        // 쓰기 트랜잭션에 참여한 readOnly 조회는 방금 쓴 것을 봐야 하므로 주 DB 다.
        assertThat(new TransactionTemplate(transactionManager).<String>execute(status -> areaName()))
                .isEqualTo("primary");
    }

    // 장애 전환으로 읽기 주소가 주 노드를 가리켜도 readOnly 트랜잭션의 쓰기는 지금처럼 거부돼야 한다.
    @Test
    void readOnlyTransactionRejectsWrites() {
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        assertThatThrownBy(() -> readOnly.executeWithoutResult(status -> jdbc.update("DELETE FROM area_code")))
                .hasStackTraceContaining("read-only transaction");
    }

    @Test
    void readPoolSharesAppPoolSettingsAndReportsMetrics() throws Exception {
        HikariDataSource read = context.getBean("readDataSource", HikariDataSource.class);
        assertThat(read.getMetricsTrackerFactory()).isNotNull();
        try (var connection = read.getConnection()) {
            assertThat(connection.unwrap(PgConnection.class).getPrepareThreshold()).isZero();
        }
    }

    private String areaName() {
        return placeQueryService.areas().items().getFirst().name();
    }

    private static void name(JdbcTemplate db, String name) {
        db.update("INSERT INTO area_code (area_code, name) VALUES (11, ?) ON CONFLICT DO NOTHING", name);
    }

    private static JdbcTemplate direct(PostgreSQLContainer db) {
        return new JdbcTemplate(new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword()));
    }
}
