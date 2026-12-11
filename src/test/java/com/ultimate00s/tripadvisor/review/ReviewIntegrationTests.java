package com.ultimate00s.tripadvisor.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ultimate00s.tripadvisor.common.error.BusinessException;
import com.ultimate00s.tripadvisor.common.error.ErrorCode;
import com.ultimate00s.tripadvisor.review.application.ReviewService;
import com.ultimate00s.tripadvisor.review.domain.ReviewRepository;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** F04 인수 조건 (명세 1-5 · 4-5) 을 실제 PostgreSQL · 보안 필터 체인으로 검증한다. 테스트 값은 실제 비밀이 아니다. */
@SpringBootTest(properties = {
        "JWT_SECRET=" + ReviewIntegrationTests.SECRET,
        "DATA_GO_KR_SERVICE_KEY=test-only-service-key",
        "app.place-sync.cron=-"})
@Testcontainers
class ReviewIntegrationTests {

    static final String SECRET = "test-only-jwt-secret-0123456789abcdef";
    static final AtomicLong SEQ = new AtomicLong();
    static final String EMOJI = "\uD83D\uDE00";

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
    ReviewRepository reviewRepository;


    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    void createReturns201AndUpdatesPlaceStats() throws Exception {
        long placeId = place(true);
        Member alice = member("alice");

        String body = create(alice, placeId, "{\"rating\":4,\"content\":\"  great beach  \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.placeId").value(placeId))
                .andExpect(jsonPath("$.memberId").value(alice.id()))
                .andExpect(jsonPath("$.nickname").value("alice"))
                .andExpect(jsonPath("$.rating").value(4))
                .andExpect(jsonPath("$.content").value("great beach"))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.updatedAt").exists())
                .andReturn().getResponse().getContentAsString();
        long reviewId = ((Number) JsonPath.read(body, "$.reviewId")).longValue();
        assertThat(jdbc.queryForObject("select content from review where review_id = ?", String.class, reviewId))
                .isEqualTo("great beach");
        create(member("bob"), placeId, "{\"rating\":2,\"content\":\"meh\"}")
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
        create(member("carol"), placeId, "{\"rating\":5,\"content\":\"wow\"}").andExpect(status().isCreated());

