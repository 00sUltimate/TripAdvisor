package com.ultimate00s.tripadvisor.place;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** 관광지 · 지역 조회 API (명세 1-4 · 4-4) 를 실제 PostgreSQL · 보안 필터 체인으로 검증한다. 인증 헤더는 일부러 보내지 않는다. */
@SpringBootTest(properties = {
        "JWT_SECRET=test-only-jwt-secret-0123456789abcdef",
        "DATA_GO_KR_SERVICE_KEY=test-only-service-key",
        "app.place-sync.cron=-",
        // 조회 규칙만 본다. 캐시 (PlaceListCacheIntegrationTests) 가 끼지 않게 닿지 않는 Redis 를 가리킨다 (fail-open)
        "spring.data.redis.port=1"})
@Testcontainers
class PlaceQueryIntegrationTests {


    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    WebApplicationContext context;

    @Autowired
    JdbcTemplate jdbc;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
        jdbc.update("delete from place");
        jdbc.update("delete from area_code");
        area(11, 0, "서울");
        area(11, 680, "강남구");
        area(11, 110, "종로구");
        area(26, 0, "부산");
    }

    @Test
    void defaultsToSeoulAndFiltersByAreaSigunguAndContentType() throws Exception {
        place(1, 12, 11, 680, "Gangnam park", 0, 0, true);
        place(2, 39, 11, 110, "Jongno food", 0, 0, true);
        place(3, 12, 26, 1, "Busan beach", 0, 0, true);

        search("").andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalCount").value(2));
        search("areaCode=26").andExpect(jsonPath("$.items[0].placeId").value(3));
        search("sigunguCode=110").andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.items[0].placeId").value(2));
        search("contentTypeId=12").andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.items[0].placeId").value(1));
        // 지원하지 않는 파라미터는 무시한다.
        search("foo=bar").andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(2));
    }

    @Test
    void listItemExposesAllFields() throws Exception {
        place(1, 14, 11, 680, "Museum", 2, 9, true);
        jdbc.update("update place set addr = 'Seoul 1', thumbnail_url = 'http://t/1.jpg', lat = 37.5, "
                + "lng = 127.025 where place_id = 1");

        search("").andExpect(jsonPath("$.items[0].placeId").value(1))
                .andExpect(jsonPath("$.items[0].contentTypeId").value(14))
                .andExpect(jsonPath("$.items[0].title").value("Museum"))
                .andExpect(jsonPath("$.items[0].addr").value("Seoul 1"))
                .andExpect(jsonPath("$.items[0].thumbnailUrl").value("http://t/1.jpg"))
                .andExpect(jsonPath("$.items[0].lat").value(37.5))
                .andExpect(jsonPath("$.items[0].lng").value(127.025))
                .andExpect(jsonPath("$.items[0].avgRating").value(4.5))
                .andExpect(jsonPath("$.items[0].reviewCount").value(2));
    }

    @Test
    void keywordMatchesCaseInsensitivelyAndTreatsLikeMetacharactersLiterally() throws Exception {
        place(1, 12, 11, 680, "Seoul Tower", 0, 0, true);
        place(2, 12, 11, 680, "100% juice", 0, 0, true);
        place(3, 12, 11, 680, "100x juice", 0, 0, true);
        place(4, 12, 11, 680, "a_b", 0, 0, true);
        place(5, 12, 11, 680, "aXb", 0, 0, true);
        place(6, 12, 11, 680, "back\\slash", 0, 0, true);

        search("keyword=tOWER").andExpect(jsonPath("$.totalCount").value(1));
        search("keyword=%20%20tower%20").andExpect(jsonPath("$.totalCount").value(1));
        search("keyword=%25").andExpect(jsonPath("$.totalCount").value(1)).andExpect(jsonPath("$.items[0].placeId").value(2));
        search("keyword=a_b").andExpect(jsonPath("$.totalCount").value(1)).andExpect(jsonPath("$.items[0].placeId").value(4));
        search("keyword=%5C").andExpect(jsonPath("$.totalCount").value(1)).andExpect(jsonPath("$.items[0].placeId").value(6));
        search("keyword=%20%20").andExpect(jsonPath("$.totalCount").value(6));
    }

    @Test
    void ordersByReviewCountThenPlaceIdAndPages() throws Exception {
        place(30, 12, 11, 680, "c", 1, 5, true);
        place(10, 12, 11, 680, "a", 1, 5, true);
        place(20, 12, 11, 680, "b", 3, 9, true);
        place(40, 12, 11, 680, "hidden", 99, 99, false);

        search("").andExpect(jsonPath("$.totalCount").value(3))
                .andExpect(jsonPath("$.items[0].placeId").value(20))
                .andExpect(jsonPath("$.items[1].placeId").value(10))
                .andExpect(jsonPath("$.items[2].placeId").value(30));
        search("page=1&size=2").andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].placeId").value(30))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalCount").value(3));
        search("page=5").andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.totalCount").value(3));
        search("keyword=nomatch").andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.totalCount").value(0));
    }

    @Test
    void avgRatingAndNullCoordinates() throws Exception {
        place(1, 12, 11, 680, "none", 0, 0, true);
        place(2, 12, 11, 680, "exact", 2, 8, true);
        place(3, 12, 11, 680, "round", 2, 9, true);   // 4.5
        place(4, 12, 11, 680, "down", 3, 10, true);   // 3.33 -> 3.3
        jdbc.update("update place set lat = 37.5, lng = 127.0250000 where place_id = 2");

        search("").andExpect(jsonPath("$.items[?(@.placeId==1)].avgRating").value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$.items[?(@.placeId==1)].lat").value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$.items[?(@.placeId==2)].avgRating").value(4.0))
                .andExpect(jsonPath("$.items[?(@.placeId==2)].lat").value(37.5))
                .andExpect(jsonPath("$.items[?(@.placeId==2)].lng").value(127.025))
                .andExpect(jsonPath("$.items[?(@.placeId==3)].avgRating").value(4.5))
                .andExpect(jsonPath("$.items[?(@.placeId==4)].avgRating").value(3.3));
        // 정수로 떨어져도 JSON 숫자는 4.0 이다.
        String body = search("keyword=exact").andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(body).contains("\"avgRating\":4.0");
    }

    @Test
    void invalidFilterReturns400() throws Exception {
        place(1, 12, 11, 680, "x", 0, 0, true);
        String tooLong = "a".repeat(51);
        for (String query : new String[] {
                "areaCode=99", "areaCode=11&sigunguCode=999", "areaCode=11&sigunguCode=0",
                "areaCode=26&sigunguCode=680", "contentTypeId=13", "keyword=" + tooLong, "keyword=a%00b"}) {
            expectError(search(query), 400, "ERR_INVALID_FILTER");
        }
        search("keyword=" + "a".repeat(50)).andExpect(status().isOk());
        // 길이는 UTF-16 단위가 아니라 code point 기준이다 (😀 = 서로게이트 쌍).
        search("keyword=" + "%F0%9F%98%80".repeat(50)).andExpect(status().isOk());
        expectError(search("keyword=" + "%F0%9F%98%80".repeat(51)), 400, "ERR_INVALID_FILTER");
    }

    @Test
    void invalidPagingOrNumberFormatReturns400() throws Exception {
        search("size=50").andExpect(status().isOk()).andExpect(jsonPath("$.size").value(50));
        for (String query : new String[] {"page=-1", "size=0", "size=51", "areaCode=abc", "sigunguCode=x", "page=1.5"}) {
            expectError(search(query), 400, "ERR_INVALID_INPUT");
        }
    }

    @Test
    void detailReturnsFieldsAndHiddenOrMissingIs404() throws Exception {
        place(1, 15, 11, 680, "Detail", 2, 9, true);
        place(2, 12, 11, 680, "Hidden", 0, 0, false);
        jdbc.update("update place set overview = 'about', addr = 'addr', thumbnail_url = 'http://t/d.jpg', "
                + "lat = 37.5, lng = 127.025 where place_id = 1");

        mockMvc.perform(get("/api/v1/places/1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.placeId").value(1))
                .andExpect(jsonPath("$.title").value("Detail"))
                .andExpect(jsonPath("$.contentTypeId").value(15))
                .andExpect(jsonPath("$.addr").value("addr"))
                .andExpect(jsonPath("$.thumbnailUrl").value("http://t/d.jpg"))
                .andExpect(jsonPath("$.lat").value(37.5))
                .andExpect(jsonPath("$.lng").value(127.025))
                .andExpect(jsonPath("$.overview").value("about"))
                .andExpect(jsonPath("$.sigunguCode").value(680))
                .andExpect(jsonPath("$.avgRating").value(4.5))
                .andExpect(jsonPath("$.reviewCount").value(2))
                .andExpect(jsonPath("$.syncedAt").value(org.hamcrest.Matchers.matchesPattern(
                        "\\d{4}-\\d{2}-\\d{2}T[\\d:.]+(Z|[+-]\\d{2}:\\d{2})")));
        expectError(mockMvc.perform(get("/api/v1/places/2")), 404, "ERR_PLACE_NOT_FOUND");
        expectError(mockMvc.perform(get("/api/v1/places/999")), 404, "ERR_PLACE_NOT_FOUND");
        expectError(mockMvc.perform(get("/api/v1/places/abc")), 400, "ERR_INVALID_INPUT");
    }

    @Test
    void areasAreSortedWithSigungusNested() throws Exception {
        area(50, 0, "제주");
        area(77, 10, "고아구"); // 시도 행이 없는 시군구는 응답에 나오지 않는다.
        mockMvc.perform(get("/api/v1/areas")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].areaCode").value(11))
                .andExpect(jsonPath("$.items[0].name").value("서울"))
                .andExpect(jsonPath("$.items[0].sigungus.length()").value(2))
                .andExpect(jsonPath("$.items[0].sigungus[0].sigunguCode").value(110))
                .andExpect(jsonPath("$.items[0].sigungus[0].name").value("종로구"))
                .andExpect(jsonPath("$.items[0].sigungus[1].sigunguCode").value(680))
                .andExpect(jsonPath("$.items[1].areaCode").value(26))
                .andExpect(jsonPath("$.items[1].sigungus").isEmpty())
                .andExpect(jsonPath("$.items[2].areaCode").value(50))
                .andExpect(jsonPath("$.items[2].sigungus").isEmpty());
    }

    private ResultActions search(String query) throws Exception {
        // URI 로 넘겨야 %25 같은 인코딩 값이 한 번 더 인코딩되지 않는다.
        return mockMvc.perform(get(URI.create("/api/v1/places?" + query)));
    }

    private void area(int areaCode, int sigunguCode, String name) {
        jdbc.update("insert into area_code (area_code, sigungu_code, name) values (?, ?, ?)", areaCode, sigunguCode, name);
    }

    private void place(long id, int type, int areaCode, int sigunguCode, String title, int reviewCount, int ratingSum,
            boolean visible) {
        jdbc.update("insert into place (place_id, content_type_id, title, area_code, sigungu_code, is_visible, "
                + "review_count, rating_sum, source_modified_at) values (?, ?, ?, ?, ?, ?, ?, ?, now())",
                id, type, title, areaCode, sigunguCode, visible, reviewCount, ratingSum);
    }

    private static void expectError(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value(code));
    }
}
