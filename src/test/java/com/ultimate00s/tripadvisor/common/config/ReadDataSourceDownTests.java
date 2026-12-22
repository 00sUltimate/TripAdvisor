package com.ultimate00s.tripadvisor.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ultimate00s.tripadvisor.member.application.MemberService;
import com.ultimate00s.tripadvisor.member.domain.Role;
import com.ultimate00s.tripadvisor.place.application.PlaceQueryService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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

    @LocalServerPort
    int port;

    @Test
    void onlyReadOnlyQueriesFail() throws Exception {
        Instant start = Instant.now();
        assertThatThrownBy(() -> placeQueryService.areas()).hasStackTraceContaining("read - Connection is not available");
        // 첫 실패는 예외 변환기가 DB 종류를 알아내려고 연결을 두 번 더 기다려 약 9초다. Hikari 기본값이면 한 번에 30초다.
        assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(25));

        Long memberId = memberService.register("read-down@example.com", "password-1", "tester", Role.USER).memberId();
        assertThat(memberService.get(memberId).email()).isEqualTo("read-down@example.com");

        HttpResponse<String> health = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/healthz")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(health.statusCode()).isEqualTo(200);
    }
}
