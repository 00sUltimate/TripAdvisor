package com.ultimate00s.tripadvisor.place.infrastructure.external;

import com.ultimate00s.tripadvisor.place.domain.AreaCode;
import com.ultimate00s.tripadvisor.place.domain.SourcePlace;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.DefaultUriBuilderFactory;
import org.springframework.web.util.UriUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * TourAPI (KorService2) 응답을 도메인 모델로 바꾼다. 응답 값은 모두 문자열이고, 0건이면 items 가 "" 이며
 * 1건이면 item 이 배열이 아니라 객체일 수 있다. 실패는 모두 TourApiException 으로, 서비스키 없이 던진다.
 */
@Component
@EnableConfigurationProperties(TourApiProperties.class)
public class TourApiClient {

    private static final Logger log = LoggerFactory.getLogger(TourApiClient.class);

    static final int NUM_OF_ROWS = 1000;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(60);
    private static final String OK = "0000";
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter MODIFIED_TIME = DateTimeFormatter.ofPattern("uuuuMMddHHmmss");
    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;
    // 오류 본문이 XML 로 올 때 사유 코드만 꺼낸다.
    private static final Pattern XML_REASON = Pattern.compile("<returnReasonCode>\\s*(\\w+)\\s*</returnReasonCode>");
    // place 컬럼 길이 (V4__place.sql)
    private static final int TITLE_MAX = 200;
    private static final int ADDR_MAX = 300;
    private static final int THUMBNAIL_MAX = 500;

    private final RestClient restClient;
    private final TourApiProperties properties;

    public TourApiClient(TourApiProperties properties) {
        this.properties = properties;
        // 변수 값 전체를 인코딩해야 서비스키의 + / = 가 원문 그대로 전달된다 (URI_COMPONENT 는 + 를 남겨 공백이 된다).
        DefaultUriBuilderFactory uriFactory = new DefaultUriBuilderFactory();
        uriFactory.setEncodingMode(DefaultUriBuilderFactory.EncodingMode.TEMPLATE_AND_VALUES);
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(CONNECT_TIMEOUT);
        requestFactory.setReadTimeout(READ_TIMEOUT);
        this.restClient = RestClient.builder().uriBuilderFactory(uriFactory).requestFactory(requestFactory).build();
    }

    /** 법정동 시도 목록 (ldongCode2). */
    public TourPage<AreaCode> sidoCodes(int pageNo) {
        return page("ldongCode2", Map.of(), pageNo, item -> new AreaCode(
                Integer.parseInt(item.path("code").asString("")), AreaCode.SIDO, required(item, "name")));
    }

    /** 법정동 시도 · 시군구 쌍 전체 (ldongCode2?lDongListYn=Y). */
    public TourPage<AreaCode> sigunguCodes(int pageNo) {
        return page("ldongCode2", Map.of("lDongListYn", "Y"), pageNo, item -> new AreaCode(
                Integer.parseInt(item.path("lDongRegnCd").asString("")),
                Integer.parseInt(item.path("lDongSignguCd").asString("")),
                required(item, "lDongSignguNm")));
    }

    /** 전체 관광지 (areaBasedList2). 이 목록에는 showflag 가 없어 모두 공개로 받는다. */
    public TourPage<SourcePlace> areaBasedList(int pageNo) {
        return page("areaBasedList2", Map.of(), pageNo, item -> toPlace(item, true));
    }

    /** day (KST) 하루 동안 바뀐 관광지 (areaBasedSyncList2). showflag 가 "1" 이 아니면 비공개. */
    public TourPage<SourcePlace> areaBasedSyncList(LocalDate day, int pageNo) {
        return page("areaBasedSyncList2", Map.of("modifiedtime", day.format(DAY)), pageNo,
                item -> toPlace(item, "1".equals(item.path("showflag").asString(""))));
    }

    /** detailCommon2 의 overview. 없으면 "" (다시 조회 대상이 되지 않게). */
    public String overview(long contentId) {
        JsonNode body = call("detailCommon2", Map.of("contentId", Long.toString(contentId)), 1);
        List<JsonNode> items = items(body);
        return items.isEmpty() ? "" : items.getFirst().path("overview").asString("");
    }

    private <T> TourPage<T> page(String operation, Map<String, String> params, int pageNo,
                                 Function<JsonNode, T> converter) {
        JsonNode body = call(operation, params, pageNo);
        List<JsonNode> items = items(body);
        List<T> converted = new ArrayList<>(items.size());
        for (JsonNode item : items) {
            try {
                converted.add(converter.apply(item));
            } catch (IllegalArgumentException | DateTimeException e) {
                // 항목 하나의 불량 값으로 동기화 전체를 멈추지 않는다. 건너뛴 수는 step 집계에 남는다.
                log.warn("Skipped TourAPI {} item contentid={} code={}: {}", operation,
                        item.path("contentid").asString(""), item.path("code").asString(""), e.getMessage());
            }
        }
        return new TourPage<>(converted, items.size(), items.size() - converted.size(),
                body.path("totalCount").asInt(0));
    }

    private static List<JsonNode> items(JsonNode body) {
        JsonNode item = body.path("items").path("item");
        if (item.isArray()) {
            List<JsonNode> list = new ArrayList<>(item.size());
            item.forEach(list::add);
            return list;
        }
        return item.isObject() ? List.of(item) : List.of();
    }

