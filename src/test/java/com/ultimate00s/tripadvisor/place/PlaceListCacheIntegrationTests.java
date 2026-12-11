package com.ultimate00s.tripadvisor.place;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ultimate00s.tripadvisor.place.application.PlaceQueryService;
import java.net.URI;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** 관광지 목록 조회 캐시 (명세 F02, 키 형식 4-2) 를 실제 Redis · PostgreSQL 로 검증한다. */
@SpringBootTest(properties = {
        "JWT_SECRET=test-only-jwt-secret-0123456789abcdef",
        "DATA_GO_KR_SERVICE_KEY=test-only-service-key",
        "app.place-sync.cron=-",
        // 만료 반영을 기다릴 수 있게 짧게 둔다.
        "app.place-cache.ttl=2s"})
@Testcontainers
class PlaceListCacheIntegrationTests {

    private static final long TTL_MILLIS = 2000;
    private static final String KEY_PATTERN = "places:list:[0-9a-f]{64}";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @Autowired
    WebApplicationContext context;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    StringRedisTemplate redisTemplate;

    @MockitoSpyBean
    PlatformTransactionManager transactionManager;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
        redisTemplate.delete(redisTemplate.keys("*"));
        jdbc.update("delete from place");
        jdbc.update("delete from area_code");
        jdbc.update("insert into area_code (area_code, sigungu_code, name) values (11, 0, '서울'), (11, 680, '강남구')");
        // BigDecimal 좌표 · 평점과 null 평점 (리뷰 0건) · null 좌표를 함께 둔다.
        place(1, "Seoul Tower", 2, 9);
        place(2, "Seoul Park", 0, 0);
        jdbc.update("update place set lat = 37.5512345, lng = 126.9882000, addr = 'Seoul' where place_id = 1");
    }

    @Test
    void secondIdenticalQueryIsServedFromCacheWithIdenticalBody() throws Exception {
        byte[] first = list("keyword=seoul");
        assertThat(new String(first)).contains("\"avgRating\":null").contains("\"avgRating\":4.5")
                .contains("\"lat\":37.5512345");

        // DB 를 바꿔도 같은 질의는 캐시된 응답을 그대로 돌려준다 (DB 를 치지 않는다).
        jdbc.update("update place set title = 'Changed', review_count = 5, rating_sum = 25 where place_id = 1");
        jdbc.update("delete from place where place_id = 2");

        assertThat(list("keyword=seoul")).isEqualTo(first);
        // keyword 앞뒤 공백만 다른 질의는 같은 키다.
        assertThat(list("keyword=%20%20seoul%20")).isEqualTo(first);
        assertThat(cacheKeys()).hasSize(1);
    }

    @Test
    void cacheHitDoesNotStartTransaction() throws Exception {
        list("");
        verify(transactionManager, atLeastOnce()).getTransaction(any());
        clearInvocations(transactionManager);

        list("");
        verify(transactionManager, never()).getTransaction(any());
    }

    @Test
    void differentQueriesUseSeparateKeysWithPrefixAndTtl() throws Exception {
        list("");
        list("sigunguCode=680");
        list("contentTypeId=12");
        list("keyword=tower");
        list("page=1");
        list("size=5");

        Set<String> keys = cacheKeys();
        assertThat(keys).hasSize(6).allMatch(key -> key.matches(KEY_PATTERN));
        for (String key : keys) {
            assertThat(redisTemplate.getExpire(key, TimeUnit.MILLISECONDS)).isPositive().isLessThanOrEqualTo(TTL_MILLIS);
        }
        // 다른 키 (리프레시 토큰 등) 를 만들지 않는다.
        assertThat(redisTemplate.keys("*")).isEqualTo(keys);
    }

    @Test
    void dbChangeIsVisibleAfterTtlExpires() throws Exception {
        assertThat(new String(list(""))).contains("Seoul Tower");
        jdbc.update("update place set title = 'Changed' where place_id = 1");
        assertThat(new String(list(""))).contains("Seoul Tower");

        Awaitility.await().atMost(Duration.ofSeconds(10)).pollInterval(Duration.ofMillis(200))
                .untilAsserted(() -> assertThat(new String(list(""))).contains("Changed"));
    }

    @Test
    void errorsDetailAndAreasDoNotCreateKeys() throws Exception {
        for (String query : new String[] {"areaCode=99", "contentTypeId=13", "keyword=a%00b", "size=51"}) {
            mockMvc.perform(get(URI.create("/api/v1/places?" + query))).andExpect(status().isBadRequest());
        }
        mockMvc.perform(get("/api/v1/places/1")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/areas")).andExpect(status().isOk());

        assertThat(redisTemplate.keys("*")).isEmpty();
    }

    @Test
    void cacheKeyKeepsNullAndMalformedKeywordDistinct() {
        assertThat(PlaceQueryService.listCacheKey(11, null, null, "", 0, 20))
                .isNotEqualTo(PlaceQueryService.listCacheKey(11, 0, null, "", 0, 20))
                .isNotEqualTo(PlaceQueryService.listCacheKey(11, null, 0, "", 0, 20));
        // UTF-8 로 바꾸면 짝 없는 surrogate 가 '?' 가 되어 400 대상 질의가 정상 질의의 캐시를 맞힐 수 있다.
        assertThat(PlaceQueryService.listCacheKey(11, null, null, "\uD800", 0, 20))
                .isNotEqualTo(PlaceQueryService.listCacheKey(11, null, null, "?", 0, 20));
    }

    private byte[] list(String query) throws Exception {
        return mockMvc.perform(get(URI.create("/api/v1/places?" + query)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
    }

    private Set<String> cacheKeys() {
        return redisTemplate.keys("places:list:*");
    }

    private void place(long id, String title, int reviewCount, int ratingSum) {
        jdbc.update("insert into place (place_id, content_type_id, title, area_code, sigungu_code, is_visible, "
                + "review_count, rating_sum, source_modified_at) values (?, 12, ?, 11, 680, true, ?, ?, now())",
                id, title, reviewCount, ratingSum);
    }
}
