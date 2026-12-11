package com.ultimate00s.tripadvisor.place;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * 연결된 Redis 가 죽으면 끊긴 연결로의 명령을 즉시 거부해 DB 로 바로 조회한다 (재연결 대기 큐 없음).
 * Redis 접속은 @ServiceConnection 대신 application.yml 경로 (REDIS_PASSWORD 빈 값) 로 해 빈 비밀번호가 AUTH 를 보내지 않음도 본다.
 */
@SpringBootTest(properties = {
        "JWT_SECRET=test-only-jwt-secret-0123456789abcdef",
        "DATA_GO_KR_SERVICE_KEY=test-only-service-key",
        "app.place-sync.cron=-"})
@Testcontainers
class PlaceListCacheRedisDownTests {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void redisAddress(DynamicPropertyRegistry registry) {
        registry.add("REDIS_HOST", redis::getHost);
        registry.add("REDIS_PORT", () -> redis.getMappedPort(6379));
    }

    @Autowired
    WebApplicationContext context;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    StringRedisTemplate redisTemplate;

    @Test
    void killedRedisFailsFastWithoutAuthForEmptyPassword() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
        jdbc.update("delete from place");
        jdbc.update("delete from area_code");
        jdbc.update("insert into area_code (area_code, sigungu_code, name) values (11, 0, '서울')");
        jdbc.update("insert into place (place_id, content_type_id, title, area_code, sigungu_code, is_visible, "
                + "review_count, rating_sum, source_modified_at) values (1, 12, 'x', 11, 1, true, 0, 0, now())");

        // 인증 없는 Redis 에 AUTH 를 보냈다면 연결이 실패해 키가 생기지 않는다.
        list(mockMvc, "");
        assertThat(redisTemplate.keys("places:list:*")).hasSize(1);

        redis.stop();
        Duration killed = list(mockMvc, "contentTypeId=12");
        assertThat(killed).isLessThan(Duration.ofMillis(200));
        System.out.printf("fail-open latency: killed=%dms%n", killed.toMillis());
    }

    private static Duration list(MockMvc mockMvc, String query) throws Exception {
        long started = System.nanoTime();
        mockMvc.perform(get("/api/v1/places?" + query)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(1));
        return Duration.ofNanos(System.nanoTime() - started);
    }
}
