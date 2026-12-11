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
        // http.server.requests 는 요청이 한 번 있어야 생긴다
        get(port, "/healthz");

        HttpResponse<String> management = get(managementPort, "/actuator/prometheus");
        assertThat(management.statusCode()).isEqualTo(200);
        assertThat(management.body()).contains("http_server_requests_seconds_bucket");

        HttpResponse<String> main = get(port, "/actuator/prometheus");
        assertThat(main.statusCode()).isIn(401, 404);
        assertThat(main.body()).doesNotContain("http_server_requests");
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
