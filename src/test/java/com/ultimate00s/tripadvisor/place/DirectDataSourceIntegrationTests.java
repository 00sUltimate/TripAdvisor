package com.ultimate00s.tripadvisor.place;

import static com.ultimate00s.tripadvisor.place.FakeTourApi.ok;
import static com.ultimate00s.tripadvisor.place.FakeTourApi.okList;
import static com.ultimate00s.tripadvisor.place.FakeTourApi.place;
import static org.assertj.core.api.Assertions.assertThat;

import com.ultimate00s.tripadvisor.place.infrastructure.batch.PlaceSyncScheduler;
import com.zaxxer.hikari.HikariDataSource;
import java.util.List;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** DB_DIRECT_URL 이 있으면 Flyway · Batch 메타만 직결 풀을 쓰고 앱은 기본 풀을 쓴다. 키 · 서명키는 테스트 전용 값이다. */
@SpringBootTest(properties = {"JWT_SECRET=test-only-jwt-secret-0123456789abcdef", "app.place-sync.cron=-",
        "DATA_GO_KR_SERVICE_KEY=test-only-service-key"})
@Testcontainers
class DirectDataSourceIntegrationTests {

    static final FakeTourApi api = new FakeTourApi();

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    // 같은 DB 를 application_name 만 다른 URL 로 가리켜, 어느 풀이 쓴 행인지 DB 쪽에서 구분한다.
    @DynamicPropertySource
    static void directUrl(DynamicPropertyRegistry registry) {
        registry.add("DB_DIRECT_URL", () -> postgres.getJdbcUrl()
                + (postgres.getJdbcUrl().contains("?") ? "&" : "?") + "ApplicationName=direct");
        registry.add("app.tour-api.base-url", api::baseUrl);
    }

    @Autowired
    DataSource dataSource;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    Flyway flyway;

    @Autowired
    PlaceSyncScheduler scheduler;

    @Test
    void appUsesDefaultPoolAndFlywayUsesDirectPool() {
        assertThat(((HikariDataSource) dataSource).getPoolName()).isNotEqualTo("direct");
        assertThat(jdbc.getDataSource()).isSameAs(dataSource);
        assertThat(((HikariDataSource) flyway.getConfiguration().getDataSource()).getPoolName()).isEqualTo("direct");
        assertThat(((HikariDataSource) flyway.getConfiguration().getDataSource()).getMaximumPoolSize()).isEqualTo(2);
    }

    @Test
    void jobRepositoryWritesThroughDirectPool() throws Exception {
        // 메타 행을 쓴 연결의 application_name 을 남긴다.
        jdbc.execute("ALTER TABLE batch_job_execution ADD COLUMN IF NOT EXISTS written_by text"
                + " DEFAULT current_setting('application_name')");
        jdbc.execute("ALTER TABLE batch_step_execution ADD COLUMN IF NOT EXISTS written_by text"
                + " DEFAULT current_setting('application_name')");
        api.handler = request -> switch (request.operation()) {
            case "ldongCode2" -> "Y".equals(request.param("lDongListYn"))
                    ? okList(0, List.of())
                    : ok(1, "{\"item\":{\"rnum\":1,\"code\":\"11\",\"name\":\"서울특별시\"}}");
            case "areaBasedList2" -> okList(1, List.of(place(1001, "11", "", "20261201120000", null)));
            case "detailCommon2" -> okList(1, List.of("{\"contentid\":\"1001\",\"overview\":\"overview\"}"));
            default -> throw new IllegalStateException(request.operation());
        };

        assertThat(scheduler.launch().orElseThrow().getStatus()).isEqualTo(BatchStatus.COMPLETED);

        assertThat(jdbc.queryForList("SELECT written_by FROM batch_job_execution UNION"
                + " SELECT written_by FROM batch_step_execution", String.class)).containsExactly("direct");
        assertThat(jdbc.queryForObject("SELECT overview FROM place WHERE place_id = 1001", String.class))
                .isEqualTo("overview");
    }
}
