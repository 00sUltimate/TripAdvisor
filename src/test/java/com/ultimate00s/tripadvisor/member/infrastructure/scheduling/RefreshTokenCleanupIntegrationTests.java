package com.ultimate00s.tripadvisor.member.infrastructure.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** 테스트 값은 실제 비밀이 아니다. */
@SpringBootTest(properties = {
        "JWT_SECRET=test-only-jwt-secret-0123456789abcdef",
        "DATA_GO_KR_SERVICE_KEY=test-only-service-key",
        "app.place-sync.cron=-",
        "app.refresh-token-cleanup.cron=-"})
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class RefreshTokenCleanupIntegrationTests {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    RefreshTokenCleanupScheduler scheduler;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ThreadPoolTaskScheduler taskScheduler;

    @BeforeEach
    void clean() {
        jdbc.update("delete from refresh_token");
        jdbc.update("delete from member where email = 'cleanup@example.com'");
        jdbc.update("insert into member (email, password_hash, nickname) values "
                + "('cleanup@example.com', 'x', 'cleanup')");
    }

    @Test
    void deletesExpiredRegardlessOfRevocationAndKeepsUnexpired() {
        insert("expired-active", "now() - interval '1 day'", null);
        insert("expired-revoked", "now() - interval '1 day'", "now() - interval '2 day'");
        insert("live-active", "now() + interval '1 day'", null);
        insert("live-revoked", "now() + interval '1 day'", "now()");

        assertThat(scheduler.deleteExpired()).isEqualTo(2);

        assertThat(jdbc.queryForList("select token_hash from refresh_token order by token_hash", String.class))
                .extracting(String::trim).containsExactly("live-active", "live-revoked");
    }

    @Test
    void deletesMoreThanOneBatchAndLogsCount(CapturedOutput output) {
        int rows = RefreshTokenCleanupScheduler.BATCH_SIZE * 2 + 500;
        jdbc.update("insert into refresh_token (member_id, token_hash, expires_at) "
                + "select (select member_id from member where email = 'cleanup@example.com'), "
                + "lpad(g::text, 64, '0'), now() - interval '1 day' from generate_series(1, ?) g", rows);
        insert("live", "now() + interval '1 day'", null);

        assertThat(scheduler.deleteExpired()).isEqualTo(rows);

        assertThat(jdbc.queryForObject("select count(*) from refresh_token", Integer.class)).isEqualTo(1);
        assertThat(output).contains("Deleted " + rows + " expired refresh tokens");
    }

    @Test
    void skipsRowsLockedByAnotherTransactionWithoutWaiting() throws Exception {
        insert("locked-1", "now() - interval '1 day'", null);
        insert("locked-2", "now() - interval '1 day'", null);
        insert("free-1", "now() - interval '1 day'", null);
        try (Connection other = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(),
                postgres.getPassword())) {
            other.setAutoCommit(false);
            try (Statement st = other.createStatement()) {
                st.execute("select 1 from refresh_token where token_hash like 'locked-%' for update");
            }
            // 잠금을 기다리면 시간 제한에 걸린다.
            int deleted = CompletableFuture.supplyAsync(scheduler::deleteExpired).get(10, TimeUnit.SECONDS);
            other.rollback();

            assertThat(deleted).isEqualTo(1);
        }
        assertThat(jdbc.queryForList("select token_hash from refresh_token order by token_hash", String.class))
                .extracting(String::trim).containsExactly("locked-1", "locked-2");
    }

    @Test
    void schedulingPoolSizeIsTwo() {
        assertThat(taskScheduler.getScheduledThreadPoolExecutor().getCorePoolSize()).isEqualTo(2);
    }

    private void insert(String hash, String expiresAt, String revokedAt) {
        jdbc.update("insert into refresh_token (member_id, token_hash, expires_at, revoked_at) values "
                + "((select member_id from member where email = 'cleanup@example.com'), ?, "
                + expiresAt + ", " + (revokedAt == null ? "null" : revokedAt) + ")", hash);
    }
}