        assertStats(placeId, 3, 11);
    }

    @Test
    void createRequiresAuthentication() throws Exception {
        long placeId = place(true);
        expectError(mockMvc.perform(json(post("/api/v1/places/" + placeId + "/reviews"), "{\"rating\":4,\"content\":\"x\"}")),
                401, "ERR_UNAUTHORIZED");
        // 서명 · 만료는 유효하지만 member 행이 없는 토큰 (sub 는 디코더 검증을 통과하는 18자리 이내)
        long ghostId = 999_999_999_999L;
        Member ghost = new Member(ghostId, token(ghostId));
        expectError(create(ghost, placeId, "{\"rating\":4,\"content\":\"x\"}"), 401, "ERR_UNAUTHORIZED");
        assertStats(placeId, 0, 0);
    }

    @Test
    void invalidRatingOrContentReturns400() throws Exception {
        long placeId = place(true);
        Member alice = member("alice");
        String[] bodies = {
                "{\"rating\":0,\"content\":\"x\"}",
                "{\"rating\":6,\"content\":\"x\"}",
                "{\"rating\":3.5,\"content\":\"x\"}",
                "{\"content\":\"x\"}",
                "{\"rating\":3,\"content\":\"   \"}",
                "{\"rating\":3}",
                "{\"rating\":3,\"content\":\"" + "a".repeat(1001) + "\"}",
                "{\"rating\":3,\"content\":\"" + EMOJI.repeat(1001) + "\"}",
                "{\"rating\":3,\"content\":\"a\\u0000b\"}",
                "{\"rating\":3,\"content\":\"a\\ud800b\"}",
                "{\"rating\":3,\"content\":\"a\\udc00b\"}",
                "{\"rating\":3,\"content\":\"a\\ude00\\ud83d\"}",
                "{\"rating\":\"3\",\"content\":\"x\"}",
                "{\"rating\":true,\"content\":\"x\"}",
                "{\"rating\":3,\"content\":123}",
                "{\"rating\":3,\"content\":true}",
                "{not json",
        };
        for (String body : bodies) {
            expectError(create(alice, placeId, body), 400, "ERR_INVALID_INPUT");
        }
        // 경계값 1000자는 앞뒤 공백이 있어도 통과한다 (strip 이 검증보다 먼저).
        create(alice, placeId, "{\"rating\":5,\"content\":\"  " + "a".repeat(1000) + "  \"}").andExpect(status().isCreated());
        // 길이는 코드 포인트 기준이라 이모지 (UTF-16 2단위) 1000개도 통과하고 DB 에도 들어간다.
        long emojiPlace = place(true);
        long emojiReview = createdId(create(alice, emojiPlace, "{\"rating\":4,\"content\":\"" + EMOJI.repeat(1000) + "\"}"));
        assertThat(jdbc.queryForObject("select char_length(content) from review where review_id = ?", Integer.class, emojiReview))
                .isEqualTo(1000);
        assertStats(placeId, 1, 5);
    }

    @Test
    void duplicateReviewReturns409AndKeepsStats() throws Exception {
        long placeId = place(true);
        Member alice = member("alice");
        create(alice, placeId, "{\"rating\":3,\"content\":\"first\"}").andExpect(status().isCreated());

        expectError(create(alice, placeId, "{\"rating\":5,\"content\":\"second\"}"), 409, "ERR_REVIEW_DUPLICATED");
        assertStats(placeId, 1, 3);
    }

    @Test
    void missingOrHiddenPlaceReturns404() throws Exception {
        Member alice = member("alice");
        long hidden = place(false);
        long missing = SEQ.incrementAndGet() + 1_000_000;
        for (long placeId : new long[] {hidden, missing}) {
            expectError(create(alice, placeId, "{\"rating\":3,\"content\":\"x\"}"), 404, "ERR_PLACE_NOT_FOUND");
            expectError(mockMvc.perform(get("/api/v1/places/" + placeId + "/reviews")), 404, "ERR_PLACE_NOT_FOUND");
        }
        assertStats(hidden, 0, 0);
        assertThat(jdbc.queryForObject("select count(*) from review where place_id = ?", Integer.class, hidden)).isZero();
    }

    @Test
    void listIsPublicNewestFirstAndPaged() throws Exception {
        long placeId = place(true);
        for (String name : new String[] {"first", "second", "third"}) {
            create(member(name), placeId, "{\"rating\":3,\"content\":\"by " + name + "\"}").andExpect(status().isCreated());
        }

        mockMvc.perform(get("/api/v1/places/" + placeId + "/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalCount").value(3))
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].nickname").value("third"))
                .andExpect(jsonPath("$.items[1].nickname").value("second"))
                .andExpect(jsonPath("$.items[2].nickname").value("first"))
                .andExpect(jsonPath("$.items[0].content").value("by third"));

        mockMvc.perform(get("/api/v1/places/" + placeId + "/reviews").param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalCount").value(3))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].nickname").value("first"));

        mockMvc.perform(get("/api/v1/places/" + place(true) + "/reviews"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalCount").value(0));
    }

    @Test
    void invalidPagingOrPathReturns400() throws Exception {
        long placeId = place(true);
        String[][] params = {{"size", "51"}, {"size", "0"}, {"page", "-1"}, {"page", "x"}};
        for (String[] p : params) {
            expectError(mockMvc.perform(get("/api/v1/places/" + placeId + "/reviews").param(p[0], p[1])),
                    400, "ERR_INVALID_INPUT");
        }
        expectError(mockMvc.perform(get("/api/v1/places/abc/reviews")), 400, "ERR_INVALID_INPUT");
    }

    @Test
    void updateChangesFieldsAndAdjustsRatingSumByDifference() throws Exception {
        long placeId = place(true);
        Member alice = member("alice");
        create(member("bob"), placeId, "{\"rating\":1,\"content\":\"bob\"}").andExpect(status().isCreated());
        long reviewId = createdId(create(alice, placeId, "{\"rating\":2,\"content\":\"before\"}"));
        String createdAt = jdbc.queryForObject("select created_at::text from review where review_id = ?", String.class, reviewId);

        update(alice, reviewId, "{\"rating\":5}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewId").value(reviewId))
                .andExpect(jsonPath("$.rating").value(5))
                .andExpect(jsonPath("$.content").value("before"));
        assertStats(placeId, 2, 6);

        update(alice, reviewId, "{\"content\":\" after \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rating").value(5))
                .andExpect(jsonPath("$.content").value("after"));
        assertStats(placeId, 2, 6);

        update(alice, reviewId, "{\"rating\":5}").andExpect(status().isOk()).andExpect(jsonPath("$.rating").value(5));
        assertStats(placeId, 2, 6);

        update(alice, reviewId, "{\"rating\":3,\"content\":\"both\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rating").value(3))
                .andExpect(jsonPath("$.content").value("both"));
        assertStats(placeId, 2, 4);

        assertThat(jdbc.queryForObject("select updated_at > created_at from review where review_id = ?", Boolean.class, reviewId))
                .isTrue();
        assertThat(jdbc.queryForObject("select created_at::text from review where review_id = ?", String.class, reviewId))
                .isEqualTo(createdAt);
    }

    @Test
    void invalidUpdateReturns400() throws Exception {
        long placeId = place(true);
        Member alice = member("alice");
        long reviewId = createdId(create(alice, placeId, "{\"rating\":2,\"content\":\"x\"}"));
        for (String body : new String[] {"{}", "{\"rating\":null,\"content\":null}", "{\"rating\":0}",
                "{\"rating\":6}", "{\"content\":\"  \"}", "{\"content\":\"" + "a".repeat(1001) + "\"}",
                "{\"content\":\"" + EMOJI.repeat(1001) + "\"}", "{\"content\":\"a\\u0000b\"}",
                "{\"content\":\"a\\ud800\"}", "{\"content\":\"\\udc00b\"}", "{\"rating\":\"3\"}", "{\"content\":1}",
                "{\"content\":false}"}) {
            expectError(update(alice, reviewId, body), 400, "ERR_INVALID_INPUT");
        }
        assertStats(placeId, 1, 2);
        update(alice, reviewId, "{\"content\":\"" + EMOJI.repeat(1000) + "\"}").andExpect(status().isOk());
    }

    @Test
    void updateOrDeleteOfOthersReviewReturns403AndMissingReturns404() throws Exception {
        long placeId = place(true);
        Member alice = member("alice");
        Member bob = member("bob");
        long reviewId = createdId(create(alice, placeId, "{\"rating\":2,\"content\":\"x\"}"));

        expectError(update(bob, reviewId, "{\"rating\":5}"), 403, "ERR_REVIEW_FORBIDDEN");
        expectError(mockMvc.perform(auth(delete("/api/v1/reviews/" + reviewId), bob)), 403, "ERR_REVIEW_FORBIDDEN");
        assertStats(placeId, 1, 2);

        long missing = reviewId + 1_000_000;
        expectError(update(alice, missing, "{\"rating\":5}"), 404, "ERR_REVIEW_NOT_FOUND");
        expectError(mockMvc.perform(auth(delete("/api/v1/reviews/" + missing), alice)), 404, "ERR_REVIEW_NOT_FOUND");
        expectError(mockMvc.perform(json(patch("/api/v1/reviews/" + reviewId), "{\"rating\":5}")), 401, "ERR_UNAUTHORIZED");
        expectError(mockMvc.perform(delete("/api/v1/reviews/" + reviewId)), 401, "ERR_UNAUTHORIZED");
    }

    @Test
    void deleteReturns204AndDecreasesStats() throws Exception {
        long placeId = place(true);
        Member alice = member("alice");
        create(member("bob"), placeId, "{\"rating\":1,\"content\":\"bob\"}").andExpect(status().isCreated());
        long reviewId = createdId(create(alice, placeId, "{\"rating\":4,\"content\":\"x\"}"));
        assertStats(placeId, 2, 5);

        mockMvc.perform(auth(delete("/api/v1/reviews/" + reviewId), alice)).andExpect(status().isNoContent());
        assertStats(placeId, 1, 1);
        expectError(mockMvc.perform(auth(delete("/api/v1/reviews/" + reviewId), alice)), 404, "ERR_REVIEW_NOT_FOUND");

        // 삭제 뒤에는 같은 관광지에 다시 쓸 수 있다.
        create(alice, placeId, "{\"rating\":3,\"content\":\"again\"}").andExpect(status().isCreated());
        assertStats(placeId, 2, 4);
    }

    @Test
    void reviewOnHiddenPlaceCanStillBeUpdatedAndDeleted() throws Exception {
        long placeId = place(true);
        Member alice = member("alice");
        long reviewId = createdId(create(alice, placeId, "{\"rating\":2,\"content\":\"x\"}"));
        jdbc.update("update place set is_visible = false where place_id = ?", placeId);

        update(alice, reviewId, "{\"rating\":4}").andExpect(status().isOk());
        assertStats(placeId, 1, 4);
        mockMvc.perform(auth(delete("/api/v1/reviews/" + reviewId), alice)).andExpect(status().isNoContent());
        assertStats(placeId, 0, 0);
    }

    @Test
    void concurrentCreatesByDifferentMembersKeepStatsExact() throws Exception {
        int threads = 16;
        long placeId = place(true);
        List<Member> members = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            members.add(member("m" + i));
        }
        List<Integer> statuses = race(threads,
                i -> create(members.get(i), placeId, "{\"rating\":" + (i % 5 + 1) + ",\"content\":\"x\"}"));

        assertThat(statuses).containsOnly(201);
        int ratingSum = 0;
        for (int i = 0; i < threads; i++) {
            ratingSum += i % 5 + 1;
        }
        assertStats(placeId, threads, ratingSum);
    }

    @Test
    void concurrentDuplicateCreatesBySameMemberSucceedOnce() throws Exception {
        // 경쟁은 타이밍에 달려 있어 여러 번 반복해 겹칠 확률을 높인다.
        for (int round = 0; round < 10; round++) {
            long placeId = place(true);
            Member alice = member("alice");
            List<Integer> statuses = race(2, i -> create(alice, placeId, "{\"rating\":" + (i + 2) + ",\"content\":\"x\"}"));

            assertThat(statuses).as("round %d", round).containsExactlyInAnyOrder(201, 409);
            int rating = jdbc.queryForObject("select rating from review where place_id = ?", Integer.class, placeId);
            assertStats(placeId, 1, rating);
        }
    }

    @Test
    void concurrentUpdatesAndDeleteKeepStatsConsistent() throws Exception {
        for (int round = 0; round < 10; round++) {
            long placeId = place(true);
            Member alice = member("alice");
            long reviewId = createdId(create(alice, placeId, "{\"rating\":1,\"content\":\"x\"}"));
            List<Integer> statuses = race(4, i -> i == 3
                    ? mockMvc.perform(auth(delete("/api/v1/reviews/" + reviewId), alice))
                    : update(alice, reviewId, "{\"rating\":" + (i + 2) + "}"));

            assertThat(statuses.get(3)).as("round %d delete", round).isEqualTo(204);
            assertThat(statuses.subList(0, 3)).as("round %d updates", round).allMatch(st -> st == 200 || st == 404);

            Integer actualSum = jdbc.queryForObject(
                    "select coalesce(sum(rating), 0)::int from review where place_id = ?", Integer.class, placeId);
            Integer actualCount = jdbc.queryForObject(
                    "select count(*)::int from review where place_id = ?", Integer.class, placeId);
            assertStats(placeId, actualCount, actualSum);
        }
    }

    @Test
    void concurrentDeleteAndRecreateBySameMemberNeverFails() throws Exception {
        // 삭제 (review → place 잠금) 와 재작성의 잠금 순서가 다르면 교착으로 한쪽이 500 이 된다.
        for (int round = 0; round < 20; round++) {
            long placeId = place(true);
            Member alice = member("alice");
            long reviewId = createdId(create(alice, placeId, "{\"rating\":1,\"content\":\"old\"}"));
            List<Integer> statuses = race(2, i -> i == 0
                    ? mockMvc.perform(auth(delete("/api/v1/reviews/" + reviewId), alice))
                    : create(alice, placeId, "{\"rating\":4,\"content\":\"new\"}"));

            assertThat(statuses.get(0)).as("round %d delete", round).isEqualTo(204);
            assertThat(statuses.get(1)).as("round %d create", round).isIn(201, 409);
            Integer actualSum = jdbc.queryForObject(
                    "select coalesce(sum(rating), 0)::int from review where place_id = ?", Integer.class, placeId);
            Integer actualCount = jdbc.queryForObject(
                    "select count(*)::int from review where place_id = ?", Integer.class, placeId);
            assertStats(placeId, actualCount, actualSum);
        }
    }

    @Test
    void integrityViolationsAfterPreCheckAreMappedOrRethrown() {
        // 사전 확인과 insert 사이에 관광지가 사라지거나 비공개 전환되는 경쟁을 사전 확인 우회로 재현한다.
        // initializeBean 이 @Transactional 프록시를 씌운다 — 롤백은 create 자신의 트랜잭션이 책임진다.
        ReviewService service = (ReviewService) context.getAutowireCapableBeanFactory()
                .initializeBean(new ReviewService(skippingPreCheck(reviewRepository)), "preCheckSkippingReviewService");
        Member alice = member("alice");

        long missing = SEQ.incrementAndGet() + 1_000_000;
        assertThatThrownBy(() -> service.create(missing, alice.id(), 3, "x"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.ERR_PLACE_NOT_FOUND));

        long hidden = place(false);
        assertThatThrownBy(() -> service.create(hidden, alice.id(), 3, "x"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.ERR_PLACE_NOT_FOUND));
        assertThat(jdbc.queryForObject("select count(*) from review where place_id = ?", Integer.class, hidden)).isZero();
        assertStats(hidden, 0, 0);

        // 없는 회원 (member FK) 은 401.
        long placeId = place(true);
        assertThatThrownBy(() -> service.create(placeId, Long.MAX_VALUE, 3, "x"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.ERR_UNAUTHORIZED));
        // 그 밖의 무결성 위반 (rating CHECK) 은 바꾸지 않고 그대로 올린다.
        assertThatThrownBy(() -> service.create(placeId, alice.id(), 6, "x"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertStats(placeId, 0, 0);
    }

    private static ReviewRepository skippingPreCheck(ReviewRepository target) {
        return (ReviewRepository) Proxy.newProxyInstance(ReviewRepository.class.getClassLoader(),
                new Class<?>[] {ReviewRepository.class}, (proxy, method, args) -> {
                    if (method.getName().equals("existsVisiblePlace")) {
                        return true;
                    }
                    try {
                        return method.invoke(target, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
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
                Long.class, "review" + SEQ.incrementAndGet() + "@example.com", nickname);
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
        long placeId = SEQ.incrementAndGet();
        jdbc.update("insert into place (place_id, content_type_id, title, area_code, is_visible, source_modified_at) "
                + "values (?, 12, 'place', 1, ?, now())", placeId, visible);
        return placeId;
    }

    private void assertStats(long placeId, int reviewCount, int ratingSum) {
        assertThat(jdbc.queryForObject("select review_count from place where place_id = ?", Integer.class, placeId))
                .as("review_count").isEqualTo(reviewCount);
        assertThat(jdbc.queryForObject("select rating_sum from place where place_id = ?", Integer.class, placeId))
                .as("rating_sum").isEqualTo(ratingSum);
    }

    private ResultActions create(Member member, long placeId, String body) throws Exception {
        return mockMvc.perform(auth(json(post("/api/v1/places/" + placeId + "/reviews"), body), member));
    }

    private ResultActions update(Member member, long reviewId, String body) throws Exception {
        return mockMvc.perform(auth(json(patch("/api/v1/reviews/" + reviewId), body), member));
    }

    private static long createdId(ResultActions result) throws Exception {
        String body = result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.reviewId")).longValue();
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
