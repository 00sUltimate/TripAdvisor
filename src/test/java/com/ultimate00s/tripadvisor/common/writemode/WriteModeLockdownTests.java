package com.ultimate00s.tripadvisor.common.writemode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** DB 락다운 L2 (명세 7-1): READ_ONLY_NON_CRITICAL 이면 리뷰 · 일정 쓰기만 503 이고 나머지는 정상이다. */
@SpringBootTest(properties = {
        "JWT_SECRET=test-only-jwt-secret-0123456789abcdef",
        "DATA_GO_KR_SERVICE_KEY=test-only-service-key",
        "app.place-sync.cron=-"})
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class WriteModeLockdownTests {

    static final String READ_ONLY = "READ_ONLY_NON_CRITICAL";
    static final String PASSWORD = "password-123";
    static final AtomicLong SEQ = new AtomicLong();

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
    JwtEncoder jwtEncoder;

    @Autowired
    StringRedisTemplate redisTemplate;

    // 테스트 메서드마다 인스턴스가 새로 생겨도 플래그 스냅샷의 만료 시각과 같은 시간축을 쓰도록 static 이다.
    static final AtomicLong NANOS = new AtomicLong();

    // 5초를 실제로 기다리지 않도록 시간원을 테스트가 쥔 플래그로 인터셉터의 주입 대상을 바꾼다.
    @TestConfiguration
    static class TestClockConfig {

        @Bean
        @Primary
        WriteModeFlag testWriteModeFlag(StringRedisTemplate redis) {
            return new WriteModeFlag(redis, NANOS::get);
        }
    }
    MockMvc mockMvc;
    String token;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
        if (redis.isRunning()) {
            redisTemplate.delete(WriteModeFlag.KEY);
        }
        NANOS.addAndGet(WriteModeFlag.CACHE_NANOS);
        long memberId = jdbc.queryForObject(
                "insert into member (email, password_hash, nickname) values (?, 'x', 'n') returning member_id",
                Long.class, "wm" + SEQ.incrementAndGet() + "@example.com");
        token = token(memberId);
    }

    @Test
    @Order(1)
    void readOnlyRejectsAllSevenWritesBeforeBodyValidation(CapturedOutput output) throws Exception {
        setFlag(READ_ONLY);

        // 바디 · 대상이 모두 잘못돼도 503 이 먼저다.
        for (MockHttpServletRequestBuilder request : List.of(
                post("/api/v1/places/1/reviews"), patch("/api/v1/reviews/1"), delete("/api/v1/reviews/1"),
                post("/api/v1/plans"), put("/api/v1/plans/1"), delete("/api/v1/plans/1"),
                post("/api/v1/plans/1/items"))) {
            mockMvc.perform(auth(request.contentType(MediaType.APPLICATION_JSON).content("{}")))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"))
                    .andExpect(jsonPath("$.code").value("ERR_SERVICE_READ_ONLY"))
                    .andExpect(jsonPath("$.status").value(503));
        }
        // 의도된 503 은 ERROR 로그를 남기지 않는다.
        assertThat(output).doesNotContain("Business exception with server error code");
    }

    @Test
    @Order(2)
    void readOnlyKeepsReadsLoginAndRefreshWorking() throws Exception {
        long placeId = SEQ.incrementAndGet();
        jdbc.update("insert into place (place_id, content_type_id, title, area_code, is_visible, source_modified_at) "
                + "values (?, 12, 'place', 1, true, now())", placeId);
        setFlag(READ_ONLY);

        String email = "wm" + SEQ.incrementAndGet() + "@example.com";
        mockMvc.perform(json(post("/api/v1/members"),
                        "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",\"nickname\":\"n\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/v1/places/" + placeId + "/reviews")).andExpect(status().isOk());
        mockMvc.perform(auth(get("/api/v1/plans"))).andExpect(status().isOk());
        String login = mockMvc.perform(json(post("/api/v1/auth/login"),
                        "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String refreshed = mockMvc.perform(json(post("/api/v1/auth/refresh"),
                        "{\"refreshToken\":\"" + JsonPath.read(login, "$.refreshToken") + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mockMvc.perform(json(post("/api/v1/auth/logout"),
                        "{\"refreshToken\":\"" + JsonPath.read(refreshed, "$.refreshToken") + "\"}")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + JsonPath.read(refreshed, "$.accessToken")))
                .andExpect(status().isNoContent());
    }

    @Test
    @Order(3)
    void writesWorkWhenKeyIsMissingNormalOrUnknown() throws Exception {
        expectPlanCreated();
        for (String value : new String[] {"NORMAL", "MAINTENANCE"}) {
            setFlag(value);
            expectPlanCreated();
        }
    }

    @Test
    @Order(4)
    void flagChangeTakesEffectWithinFiveSeconds() throws Exception {
        setFlag(READ_ONLY);
        expectPlanRejected();
        redisTemplate.opsForValue().set(WriteModeFlag.KEY, "NORMAL");
        expectPlanRejected(); // 아직 캐시
        NANOS.addAndGet(WriteModeFlag.CACHE_NANOS);
        expectPlanCreated();
    }

    // Redis 를 멈추므로 마지막에 실행한다.
    @Test
    @Order(99)
    void writesWorkWhenRedisIsDown() throws Exception {
        setFlag(READ_ONLY);
        expectPlanRejected();

        redis.stop();
        NANOS.addAndGet(WriteModeFlag.CACHE_NANOS);
        expectPlanCreated();
    }

    private void setFlag(String value) {
        redisTemplate.opsForValue().set(WriteModeFlag.KEY, value);
        NANOS.addAndGet(WriteModeFlag.CACHE_NANOS);
    }

    private void expectPlanRejected() throws Exception {
        plan().andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("ERR_SERVICE_READ_ONLY"));
    }

    private void expectPlanCreated() throws Exception {
        plan().andExpect(status().isCreated());
    }

    private ResultActions plan() throws Exception {
        return mockMvc.perform(auth(json(post("/api/v1/plans"),
                "{\"title\":\"t\",\"startDate\":\"2026-01-01\",\"endDate\":\"2026-01-01\",\"days\":[]}")));
    }

    private String token(long memberId) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(String.valueOf(memberId)).claim("role", "USER").issuedAt(now).expiresAt(now.plusSeconds(1800)).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder) {
        return builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
