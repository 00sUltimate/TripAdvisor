package com.ultimate00s.tripadvisor.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ultimate00s.tripadvisor.member.application.AdminBootstrap;
import com.ultimate00s.tripadvisor.member.application.AdminProperties;
import com.ultimate00s.tripadvisor.member.application.MemberService;
import com.ultimate00s.tripadvisor.member.domain.MemberRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** F01 인수 조건 (명세 1-3) 을 실제 PostgreSQL · 보안 필터 체인으로 검증한다. 테스트 값은 실제 비밀이 아니다. */
@SpringBootTest(properties = {
        "JWT_SECRET=" + AuthIntegrationTests.SECRET,
        "ADMIN_EMAIL=" + AuthIntegrationTests.ADMIN_EMAIL,
        "ADMIN_PASSWORD=" + AuthIntegrationTests.ADMIN_PASSWORD,
        "DATA_GO_KR_SERVICE_KEY=test-only-service-key",
        "app.place-sync.cron=-"})
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
class AuthIntegrationTests {

    static final String SECRET = "test-only-jwt-secret-0123456789abcdef";
    static final String ADMIN_EMAIL = " Admin@Example.com ";
    static final String ADMIN_PASSWORD = "admin-password-1";
    static final String PASSWORD = "password-123";
    static final AtomicInteger SEQ = new AtomicInteger();
    // JSON 이스케이프 그대로 본문에 넣는다: NUL, 짝 없는 high · low surrogate.
    static final List<String> MALFORMED_TEXT = List.of("\\u0000", "\\ud800", "\\udc00");

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    WebApplicationContext context;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    JwtDecoder jwtDecoder;

    @Autowired
    JwtEncoder jwtEncoder;

    @Autowired
    AdminBootstrap adminBootstrap;

    @Autowired
    MemberService memberService;

