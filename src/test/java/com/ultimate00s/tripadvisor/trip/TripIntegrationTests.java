package com.ultimate00s.tripadvisor.trip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ultimate00s.tripadvisor.common.error.BusinessException;
import com.ultimate00s.tripadvisor.common.error.ErrorCode;
import com.ultimate00s.tripadvisor.trip.application.PlanInput;
import com.ultimate00s.tripadvisor.trip.application.TripService;
import com.ultimate00s.tripadvisor.trip.domain.TripRepository;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** F05 인수 조건 (명세 1-6 · 4-6) 을 실제 PostgreSQL · 보안 필터 체인으로 검증한다. 테스트 값은 실제 비밀이 아니다. */
@SpringBootTest(properties = {
        "JWT_SECRET=" + TripIntegrationTests.SECRET,
        "DATA_GO_KR_SERVICE_KEY=test-only-service-key",
        "app.place-sync.cron=-"})
@Testcontainers
class TripIntegrationTests {

    static final String SECRET = "test-only-jwt-secret-0123456789abcdef";
    static final AtomicLong SEQ = new AtomicLong();
    static final String EMOJI = "😀";
    static final String PLANS = "/api/v1/plans";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    WebApplicationContext context;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JwtEncoder jwtEncoder;

    @Autowired
    TripRepository tripRepository;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    void createReturns201WithItemsInRequestOrderAndPlaceInfo() throws Exception {
        Member alice = member("alice");
        long p1 = place(true, "Haeundae", new BigDecimal("35.1586975"), new BigDecimal("129.1603842"));
        long p2 = place(true);
        long p3 = place(true);
        String days = "{\"dayNo\":2,\"items\":[{\"placeId\":" + p3 + "}]},"
                + "{\"dayNo\":1,\"items\":[{\"placeId\":" + p1 + ",\"memo\":\"  morning  \"},"
                + "{\"placeId\":" + p2 + ",\"memo\":\"   \"}]}";

        String body = create(alice, plan("  Busan trip  ", "2027-01-01", "2027-01-03", days))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Busan trip"))
                .andExpect(jsonPath("$.startDate").value("2027-01-01"))
                .andExpect(jsonPath("$.endDate").value("2027-01-03"))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.days.length()").value(2))
                .andExpect(jsonPath("$.days[0].dayNo").value(1))
                .andExpect(jsonPath("$.days[0].items.length()").value(2))
                .andExpect(jsonPath("$.days[0].items[0].itemId").exists())
                .andExpect(jsonPath("$.days[0].items[0].seq").value(1))
                .andExpect(jsonPath("$.days[0].items[0].placeId").value(p1))
                .andExpect(jsonPath("$.days[0].items[0].title").value("Haeundae"))
                .andExpect(jsonPath("$.days[0].items[0].lat").value(35.1586975))
                .andExpect(jsonPath("$.days[0].items[0].lng").value(129.1603842))
                .andExpect(jsonPath("$.days[0].items[0].memo").value("morning"))
                .andExpect(jsonPath("$.days[0].items[1].seq").value(2))
                .andExpect(jsonPath("$.days[0].items[1].placeId").value(p2))
                .andExpect(jsonPath("$.days[0].items[1].lat").isEmpty())
                .andExpect(jsonPath("$.days[0].items[1].memo").isEmpty())
                .andExpect(jsonPath("$.days[1].dayNo").value(2))
                .andExpect(jsonPath("$.days[1].items[0].seq").value(1))
                .andExpect(jsonPath("$.days[1].items[0].placeId").value(p3))
                .andReturn().getResponse().getContentAsString();
        long planId = ((Number) JsonPath.read(body, "$.planId")).longValue();

        // 저장도 요청 순서대로 (dayNo 2 가 먼저 들어간다)
        assertThat(jdbc.queryForList("select day_no, seq, place_id from trip_item where plan_id = ? order by item_id",
                planId)).containsExactly(
                Map.of("day_no", 2, "seq", 1, "place_id", p3),
                Map.of("day_no", 1, "seq", 1, "place_id", p1),
                Map.of("day_no", 1, "seq", 2, "place_id", p2));
        assertThat(jdbc.queryForObject("select member_id from trip_plan where plan_id = ?", Long.class, planId))
                .isEqualTo(alice.id());

        // 항목 없는 일정 · 항목 없는 일차도 만들 수 있고, 빈 일차는 응답에 나오지 않는다.
        create(alice, plan("empty", "2027-01-01", "2027-01-01", "")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.days.length()").value(0));
        create(alice, plan("empty day", "2027-01-01", "2027-01-02", "{\"dayNo\":1,\"items\":[]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.days.length()").value(0));
    }

    @Test
    void createRequiresAuthenticatedExistingMember() throws Exception {
        String body = plan("x", "2027-01-01", "2027-01-01", "");
        expectError(mockMvc.perform(json(post(PLANS), body)), 401, "ERR_UNAUTHORIZED");
        // 서명 · 만료는 유효하지만 member 행이 없는 토큰
        long ghostId = 999_999_999_999L;
        expectError(create(new Member(ghostId, token(ghostId)), body), 401, "ERR_UNAUTHORIZED");
        assertThat(jdbc.queryForObject("select count(*) from trip_plan where member_id = ?", Integer.class, ghostId))
                .isZero();
        for (MockHttpServletRequestBuilder request : List.of(get(PLANS), get(PLANS + "/1"),
                json(put(PLANS + "/1"), body), delete(PLANS + "/1"),
                json(post(PLANS + "/1/items"), "{\"dayNo\":1,\"placeId\":1}"))) {
            expectError(mockMvc.perform(request), 401, "ERR_UNAUTHORIZED");
        }
    }

    @Test
    void planRuleViolationsReturnInvalidPlan() throws Exception {
        Member alice = member("alice");
        long visible = place(true);
        long hidden = place(false);
        long missing = SEQ.incrementAndGet() + 1_000_000;
        String[] bodies = {
                plan("x", "2027-01-02", "2027-01-01", ""),
                plan("x", "2027-01-10", "2027-01-01", ""),
                plan("x", "2027-01-01", "2027-01-31", ""),
                plan("x", "2027-01-01", "2027-01-03", day(0, visible)),
                plan("x", "2027-01-01", "2027-01-03", day(-1)),
                plan("x", "2027-01-01", "2027-01-03", day(4, visible)),
                plan("x", "2027-01-01", "2027-01-03", day(1, visible) + "," + day(1)),
                plan("x", "2027-01-01", "2027-01-03", day(2, repeat(visible, 21))),
                plan("x", "2027-01-01", "2027-01-03", day(1, visible, missing)),
                plan("x", "2027-01-01", "2027-01-03", day(1, visible) + "," + day(2, hidden)),
        };
        for (String body : bodies) {
            expectError(create(alice, body), 400, "ERR_INVALID_PLAN");
        }
        assertNoPlans(alice);
    }

    @Test
    void formatViolationsReturnInvalidInput() throws Exception {
        Member alice = member("alice");
        long placeId = place(true);
        String days = day(1, placeId);
        String[] bodies = {
                plan("   ", "2027-01-01", "2027-01-01", days),
                plan("", "2027-01-01", "2027-01-01", days),
                plan("a".repeat(101), "2027-01-01", "2027-01-01", days),
                plan(EMOJI.repeat(101), "2027-01-01", "2027-01-01", days),
                plan("a\\u0000b", "2027-01-01", "2027-01-01", days),
                plan("a\\ud800b", "2027-01-01", "2027-01-01", days),
                plan("a\\udc00", "2027-01-01", "2027-01-01", days),
                "{\"title\":123,\"startDate\":\"2027-01-01\",\"endDate\":\"2027-01-01\",\"days\":[" + days + "]}",
                // epoch day 20819 = 2027-01-01. 정수를 날짜로 바꿔 받으면 정상 일정이라 201 이 된다.
                "{\"title\":\"x\",\"startDate\":20819,\"endDate\":\"2027-01-01\",\"days\":[" + days + "]}",
                plan("x", "2027-01-01", "2027-01-01", "{\"dayNo\":\"1\",\"items\":[{\"placeId\":" + placeId + "}]}"),
                plan("x", "2027-01-01", "2027-01-01", "{\"dayNo\":1,\"items\":[{\"placeId\":\"" + placeId + "\"}]}"),
                plan("x", "2027-01-01", "2027-01-01",
                        "{\"dayNo\":1,\"items\":[{\"placeId\":" + placeId + ",\"memo\":true}]}"),
                plan("x", "2027-01-01", "2027-01-01",
                        "{\"dayNo\":1,\"items\":[{\"placeId\":" + placeId + ",\"memo\":\"\\udc00\"}]}"),
                plan("x", "2027-01-01", "2027-01-01",
                        "{\"dayNo\":1,\"items\":[{\"placeId\":" + placeId + ",\"memo\":\"" + "m".repeat(201) + "\"}]}"),
                plan("x", "2027-01-01", "2027-01-01",
                        "{\"dayNo\":1,\"items\":[{\"placeId\":" + placeId + ",\"memo\":\"a\\u0000b\"}]}"),
                plan("x", "2027/01/01", "2027-01-01", days),
                plan("x", "2027-1-1", "2027-01-01", days),
                plan("x", "2027-02-30", "2027-03-01", days),
                "{\"startDate\":\"2027-01-01\",\"endDate\":\"2027-01-01\",\"days\":[]}",
                "{\"title\":\"x\",\"endDate\":\"2027-01-01\",\"days\":[]}",
                "{\"title\":\"x\",\"startDate\":\"2027-01-01\",\"endDate\":\"2027-01-01\"}",
                plan("x", "2027-01-01", "2027-01-01", "{\"items\":[]}"),
                plan("x", "2027-01-01", "2027-01-01", "{\"dayNo\":1}"),
                plan("x", "2027-01-01", "2027-01-01", "{\"dayNo\":1,\"items\":[{\"memo\":\"m\"}]}"),
                plan("x", "2027-01-01", "2027-01-01", "{\"dayNo\":1.5,\"items\":[]}"),
                plan("x", "2027-01-01", "2027-01-01", "null"),
                plan("x", "+10000000-01-01", "+10000000-01-02", ""),
                plan("x", "+999999999-12-31", "+999999999-12-31", ""),
                plan("x", "9999-12-31", "+10000-01-01", ""),
                plan("x", "0000-12-31", "0001-01-01", ""),
                plan("x", "2027-01-01", "2027-01-01", "{\"dayNo\":99999999999,\"items\":[]}"),
                plan("x", "2027-01-01", "2027-01-01", "{\"dayNo\":1,\"items\":[{\"placeId\":99999999999999999999}]}"),
                "{\"title\":\"x\",\"startDate\":\"2027-01-01\",\"endDate\":\"2027-01-01\",\"days\":null}",
                "{\"title\":\"x\",\"startDate\":\"2027-01-01\",\"endDate\":\"2027-01-01\",\"days\":{}}",
                "{not json",
        };
        for (String body : bodies) {
            expectError(create(alice, body), 400, "ERR_INVALID_INPUT");
        }
        assertNoPlans(alice);
        // 같은 형식 규칙이 PUT 에도 걸리고, 일정은 그대로다.
        long planId = createdPlanId(create(alice, plan("keep", "2027-01-01", "2027-01-01", days)));
        Snapshot before = snapshot(planId);
        for (String body : bodies) {
            expectError(update(alice, planId, body), 400, "ERR_INVALID_INPUT");
        }
        assertThat(snapshot(planId)).isEqualTo(before);
    }

    @Test
    void boundaryPlansAreAccepted() throws Exception {
        Member alice = member("alice");
        long placeId = place(true);
        create(alice, plan("thirty", "2027-01-01", "2027-01-30", day(30, placeId))).andExpect(status().isCreated());
        create(alice, plan("one", "2027-01-01", "2027-01-01", day(1, placeId))).andExpect(status().isCreated());
        // 지원하는 마지막 날짜 (연도 9999) 도 기간 규칙 안이면 통과한다.
        long lastDay = createdPlanId(create(alice, plan("last", "9999-12-02", "9999-12-31", day(30, placeId))));
        update(alice, lastDay, plan("last", "9999-12-31", "9999-12-31", day(1, placeId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.endDate").value("9999-12-31"));
        create(alice, plan("first", "0001-01-01", "0001-01-01", "")).andExpect(status().isCreated());
        // 같은 관광지를 한 일차에 20번 담아도 된다 (일차당 상한만 본다).
        create(alice, plan("twenty", "2027-01-01", "2027-01-02", day(2, repeat(placeId, 20))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.days[0].items.length()").value(20))
                .andExpect(jsonPath("$.days[0].items[19].seq").value(20));
        long planId = createdPlanId(create(alice, plan(EMOJI.repeat(100), "2027-01-01", "2027-01-01",
                "{\"dayNo\":1,\"items\":[{\"placeId\":" + placeId + ",\"memo\":\"" + EMOJI.repeat(200) + "\"}]}")));
        assertThat(jdbc.queryForObject("select char_length(title) from trip_plan where plan_id = ?", Integer.class, planId))
                .isEqualTo(100);
        assertThat(jdbc.queryForObject("select char_length(memo) from trip_item where plan_id = ?", Integer.class, planId))
                .isEqualTo(200);
    }

    @Test
    void listReturnsOnlyOwnPlansNewestFirstWithPlaceCount() throws Exception {
        Member alice = member("alice");
        long placeId = place(true);
        long older = createdPlanId(create(alice, plan("older", "2027-01-01", "2027-01-02", "")));
        long newer = createdPlanId(create(alice, plan("newer", "2027-03-01", "2027-03-02",
                day(1, placeId, placeId) + "," + day(2, placeId))));
        create(member("bob"), plan("bob's", "2027-01-01", "2027-01-01", "")).andExpect(status().isCreated());

        mockMvc.perform(auth(get(PLANS), alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].planId").value(newer))
                .andExpect(jsonPath("$.items[0].title").value("newer"))
                .andExpect(jsonPath("$.items[0].startDate").value("2027-03-01"))
                .andExpect(jsonPath("$.items[0].endDate").value("2027-03-02"))
                .andExpect(jsonPath("$.items[0].placeCount").value(3))
                .andExpect(jsonPath("$.items[0].createdAt").exists())
                .andExpect(jsonPath("$.items[1].planId").value(older))
                .andExpect(jsonPath("$.items[1].placeCount").value(0));

        mockMvc.perform(auth(get(PLANS), member("carol")))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"items\":[]}", JsonCompareMode.STRICT));
    }

    @Test
    void listReturnsCoverImageOfFirstItemPlaceOrNull() throws Exception {
        Member alice = member("alice");
        long first = place(true);
        long second = place(true);
        long noPhoto = place(true);
        jdbc.update("update place set thumbnail_url = 'https://img/first.jpg' where place_id = ?", first);
        jdbc.update("update place set thumbnail_url = 'https://img/second.jpg' where place_id = ?", second);
        // 요청에서 2일차를 먼저 넣어도 첫 항목은 1일차 1번이다.
        long withPhoto = createdPlanId(create(alice, plan("photo", "2027-01-01", "2027-01-02",
                day(2, second) + "," + day(1, first, second))));
        long empty = createdPlanId(create(alice, plan("empty", "2027-01-01", "2027-01-01", "")));
        long firstHasNone = createdPlanId(create(alice, plan("none", "2027-01-01", "2027-01-01",
                day(1, noPhoto, second))));

        String body = mockMvc.perform(auth(get(PLANS), alice)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(body, "$.items[?(@.planId==" + withPhoto + ")].coverImageUrl"))
                .containsExactly("https://img/first.jpg");
        assertThat(JsonPath.<List<String>>read(body, "$.items[?(@.planId==" + empty + ")].coverImageUrl"))
                .containsExactly((String) null);
        assertThat(JsonPath.<List<String>>read(body, "$.items[?(@.planId==" + firstHasNone + ")].coverImageUrl"))
                .containsExactly((String) null);
    }

    @Test
    void getReturnsDetailOrNotFoundOrForbidden() throws Exception {
        Member alice = member("alice");
        long placeId = place(true, "Gyeongbokgung", null, null);
        long planId = createdPlanId(create(alice, plan("Seoul", "2027-01-01", "2027-01-02", day(2, placeId))));

        mockMvc.perform(auth(get(PLANS + "/" + planId), alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planId").value(planId))
                .andExpect(jsonPath("$.title").value("Seoul"))
                .andExpect(jsonPath("$.days[0].dayNo").value(2))
                .andExpect(jsonPath("$.days[0].items[0].title").value("Gyeongbokgung"))
                .andExpect(jsonPath("$.days[0].items[0].lat").isEmpty())
                .andExpect(jsonPath("$.createdAt").exists());
        // 비공개로 바뀐 관광지도 상세에는 그대로 보인다.
        jdbc.update("update place set is_visible = false where place_id = ?", placeId);
        mockMvc.perform(auth(get(PLANS + "/" + planId), alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days[0].items[0].placeId").value(placeId));

        expectError(mockMvc.perform(auth(get(PLANS + "/" + planId), member("bob"))), 403, "ERR_PLAN_FORBIDDEN");
        expectError(mockMvc.perform(auth(get(PLANS + "/" + (planId + 1_000_000)), alice)), 404, "ERR_PLAN_NOT_FOUND");
        expectError(mockMvc.perform(auth(get(PLANS + "/abc"), alice)), 400, "ERR_INVALID_INPUT");
    }

    @Test
    void updateReplacesAllItemsAndPeriod() throws Exception {
        Member alice = member("alice");
        long p1 = place(true);
        long p2 = place(true);
        long p3 = place(true);
        long planId = createdPlanId(create(alice, plan("before", "2027-01-01", "2027-01-03",
                day(1, p1, p2) + "," + day(3, p3))));
        String createdAt = jdbc.queryForObject("select created_at::text from trip_plan where plan_id = ?", String.class,
                planId);

        update(alice, planId, plan(" after ", "2027-02-01", "2027-02-02", day(2, p3, p1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planId").value(planId))
                .andExpect(jsonPath("$.title").value("after"))
                .andExpect(jsonPath("$.startDate").value("2027-02-01"))
                .andExpect(jsonPath("$.endDate").value("2027-02-02"))
                .andExpect(jsonPath("$.days.length()").value(1))
                .andExpect(jsonPath("$.days[0].dayNo").value(2))
                .andExpect(jsonPath("$.days[0].items[0].seq").value(1))
                .andExpect(jsonPath("$.days[0].items[0].placeId").value(p3))
                .andExpect(jsonPath("$.days[0].items[1].seq").value(2))
                .andExpect(jsonPath("$.days[0].items[1].placeId").value(p1));
        assertThat(jdbc.queryForList("select day_no, seq, place_id from trip_item where plan_id = ? order by seq",
                planId)).containsExactly(
                Map.of("day_no", 2, "seq", 1, "place_id", p3),
                Map.of("day_no", 2, "seq", 2, "place_id", p1));
        assertThat(jdbc.queryForObject("select created_at::text from trip_plan where plan_id = ?", String.class, planId))
                .isEqualTo(createdAt);
        assertThat(jdbc.queryForObject("select updated_at > created_at from trip_plan where plan_id = ?", Boolean.class,
                planId)).isTrue();

        update(alice, planId, plan("cleared", "2027-02-01", "2027-02-01", ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days.length()").value(0));
        assertThat(jdbc.queryForObject("select count(*) from trip_item where plan_id = ?", Integer.class, planId)).isZero();
    }

    @Test
    void updateKeepsHiddenPlacesAlreadyInPlanButRejectsNewHiddenPlaces() throws Exception {
        Member alice = member("alice");
        long kept = place(true);
        long visible = place(true);
        long newlyHidden = place(false);
        long planId = createdPlanId(create(alice, plan("x", "2027-01-01", "2027-01-02", day(1, kept))));
        jdbc.update("update place set is_visible = false where place_id = ?", kept);

        update(alice, planId, plan("x", "2027-01-01", "2027-01-02", day(1, visible) + "," + day(2, kept, kept)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days[1].items.length()").value(2));

        Snapshot before = snapshot(planId);
        expectError(update(alice, planId, plan("y", "2027-01-01", "2027-01-02", day(1, kept, newlyHidden))),
                400, "ERR_INVALID_PLAN");
        assertThat(snapshot(planId)).isEqualTo(before);
        // 새 일정에는 비공개 관광지를 넣을 수 없다.
        expectError(create(alice, plan("z", "2027-01-01", "2027-01-01", day(1, kept))), 400, "ERR_INVALID_PLAN");
    }

    @Test
    void failedUpdateLeavesPlanAndItemsUntouched() throws Exception {
        Member alice = member("alice");
        long placeId = place(true);
        long planId = createdPlanId(create(alice, plan("keep", "2027-01-01", "2027-01-03",
                day(1, placeId, placeId) + "," + day(3, placeId))));
        Snapshot before = snapshot(planId);
        long missing = SEQ.incrementAndGet() + 1_000_000;

        String[][] cases = {
                {plan("x", "2027-01-05", "2027-01-01", day(1, placeId)), "ERR_INVALID_PLAN"},
                {plan("x", "2027-01-01", "2027-01-31", day(1, placeId)), "ERR_INVALID_PLAN"},
                {plan("x", "2027-01-01", "2027-01-02", day(3, placeId)), "ERR_INVALID_PLAN"},
                {plan("x", "2027-01-01", "2027-01-02", day(1, placeId) + "," + day(1, placeId)), "ERR_INVALID_PLAN"},
                {plan("x", "2027-01-01", "2027-01-02", day(1, repeat(placeId, 21))), "ERR_INVALID_PLAN"},
                {plan("x", "2027-01-01", "2027-01-02", day(1, placeId, missing)), "ERR_INVALID_PLAN"},
                {plan("   ", "2027-01-01", "2027-01-02", day(1, placeId)), "ERR_INVALID_INPUT"},
                {"{not json", "ERR_INVALID_INPUT"},
        };
        for (String[] c : cases) {
            expectError(update(alice, planId, c[0]), 400, c[1]);
            assertThat(snapshot(planId)).as(c[0]).isEqualTo(before);
        }
    }

    @Test
    void updateOrDeleteOfMissingOrOthersPlanFails() throws Exception {
        Member alice = member("alice");
        Member bob = member("bob");
        long placeId = place(true);
        long planId = createdPlanId(create(alice, plan("mine", "2027-01-01", "2027-01-01", day(1, placeId))));
        Snapshot before = snapshot(planId);
        String body = plan("stolen", "2027-01-01", "2027-01-01", "");

        expectError(update(bob, planId, body), 403, "ERR_PLAN_FORBIDDEN");
        expectError(mockMvc.perform(auth(delete(PLANS + "/" + planId), bob)), 403, "ERR_PLAN_FORBIDDEN");
        assertThat(snapshot(planId)).isEqualTo(before);

        long missing = planId + 1_000_000;
        expectError(update(alice, missing, body), 404, "ERR_PLAN_NOT_FOUND");
        expectError(mockMvc.perform(auth(delete(PLANS + "/" + missing), alice)), 404, "ERR_PLAN_NOT_FOUND");
        // 존재 판정이 소유권보다 먼저고, 둘 다 일정 규칙 검증보다 먼저다.
        expectError(update(bob, missing, plan("x", "2027-01-05", "2027-01-01", "")), 404, "ERR_PLAN_NOT_FOUND");
        expectError(update(bob, planId, plan("x", "2027-01-05", "2027-01-01", "")), 403, "ERR_PLAN_FORBIDDEN");
    }

    @Test
    void deleteReturns204AndRemovesItems() throws Exception {
        Member alice = member("alice");
        long placeId = place(true);
        long planId = createdPlanId(create(alice, plan("bye", "2027-01-01", "2027-01-02",
                day(1, placeId) + "," + day(2, placeId))));
        long other = createdPlanId(create(alice, plan("stay", "2027-01-01", "2027-01-01", day(1, placeId))));

        mockMvc.perform(auth(delete(PLANS + "/" + planId), alice)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from trip_plan where plan_id = ?", Integer.class, planId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from trip_item where plan_id = ?", Integer.class, planId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from trip_item where plan_id = ?", Integer.class, other)).isOne();
        expectError(mockMvc.perform(auth(delete(PLANS + "/" + planId), alice)), 404, "ERR_PLAN_NOT_FOUND");
        expectError(mockMvc.perform(auth(get(PLANS + "/" + planId), alice)), 404, "ERR_PLAN_NOT_FOUND");
    }

    @Test
    void addItemAppendsToTheEndOfTheDay() throws Exception {
        Member alice = member("alice");
        long p1 = place(true);
        long p2 = place(true, "Jagalchi", new BigDecimal("35.0966"), new BigDecimal("129.0306"));
        long planId = createdPlanId(create(alice, plan("x", "2027-01-01", "2027-01-03", day(1, p1, p1))));

        String body = addItem(alice, planId, "{\"dayNo\":1,\"placeId\":" + p2 + ",\"memo\":\" lunch \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.dayNo").value(1))
                .andExpect(jsonPath("$.seq").value(3))
                .andExpect(jsonPath("$.placeId").value(p2))
                .andExpect(jsonPath("$.memo").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        long itemId = ((Number) JsonPath.read(body, "$.itemId")).longValue();
        assertThat(jdbc.queryForMap("select plan_id, day_no, seq, place_id, memo from trip_item where item_id = ?", itemId))
                .isEqualTo(Map.of("plan_id", planId, "day_no", 1, "seq", 3, "place_id", p2, "memo", "lunch"));

        addItem(alice, planId, "{\"dayNo\":3,\"placeId\":" + p1 + "}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.dayNo").value(3))
                .andExpect(jsonPath("$.seq").value(1));
        mockMvc.perform(auth(get(PLANS + "/" + planId), alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days.length()").value(2))
                .andExpect(jsonPath("$.days[0].items[2].title").value("Jagalchi"))
                .andExpect(jsonPath("$.days[0].items[2].memo").value("lunch"))
                .andExpect(jsonPath("$.days[1].dayNo").value(3));
    }

    @Test
    void addItemRejectsInvalidRequests() throws Exception {
        Member alice = member("alice");
        long placeId = place(true);
        long hidden = place(false);
        long missing = SEQ.incrementAndGet() + 1_000_000;
        long planId = createdPlanId(create(alice, plan("x", "2027-01-01", "2027-01-03", day(2, repeat(placeId, 20)))));
        int itemsBefore = itemCount(planId);

        for (String body : new String[] {
                "{\"dayNo\":0,\"placeId\":" + placeId + "}",
                "{\"dayNo\":4,\"placeId\":" + placeId + "}",
                "{\"dayNo\":2,\"placeId\":" + placeId + "}",
                "{\"dayNo\":1,\"placeId\":" + missing + "}",
                "{\"dayNo\":1,\"placeId\":" + hidden + "}"}) {
            expectError(addItem(alice, planId, body), 400, "ERR_INVALID_PLAN");
        }
        for (String body : new String[] {
                "{\"placeId\":" + placeId + "}",
                "{\"dayNo\":1}",
                "{\"dayNo\":1.5,\"placeId\":" + placeId + "}",
                "{\"dayNo\":1,\"placeId\":" + placeId + ",\"memo\":\"" + "m".repeat(201) + "\"}",
                "{\"dayNo\":1,\"placeId\":" + placeId + ",\"memo\":\"a\\u0000b\"}",
                "{\"dayNo\":1,\"placeId\":" + placeId + ",\"memo\":\"a\\ud800\"}",
                "{\"dayNo\":1,\"placeId\":" + placeId + ",\"memo\":\"\\udc00b\"}",
                "{\"dayNo\":1,\"placeId\":" + placeId + ",\"memo\":1}",
                "{\"dayNo\":\"1\",\"placeId\":" + placeId + "}",
                "{\"dayNo\":1,\"placeId\":\"" + placeId + "\"}",
                "{\"dayNo\":99999999999,\"placeId\":" + placeId + "}",
                "{\"dayNo\":1,\"placeId\":99999999999999999999}",
                "{not json"}) {
            expectError(addItem(alice, planId, body), 400, "ERR_INVALID_INPUT");
        }
        String valid = "{\"dayNo\":1,\"placeId\":" + placeId + "}";
        expectError(addItem(member("bob"), planId, valid), 403, "ERR_PLAN_FORBIDDEN");
        expectError(addItem(alice, planId + 1_000_000, valid), 404, "ERR_PLAN_NOT_FOUND");
        assertThat(itemCount(planId)).isEqualTo(itemsBefore);

        // 19개 찬 일차에 20번째는 허용 경계다.
        long almostFull = createdPlanId(create(alice, plan("y", "2027-01-01", "2027-01-01", day(1, repeat(placeId, 19)))));
        addItem(alice, almostFull, "{\"dayNo\":1,\"placeId\":" + placeId + "}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.seq").value(20));
        expectError(addItem(alice, almostFull, "{\"dayNo\":1,\"placeId\":" + placeId + "}"), 400, "ERR_INVALID_PLAN");
    }

    @Test
    void concurrentAddsToTheSameDayGetDistinctSequentialSeq() throws Exception {
        int threads = 16;
        for (int round = 0; round < 5; round++) {
            Member alice = member("alice");
            long placeId = place(true);
            long planId = createdPlanId(create(alice, plan("x", "2027-01-01", "2027-01-02", "")));

            List<Integer> statuses = race(threads,
                    i -> addItem(alice, planId, "{\"dayNo\":1,\"placeId\":" + placeId + "}"));

            assertThat(statuses).as("round %d", round).containsOnly(201);
            assertThat(jdbc.queryForList("select seq from trip_item where plan_id = ? and day_no = 1 order by seq",
                    Integer.class, planId)).as("round %d", round)
                    .containsExactlyElementsOf(IntStream.rangeClosed(1, threads).boxed().toList());
        }
    }

    @Test
    void concurrentAddsAndFullUpdateNeverFail() throws Exception {
        for (int round = 0; round < 10; round++) {
            Member alice = member("alice");
            long placeId = place(true);
            long planId = createdPlanId(create(alice, plan("x", "2027-01-01", "2027-01-02", day(1, placeId, placeId))));

            List<Integer> statuses = race(6, i -> i == 0
                    ? update(alice, planId, plan("y", "2027-01-01", "2027-01-02",
                            day(1, placeId) + "," + day(2, placeId)))
                    : addItem(alice, planId, "{\"dayNo\":" + (i % 2 + 1) + ",\"placeId\":" + placeId + "}"));

            assertThat(statuses.get(0)).as("round %d update", round).isEqualTo(200);
            assertThat(statuses.subList(1, 6)).as("round %d adds", round).containsOnly(201);
            for (int dayNo = 1; dayNo <= 2; dayNo++) {
                List<Integer> seqs = jdbc.queryForList(
                        "select seq from trip_item where plan_id = ? and day_no = ? order by seq", Integer.class,
                        planId, dayNo);
                assertThat(seqs).as("round %d day %d", round, dayNo)
                        .containsExactlyElementsOf(IntStream.rangeClosed(1, seqs.size()).boxed().toList());
            }
        }
    }

    @Test
    void integrityViolationsAfterPreCheckRollBackWholeChange() {
        // 사전 확인 뒤 관광지가 사라지는 경쟁을 사전 확인 우회로 재현한다.
        // initializeBean 이 @Transactional 프록시를 씌운다 — 롤백은 서비스 메서드 자신의 트랜잭션이 책임진다.
        TripService service = (TripService) context.getAutowireCapableBeanFactory()
                .initializeBean(new TripService(skippingPreCheck(tripRepository, false)), "preCheckSkippingTripService");
        Member alice = member("alice");
        long placeId = place(true);
        long missing = SEQ.incrementAndGet() + 1_000_000;
        LocalDate day1 = LocalDate.of(2027, 1, 1);

        assertThatThrownBy(() -> service.create(alice.id(), input("new", day1, placeId, missing)))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.ERR_INVALID_PLAN));
        assertThat(jdbc.queryForObject("select count(*) from trip_plan where member_id = ?", Integer.class, alice.id()))
                .isZero();

        long planId = service.create(alice.id(), input("keep", day1, placeId)).planId();
        Snapshot before = snapshot(planId);
        // 일정 갱신 · 항목 삭제 뒤 재삽입이 실패한다 — 트랜잭션이 없으면 앞의 두 쓰기가 남는다.
        assertThatThrownBy(() -> service.update(planId, alice.id(), input("changed", day1, missing)))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.ERR_INVALID_PLAN));
        assertThat(snapshot(planId)).isEqualTo(before);

        assertThatThrownBy(() -> service.addItem(planId, alice.id(), 1, missing, null))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.ERR_INVALID_PLAN));
        assertThat(snapshot(planId)).isEqualTo(before);

        // 없는 회원 (member FK) 은 401.
        assertThatThrownBy(() -> service.create(Long.MAX_VALUE, input("ghost", day1, placeId)))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.ERR_UNAUTHORIZED));

        // 그 밖의 무결성 위반 (seq UNIQUE) 은 바꾸지 않고 그대로 올린다.
        TripService seqBroken = (TripService) context.getAutowireCapableBeanFactory()
                .initializeBean(new TripService(skippingPreCheck(tripRepository, true)), "seqBrokenTripService");
        assertThatThrownBy(() -> seqBroken.addItem(planId, alice.id(), 1, placeId, null))
                .isInstanceOf(DuplicateKeyException.class);
        assertThat(snapshot(planId)).isEqualTo(before);
    }

    // isolation 속성은 세션 기본값을 바꿔 PgBouncer 로 샌다 (D-015). 트랜잭션 범위의 SET TRANSACTION 만 쓴다.
    @Test
    void getReadsAtRepeatableReadWithoutChangingSessionDefault() {
        Member alice = member("alice");
        long planId = context.getBean(TripService.class).create(alice.id(), input("snap", LocalDate.of(2027, 1, 1), place(true))).planId();
        List<String> seen = new ArrayList<>();
        TripRepository spy = (TripRepository) Proxy.newProxyInstance(TripRepository.class.getClassLoader(),
                new Class<?>[] {TripRepository.class}, (proxy, method, args) -> {
                    if (method.getName().equals("findItemsByPlanId")) {
                        seen.add(jdbc.queryForObject("show transaction_isolation", String.class));
                        seen.add(jdbc.queryForObject("show transaction_read_only", String.class));
                        // 세션 SET 이 있었다면 트랜잭션 도중 이 값이 repeatable read 다 (반납 시 복원되므로 사후 확인은 무의미).
                        seen.add(jdbc.queryForObject("show default_transaction_isolation", String.class));
                    }
                    try {
                        return method.invoke(tripRepository, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        TripService service = (TripService) context.getAutowireCapableBeanFactory()
                .initializeBean(new TripService(spy), "isolationSpyTripService");

        service.get(planId, alice.id());

        // read_only 는 off 다. readOnly 로 두면 복제본으로 라우팅돼 편집 화면이 옛 내용을 받는다.
        assertThat(seen).containsExactly("repeatable read", "off", "read committed");
    }

    private static PlanInput input(String title, LocalDate day, long... placeIds) {
        return new PlanInput(title, day, day, List.of(new PlanInput.Day(1,
                LongStream.of(placeIds).mapToObj(id -> new PlanInput.Item(id, null)).toList())));
    }

    // 관광지 사전 확인을 항상 통과시킨다. breakSeq 면 nextSeq 를 1 로 고정해 UNIQUE 위반을 만든다.
    private static TripRepository skippingPreCheck(TripRepository target, boolean breakSeq) {
        return (TripRepository) Proxy.newProxyInstance(TripRepository.class.getClassLoader(),
                new Class<?>[] {TripRepository.class}, (proxy, method, args) -> {
                    if (method.getName().equals("countUsablePlaces")) {
                        return ((Collection<?>) args[1]).size();
                    }
                    if (breakSeq && method.getName().equals("nextSeq")) {
                        return 1;
                    }
                    try {
                        return method.invoke(target, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    private record Snapshot(Map<String, Object> plan, List<Map<String, Object>> items) {
    }

    private Snapshot snapshot(long planId) {
        return new Snapshot(
                jdbc.queryForMap("select title, start_date::text, end_date::text, updated_at::text "
                        + "from trip_plan where plan_id = ?", planId),
                jdbc.queryForList("select item_id, day_no, seq, place_id, memo from trip_item where plan_id = ? "
                        + "order by item_id", planId));
    }

    private int itemCount(long planId) {
        return jdbc.queryForObject("select count(*) from trip_item where plan_id = ?", Integer.class, planId);
    }

    private void assertNoPlans(Member member) {
        assertThat(jdbc.queryForObject("select count(*) from trip_plan where member_id = ?", Integer.class, member.id()))
                .isZero();
    }

    private interface Request {
        ResultActions perform(int index) throws Exception;
    }

    private static List<Integer> race(int threads, Request request) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                results.add(pool.submit(() -> {
                    start.await();
                    return request.perform(index).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get(30, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private record Member(long id, String token) {
    }

    private Member member(String nickname) {
        Long id = jdbc.queryForObject(
                "insert into member (email, password_hash, nickname) values (?, 'x', ?) returning member_id",
                Long.class, "trip" + SEQ.incrementAndGet() + "@example.com", nickname);
        return new Member(id, token(id));
    }

    private String token(long memberId) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(String.valueOf(memberId)).claim("role", "USER").issuedAt(now).expiresAt(now.plusSeconds(1800)).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    private long place(boolean visible) {
        return place(visible, "place", null, null);
    }

    private long place(boolean visible, String title, BigDecimal lat, BigDecimal lng) {
        long placeId = SEQ.incrementAndGet();
        jdbc.update("insert into place (place_id, content_type_id, title, area_code, lat, lng, is_visible, "
                + "source_modified_at) values (?, 12, ?, 1, ?, ?, ?, now())", placeId, title, lat, lng, visible);
        return placeId;
    }

    private static long[] repeat(long placeId, int times) {
        return LongStream.generate(() -> placeId).limit(times).toArray();
    }

    private static String day(int dayNo, long... placeIds) {
        return "{\"dayNo\":" + dayNo + ",\"items\":["
                + LongStream.of(placeIds).mapToObj(id -> "{\"placeId\":" + id + "}").collect(Collectors.joining(","))
                + "]}";
    }

    // title 은 JSON 문자열 안에 그대로 들어간다 (이스케이프는 호출자가 한다).
    private static String plan(String title, String startDate, String endDate, String days) {
        return "{\"title\":\"" + title + "\",\"startDate\":\"" + startDate + "\",\"endDate\":\"" + endDate
                + "\",\"days\":[" + days + "]}";
    }

    private ResultActions create(Member member, String body) throws Exception {
        return mockMvc.perform(auth(json(post(PLANS), body), member));
    }

    private ResultActions update(Member member, long planId, String body) throws Exception {
        return mockMvc.perform(auth(json(put(PLANS + "/" + planId), body), member));
    }

    private ResultActions addItem(Member member, long planId, String body) throws Exception {
        return mockMvc.perform(auth(json(post(PLANS + "/" + planId + "/items"), body), member));
    }

    private static long createdPlanId(ResultActions result) throws Exception {
        String body = result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.planId")).longValue();
    }

    private static MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder, Member member) {
        return builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + member.token());
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static void expectError(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code));
    }
}