    private static SourcePlace toPlace(JsonNode item, boolean visible) {
        String regn = item.path("lDongRegnCd").asString("");
        if (regn.isBlank()) {
            throw new IllegalArgumentException("lDongRegnCd is empty");
        }
        LocalDateTime modified = LocalDateTime.parse(item.path("modifiedtime").asString(""), MODIFIED_TIME);
        String thumbnail = blankToNull(item.path("firstimage").asString(""));
        return new SourcePlace(
                Long.parseLong(item.path("contentid").asString("")),
                Integer.parseInt(item.path("contenttypeid").asString("")),
                truncate(required(item, "title"), TITLE_MAX),
                truncate(blankToNull(Stream.of(item.path("addr1").asString(""), item.path("addr2").asString(""))
                        .filter(StringUtils::hasText).collect(Collectors.joining(" "))), ADDR_MAX),
                Integer.parseInt(regn),
                optionalInt(item.path("lDongSignguCd").asString("")),
                coordinate(item.path("mapy").asString(""), 90),
                coordinate(item.path("mapx").asString(""), 180),
                thumbnail != null && codePoints(thumbnail) > THUMBNAIL_MAX ? null : thumbnail,
                visible,
                modified.atZone(KST).toOffsetDateTime());
    }

    private JsonNode call(String operation, Map<String, String> params, int pageNo) {
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("serviceKey", properties.serviceKey());
        vars.put("MobileOS", "ETC");
        vars.put("MobileApp", "TripAdvisor");
        vars.put("_type", "json");
        vars.put("numOfRows", Integer.toString(NUM_OF_ROWS));
        vars.put("pageNo", Integer.toString(pageNo));
        vars.putAll(params);
        String template = properties.baseUrl() + operation + vars.keySet().stream()
                .map(name -> name + "={" + name + "}").collect(Collectors.joining("&", "?", ""));
        Response response;
        try {
            response = restClient.get().uri(template, vars).exchange((request, res) -> new Response(
                    res.getStatusCode().value(),
                    StreamUtils.copyToString(res.getBody(), StandardCharsets.UTF_8)), true);
        } catch (RestClientException e) {
            // RestClient 예외 메시지는 서비스키가 든 URL 을 담으므로 cause 로 넘기지 않는다.
            Throwable root = e.getMostSpecificCause();
            throw new TourApiException("TourAPI " + operation + " request failed: "
                    + mask(root.getClass().getName() + ": " + root.getMessage()), null);
        }
        return parse(operation, response);
    }

    private JsonNode parse(String operation, Response response) {
        JsonNode root;
        try {
            root = JsonMapper.shared().readTree(response.body());
        } catch (JacksonException e) {
            // 파서 메시지는 본문 일부를 담는다. 본문 대신 사유 코드만 남긴다.
            Matcher reason = XML_REASON.matcher(response.body());
            String code = reason.find() ? reason.group(1) : null;
            throw new TourApiException("TourAPI " + operation + " returned a non-JSON body (HTTP " + response.status()
                    + ", reason code " + code + ")", code);
        }
        JsonNode error = root.path("OpenAPI_ServiceResponse").path("cmmMsgHeader");
        if (!error.isMissingNode()) {
            String code = error.path("returnReasonCode").asString("");
            throw new TourApiException("TourAPI " + operation + " failed (HTTP " + response.status()
                    + ", reason code " + code + ", " + mask(error.path("errMsg").asString("")) + ")", code);
        }
        JsonNode header = root.path("response").path("header");
        String code = header.path("resultCode").asString("");
        if (response.status() / 100 != 2 || !OK.equals(code)) {
            throw new TourApiException("TourAPI " + operation + " failed (HTTP " + response.status()
                    + ", result code " + code + ", " + mask(header.path("resultMsg").asString("")) + ")", code);
        }
        return root.path("response").path("body");
    }

    private String mask(String text) {
        String key = properties.serviceKey();
        return text == null ? "" : text.replace(key, "***")
                .replace(UriUtils.encode(key, StandardCharsets.UTF_8), "***");
    }

    private static String required(JsonNode item, String field) {
        String value = item.path(field).asString("");
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " is empty");
        }
        return value;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static Integer optionalInt(String value) {
        return value.isBlank() ? null : Integer.valueOf(value);
    }

    private static BigDecimal coordinate(String value, int bound) {
        if (value.isBlank()) {
            return null;
        }
        BigDecimal coordinate = new BigDecimal(value);
        // 범위를 벗어난 값은 NUMERIC(10,7) 적재 자체를 실패시켜 step 이 멈추므로 항목 단위로 거른다.
        if (coordinate.abs().compareTo(BigDecimal.valueOf(bound)) > 0) {
            throw new IllegalArgumentException("coordinate out of range: " + value);
        }
        return coordinate;
    }

    private static int codePoints(String value) {
        return value.codePointCount(0, value.length());
    }

    private static String truncate(String value, int max) {
        return value == null || codePoints(value) <= max ? value : value.substring(0, value.offsetByCodePoints(0, max));
    }

    private record Response(int status, String body) {
    }
}
