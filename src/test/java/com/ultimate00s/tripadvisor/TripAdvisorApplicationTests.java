package com.ultimate00s.tripadvisor;

import static org.assertj.core.api.Assertions.assertThat;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.postgresql.jdbc.PgConnection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// 테스트 전용 서명키 (실제 비밀 아님)
@SpringBootTest(properties = {
        "JWT_SECRET=test-only-jwt-secret-0123456789abcdef",
        "DATA_GO_KR_SERVICE_KEY=test-only-service-key",
        "DB_READ_URL=",
        "app.place-sync.cron=-"})
@Testcontainers
class TripAdvisorApplicationTests {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    DataSource dataSource;

    @Test
    void contextLoadsAndAllMigrationsSucceed() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        Integer failed = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where not success", Integer.class);
        assertThat(failed).isZero();
        // V2 (Spring Batch 메타데이터) 가 실제로 적용됐는지 확인한다.
        assertThat(jdbc.queryForObject("select to_regclass('batch_job_instance')::text", String.class))
                .isEqualTo("batch_job_instance");
    }

    // .env.example 처럼 DB_READ_URL 이 빈 값이면 라우팅 프록시 없이 풀 하나만 쓴다.
    @Test
    void blankReadUrlKeepsSinglePool() {
        assertThat(dataSource).isInstanceOf(HikariDataSource.class);
    }

    @Test
    void appConnectionsDisableServerSidePreparedStatements() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.unwrap(PgConnection.class).getPrepareThreshold()).isZero();
        }
    }
}
