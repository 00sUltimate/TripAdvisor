package com.ultimate00s.tripadvisor.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ultimate00s.tripadvisor.member.application.MemberService;
import com.ultimate00s.tripadvisor.member.domain.Role;
import com.ultimate00s.tripadvisor.place.application.PlaceQueryService;
import com.zaxxer.hikari.HikariDataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** 읽기 DB 에 접속할 수 없어도 기동 · 헬스체크 · 쓰기는 정상이고 readOnly 조회만 빨리 실패한다. 1번 포트는 아무도 듣지 않는다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "DB_READ_URL=jdbc:postgresql://localhost:1/none",
        // 앱 풀 설정 (여기서는 기본값과 같은 30초) 이 읽기 풀의 짧은 대기를 덮지 않아야 한다.
        "spring.datasource.hikari.connection-timeout=30000",
        // 앱 풀의 수명 설정도 읽기 풀의 짧은 수명을 덮지 않아야 하고, 앱 풀에는 그대로 적용돼야 한다.
        "spring.datasource.hikari.max-lifetime=1200000",
        "JWT_SECRET=test-only-jwt-secret-0123456789abcdef",
        "DATA_GO_KR_SERVICE_KEY=test-only-service-key",
        "app.place-sync.cron=-",
        "management.server.port=0"})
@Testcontainers
// 캐시에 남은 컨텍스트는 JVM 종료 때 죽은 DB 로 하나씩 닫혀 surefire 의 30초 종료 한도를 넘긴다.
@DirtiesContext
class ReadDataSourceDownTests {

    @Container
    @ServiceConnection
    static PostgreSQLContainer primary = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    MemberService memberService;

    @Autowired
    PlaceQueryService placeQueryService;

    @Autowired
    @Qualifier("readDataSource")
    HikariDataSource readDataSource;

    @Autowired
    DataSource appDataSource;

    @LocalServerPort
    int port;

    @Test
    void onlyReadOnlyQueriesFail() throws Exception {
        Instant start = Instant.now();
        assertThatThrownBy(() -> placeQueryService.areas()).hasStackTraceContaining("read - Connection is not available");
        // 대기 1초 한 번이다. 예외 변환기가 DB 종류를 알아내려고 죽은 풀에서 두 번 더 기다리면 3초가 된다.
        assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofMillis(2500));
        assertThat(readDataSource.getConnectionTimeout()).isEqualTo(1000);
        assertThat(readDataSource.getMaxLifetime()).isEqualTo(300_000);
        assertThat(appDataSource.unwrap(HikariDataSource.class).getMaxLifetime()).isEqualTo(1_200_000);

        Long memberId = memberService.register("read-down@example.com", "password-1", "tester", Role.USER).memberId();
        assertThat(memberService.get(memberId).email()).isEqualTo("read-down@example.com");

        HttpResponse<String> health = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/healthz")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(health.statusCode()).isEqualTo(200);
    }
}
