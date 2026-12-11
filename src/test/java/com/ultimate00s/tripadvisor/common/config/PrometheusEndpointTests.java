package com.ultimate00s.tripadvisor.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** 지표는 관리 포트로만 나가고, 메인 포트는 ALB 헬스체크 경로만 유지한다 (#31). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "JWT_SECRET=test-only-jwt-secret-0123456789abcdef",
        "DATA_GO_KR_SERVICE_KEY=test-only-service-key",
        "app.place-sync.cron=-",
        "management.server.port=0"})
@Testcontainers
class PrometheusEndpointTests {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    int port;

    @LocalManagementPort
    int managementPort;

    @Test
    void prometheusIsServedOnManagementPortOnly() throws Exception {
        // http.server.requests 는 요청이 한 번 있어야 생기고 기록이 응답보다 늦을 수 있어 짧게 재시도한다
        get(port, "/healthz");
        HttpResponse<String> management = get(managementPort, "/actuator/prometheus");
        for (int i = 0; i < 20 && !management.body().contains("http_server_requests_seconds_bucket"); i++) {
            Thread.sleep(100);
            management = get(managementPort, "/actuator/prometheus");
        }
        assertThat(management.statusCode()).isEqualTo(200);
        assertThat(management.body()).contains("http_server_requests_seconds_bucket");

        HttpResponse<String> main = get(port, "/actuator/prometheus");
        assertThat(main.statusCode()).isEqualTo(404);
        assertThat(main.body()).doesNotContain("http_server_requests");
        // 인증이 필요한 나머지 actuator 는 관리 포트에서도 막힌다
        assertThat(get(managementPort, "/actuator/metrics").statusCode()).isEqualTo(401);
    }

    @Test
    void healthStaysOnMainPortAtHealthz() throws Exception {
        HttpResponse<String> main = get(port, "/healthz");
        assertThat(main.statusCode()).isEqualTo(200);
        assertThat(main.body()).contains("\"status\":\"UP\"");
        assertThat(get(port, "/actuator/health").statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> get(int targetPort, String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + targetPort + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