    @Autowired
    MemberRepository memberRepository;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(SecurityMockMvcConfigurers.springSecurity())
                .build();
    }

    @Test
    void signupReturns201WithLowercasedEmailAndStoresBcryptHashOnly() throws Exception {
        String local = "Traveler" + SEQ.incrementAndGet();
        mockMvc.perform(json(post("/api/v1/members"),
                        "{\"email\":\"  " + local + "@Example.COM \",\"password\":\"" + PASSWORD + "\",\"nickname\":\"traveler\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.memberId").isNumber())
                .andExpect(jsonPath("$.email").value(local.toLowerCase() + "@example.com"))
                .andExpect(jsonPath("$.nickname").value("traveler"));

        String hash = jdbc.queryForObject("select password_hash from member where email = ?", String.class,
                local.toLowerCase() + "@example.com");
        assertThat(hash).startsWith("$2").doesNotContain(PASSWORD);
    }

    @Test
    void duplicateEmailIgnoringCaseReturns409() throws Exception {
        String email = signup();
        expectError(mockMvc.perform(json(post("/api/v1/members"),
                "{\"email\":\"" + email.toUpperCase() + "\",\"password\":\"" + PASSWORD + "\",\"nickname\":\"x\"}")),
                409, "ERR_EMAIL_DUPLICATED");
    }

    @Test
    void invalidSignupInputReturns400() throws Exception {
        List<String> bodies = new ArrayList<>(List.of(
                "{\"email\":\"not-an-email\",\"password\":\"" + PASSWORD + "\",\"nickname\":\"n\"}",
                "{\"email\":\"a@example.com\",\"password\":\"short\",\"nickname\":\"n\"}",
                "{\"email\":\"a@example.com\",\"password\":\"" + "p".repeat(65) + "\",\"nickname\":\"n\"}",
                "{\"email\":\"a@example.com\",\"password\":\"" + PASSWORD + "\",\"nickname\":\"   \"}",
                "{\"email\":\"a@example.com\",\"password\":\"" + PASSWORD + "\",\"nickname\":\"" + "n".repeat(31) + "\"}",
                "{\"email\":\"a@example.com\",\"password\":\"" + "가".repeat(30) + "\",\"nickname\":\"n\"}",
                "{\"email\":\"a@example.com\",\"password\":\"" + "가".repeat(25) + "\",\"nickname\":\"n\"}",
                "{\"email\":\"a@example.com\",\"password\":\"" + "😀".repeat(4) + "\",\"nickname\":\"n\"}",
                "{\"email\":\"a@example.com\",\"password\":\"" + PASSWORD + "\",\"nickname\":\"" + "😀".repeat(31) + "\"}",
                "{not json",
                // 문자열 필드에 숫자 · 불리언은 문자열로 바꿔 받지 않는다.
                "{\"email\":1,\"password\":\"" + PASSWORD + "\",\"nickname\":\"n\"}",
                "{\"email\":\"a@example.com\",\"password\":12345678,\"nickname\":\"n\"}",
                "{\"email\":\"a@example.com\",\"password\":\"" + PASSWORD + "\",\"nickname\":1}",
                "{\"email\":\"a@example.com\",\"password\":\"" + PASSWORD + "\",\"nickname\":true}"));
        for (String bad : MALFORMED_TEXT) {
            bodies.add("{\"email\":\"a" + bad + "@example.com\",\"password\":\"" + PASSWORD + "\",\"nickname\":\"n\"}");
            bodies.add("{\"email\":\"a@example.com\",\"password\":\"" + PASSWORD + bad + "\",\"nickname\":\"n\"}");
            bodies.add("{\"email\":\"a@example.com\",\"password\":\"" + PASSWORD + "\",\"nickname\":\"n" + bad + "\"}");
        }
        for (String body : bodies) {
            expectError(mockMvc.perform(json(post("/api/v1/members"), body)), 400, "ERR_INVALID_INPUT");
        }
        assertThat(jdbc.queryForObject("select count(*) from member where email = 'a@example.com'", Integer.class))
                .isZero();
    }

    // 길이는 코드 포인트 기준: 이모지 30자 닉네임 (UTF-16 60단위) 과 한글 24자 비밀번호 (72바이트) 가 통과해야 한다.
    @Test
    void lengthIsCountedInCodePointsAndLongPasswordLoginIsRejectedWith401() throws Exception {
        String email = "cp" + SEQ.incrementAndGet() + "@example.com";
        String password = "가".repeat(24);
        mockMvc.perform(json(post("/api/v1/members"),
                        "{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"nickname\":\"" + "😀".repeat(30) + "\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(json(post("/api/v1/auth/login"), loginBody(email, password))).andExpect(status().isOk());
        // 이모지 8자는 UTF-16 16단위 · 32바이트지만 코드 포인트로는 8자라 통과한다 (4자는 400).
        mockMvc.perform(json(post("/api/v1/members"),
                        "{\"email\":\"em" + SEQ.incrementAndGet() + "@example.com\",\"password\":\"" + "😀".repeat(8) + "\",\"nickname\":\"n\"}"))
                .andExpect(status().isCreated());
        expectError(mockMvc.perform(json(post("/api/v1/auth/login"), loginBody(email, password + "가"))),
                401, "ERR_LOGIN_FAILED");
    }

    // 형식 위반은 인증 판정보다 먼저라 401 이 아니라 400 이다. 실제 계정의 이메일 · 비밀번호에 붙여도 같다.
    @Test
    void malformedLoginOrRefreshInputReturns400NotUnauthorized() throws Exception {
        String email = signup();
        List<String> bodies = new ArrayList<>(List.of(
                "{\"email\":1,\"password\":\"" + PASSWORD + "\"}",
                "{\"email\":\"" + email + "\",\"password\":12345678}",
                "{\"email\":\"" + email + "\",\"password\":true}"));
        for (String bad : MALFORMED_TEXT) {
            bodies.add(loginBody(email + bad, PASSWORD));
            bodies.add(loginBody(email, PASSWORD + bad));
        }
        for (String body : bodies) {
            expectError(mockMvc.perform(json(post("/api/v1/auth/login"), body)), 400, "ERR_INVALID_INPUT");
        }
        String refreshToken = JsonPath.read(login(email), "$.refreshToken");
        for (String bad : MALFORMED_TEXT) {
            expectError(mockMvc.perform(json(post("/api/v1/auth/refresh"), refreshBody(refreshToken + bad))),
                    400, "ERR_INVALID_INPUT");
        }
        expectError(mockMvc.perform(json(post("/api/v1/auth/refresh"), "{\"refreshToken\":1}")), 400, "ERR_INVALID_INPUT");
    }

    @Test
    void loginReturnsTokenPairWithContractClaims() throws Exception {
        String email = signup();
        String response = mockMvc.perform(json(post("/api/v1/auth/login"), loginBody(email.toUpperCase(), PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessTokenExpiresIn").value(1800))
                .andExpect(jsonPath("$.refreshTokenExpiresIn").value(1209600))
                .andExpect(jsonPath("$.refreshToken").isString())
                .andReturn().getResponse().getContentAsString();

        Jwt jwt = jwtDecoder.decode(JsonPath.read(response, "$.accessToken"));
        Long memberId = jdbc.queryForObject("select member_id from member where email = ?", Long.class, email);
        assertThat(jwt.getSubject()).isEqualTo(String.valueOf(memberId));
        assertThat(jwt.getClaimAsString("role")).isEqualTo("USER");
        assertThat(jwt.getHeaders()).containsEntry("alg", "HS256");
        assertThat(jwt.getExpiresAt()).isEqualTo(jwt.getIssuedAt().plusSeconds(1800));

        // DB 에는 원문이 아니라 SHA-256 hex 만 남는다.
        String refreshToken = JsonPath.read(response, "$.refreshToken");
        assertThat(jdbc.queryForList("select token_hash from refresh_token where member_id = ?", String.class, memberId))
                .hasSize(1)
                .allSatisfy(h -> assertThat(h).hasSize(64).isNotEqualTo(refreshToken));
    }

    @Test
    void loginFailureDoesNotRevealWhichFieldIsWrong() throws Exception {
        String email = signup();
        String wrongPassword = mockMvc.perform(json(post("/api/v1/auth/login"), loginBody(email, "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ERR_LOGIN_FAILED"))
                .andReturn().getResponse().getContentAsString();
        String unknownEmail = mockMvc.perform(json(post("/api/v1/auth/login"), loginBody("nobody@example.com", PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ERR_LOGIN_FAILED"))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<String>read(wrongPassword, "$.detail")).isEqualTo(JsonPath.read(unknownEmail, "$.detail"));
    }

    @Test
    void meReturnsProfileWithValidAccessToken() throws Exception {
        String email = signup();
        String accessToken = JsonPath.read(login(email), "$.accessToken");
        mockMvc.perform(get("/api/v1/members/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberId").isNumber())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.nickname").value("nick"))
                .andExpect(jsonPath("$.role").value("USER"));
    }

    @Test
    void meRejectsMissingForgedExpiredAndMalformedTokens() throws Exception {
        String email = signup();
        String memberId = String.valueOf(jdbc.queryForObject("select member_id from member where email = ?", Long.class, email));

        expectError(mockMvc.perform(get("/api/v1/members/me")), 401, "ERR_UNAUTHORIZED");

        JwtEncoder forger = NimbusJwtEncoder.withSecretKey(new SecretKeySpec(
                "another-secret-not-the-server-one-0123456789".getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                .algorithm(MacAlgorithm.HS256).build();
        Instant now = Instant.now();
        String forged = token(forger, memberId, now, now.plusSeconds(1800));
        // 디코더의 기본 clock skew (60초) 를 넘겨 확실히 만료시킨다.
        String expired = token(jwtEncoder, memberId, now.minusSeconds(3600), now.minusSeconds(600));
        String withoutExp = encode(jwtEncoder, JwtClaimsSet.builder().subject(memberId).claim("role", "USER").issuedAt(now));
        String nonNumericSub = token(jwtEncoder, "abc", now, now.plusSeconds(1800));
        String hugeSub = token(jwtEncoder, "9".repeat(30), now, now.plusSeconds(1800));

        for (String bad : new String[] {forged, expired, withoutExp, nonNumericSub, hugeSub, "not-a-jwt"}) {
            expectError(mockMvc.perform(get("/api/v1/members/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + bad)),
                    401, "ERR_UNAUTHORIZED");
        }
    }

    @Test
    void refreshRotatesAndReuseOfOldTokenRevokesAllTokensOfMember() throws Exception {
        String email = signup();
        String first = JsonPath.read(login(email), "$.refreshToken");
        String other = JsonPath.read(login(email), "$.refreshToken");

        String rotated = mockMvc.perform(json(post("/api/v1/auth/refresh"), refreshBody(first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.accessTokenExpiresIn").value(1800))
                .andExpect(jsonPath("$.refreshTokenExpiresIn").value(1209600))
                .andReturn().getResponse().getContentAsString();
        String second = JsonPath.read(rotated, "$.refreshToken");
        assertThat(second).isNotEqualTo(first);

        // 폐기된 토큰 재사용 → 401, 그 회원의 미폐기 토큰 (second, other) 이 모두 폐기되고 커밋돼 있어야 한다.
        expectError(mockMvc.perform(json(post("/api/v1/auth/refresh"), refreshBody(first))), 401, "ERR_INVALID_TOKEN");
        assertThat(jdbc.queryForObject(
                "select count(*) from refresh_token t join member m using (member_id) where m.email = ? and t.revoked_at is null",
                Integer.class, email)).isZero();
        expectError(mockMvc.perform(json(post("/api/v1/auth/refresh"), refreshBody(second))), 401, "ERR_INVALID_TOKEN");
        expectError(mockMvc.perform(json(post("/api/v1/auth/refresh"), refreshBody(other))), 401, "ERR_INVALID_TOKEN");
    }

    @Test
    void concurrentRefreshWithSameTokenSucceedsAtMostOnce() throws Exception {
        // 경쟁은 타이밍에 달려 있어 여러 번 반복해 겹칠 확률을 높인다.
        int rounds = 10;
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int round = 0; round < rounds; round++) {
                String email = signup();
                String refreshToken = JsonPath.read(login(email), "$.refreshToken");
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    results.add(pool.submit(() -> {
                        start.await();
                        return mockMvc.perform(json(post("/api/v1/auth/refresh"), refreshBody(refreshToken)))
                                .andReturn().getResponse().getStatus();
                    }));
                }
                start.countDown();
                int ok = 0;
                for (Future<Integer> result : results) {
                    int status = result.get(30, TimeUnit.SECONDS);
                    assertThat(status).isIn(200, 401);
                    ok += status == 200 ? 1 : 0;
                }
                assertThat(ok).as("round %d: successful refreshes", round).isLessThanOrEqualTo(1);
                assertThat(jdbc.queryForObject(
                        "select count(*) from refresh_token t join member m using (member_id) "
                                + "where m.email = ? and t.revoked_at is null",
                        Integer.class, email)).as("round %d: live tokens", round).isLessThanOrEqualTo(1);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void expiredOrUnknownRefreshTokenReturns401() throws Exception {
        String email = signup();
        String refreshToken = JsonPath.read(login(email), "$.refreshToken");
        jdbc.update("update refresh_token set expires_at = now() - interval '1 second' "
                + "where member_id = (select member_id from member where email = ?)", email);

        expectError(mockMvc.perform(json(post("/api/v1/auth/refresh"), refreshBody(refreshToken))), 401, "ERR_INVALID_TOKEN");
        expectError(mockMvc.perform(json(post("/api/v1/auth/refresh"), refreshBody("unknown-token"))), 401, "ERR_INVALID_TOKEN");
    }

    @Test
    void logoutRevokesOwnTokenAndIgnoresOthersToken() throws Exception {
        String alice = signup();
        String bob = signup();
        String aliceLogin = login(alice);
        String bobRefresh = JsonPath.read(login(bob), "$.refreshToken");
        String aliceAccess = JsonPath.read(aliceLogin, "$.accessToken");
        String aliceRefresh = JsonPath.read(aliceLogin, "$.refreshToken");

        // 남의 토큰 · 없는 토큰도 204 이고, 남의 토큰은 폐기되지 않는다.
        mockMvc.perform(json(post("/api/v1/auth/logout"), refreshBody(bobRefresh))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceAccess))
                .andExpect(status().isNoContent());
        mockMvc.perform(json(post("/api/v1/auth/logout"), refreshBody("unknown-token"))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceAccess))
                .andExpect(status().isNoContent());
        mockMvc.perform(json(post("/api/v1/auth/refresh"), refreshBody(bobRefresh))).andExpect(status().isOk());

        mockMvc.perform(json(post("/api/v1/auth/logout"), refreshBody(aliceRefresh))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceAccess))
                .andExpect(status().isNoContent());
        expectError(mockMvc.perform(json(post("/api/v1/auth/refresh"), refreshBody(aliceRefresh))), 401, "ERR_INVALID_TOKEN");
    }

    @Test
    void logoutRequiresAuthentication() throws Exception {
        expectError(mockMvc.perform(json(post("/api/v1/auth/logout"), refreshBody("anything"))), 401, "ERR_UNAUTHORIZED");
    }

    @Test
    void adminIsBootstrappedOnceWithAdminRoleClaim() throws Exception {
        String normalized = "admin@example.com";
        String accessToken = JsonPath.read(
                mockMvc.perform(json(post("/api/v1/auth/login"), loginBody(normalized, ADMIN_PASSWORD)))
                        .andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString(),
                "$.accessToken");
        assertThat(jwtDecoder.decode(accessToken).getClaimAsString("role")).isEqualTo("ADMIN");

        // 재기동과 같은 경로를 한 번 더 돌려도 계정이 늘지 않는다.
        adminBootstrap.run(null);
        assertThat(jdbc.queryForObject("select count(*) from member where email = ?", Integer.class, normalized)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select role from member where email = ?", String.class, normalized)).isEqualTo("ADMIN");
    }

    @Test
    void adminBootstrapWarnsWithoutEmailWhenExistingMemberIsNotAdmin(CapturedOutput output) throws Exception {
        String email = signup();
        Long memberId = jdbc.queryForObject("select member_id from member where email = ?", Long.class, email);

        new AdminBootstrap(memberService, memberRepository, new AdminProperties(email, ADMIN_PASSWORD)).run(null);

        assertThat(jdbc.queryForObject("select role from member where email = ?", String.class, email)).isEqualTo("USER");
        assertThat(jdbc.queryForObject("select count(*) from member where email = ?", Integer.class, email)).isEqualTo(1);
        assertThat(output.getOut()).containsPattern("WARN .*existing member " + memberId + " with the admin email is not ADMIN");
        assertThat(output.getOut()).doesNotContain(email);
    }

    @Test
    void unknownPathAndUnsupportedMethodCarryErrorCodes() throws Exception {
        String accessToken = JsonPath.read(login(signup()), "$.accessToken");
        expectError(mockMvc.perform(get("/api/v1/does-not-exist").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)),
                404, "ERR_NOT_FOUND");
        expectError(mockMvc.perform(delete("/api/v1/members/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)),
                405, "ERR_METHOD_NOT_ALLOWED");
    }

    private String signup() throws Exception {
        String email = "member" + SEQ.incrementAndGet() + "@example.com";
        mockMvc.perform(json(post("/api/v1/members"),
                        "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",\"nickname\":\"nick\"}"))
                .andExpect(status().isCreated());
        return email;
    }

    private String login(String email) throws Exception {
        return mockMvc.perform(json(post("/api/v1/auth/login"), loginBody(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static String token(JwtEncoder encoder, String subject, Instant issuedAt, Instant expiresAt) {
        return encode(encoder, JwtClaimsSet.builder()
                .subject(subject).claim("role", "USER").issuedAt(issuedAt).expiresAt(expiresAt));
    }

    private static String encode(JwtEncoder encoder, JwtClaimsSet.Builder claims) {
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
                .getTokenValue();
    }

    private static void expectError(ResultActions result, int status, String code) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static String loginBody(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    private static String refreshBody(String refreshToken) {
        return "{\"refreshToken\":\"" + refreshToken + "\"}";
    }
}
