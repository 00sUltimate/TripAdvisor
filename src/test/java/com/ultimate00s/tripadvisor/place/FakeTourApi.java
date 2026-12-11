package com.ultimate00s.tripadvisor.place;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/** TourAPI 를 흉내 내는 로컬 HTTP 서버. 받은 요청 (쿼리는 디코딩한 값) 을 기록하고 handler 의 응답을 돌려준다. */
final class FakeTourApi {

    static final String PATH = "/B551011/KorService2/";

    record Request(String operation, Map<String, String> params) {
        String param(String name) {
            return params.get(name);
        }

        int pageNo() {
            return Integer.parseInt(params.get("pageNo"));
        }
    }

    /** body 가 null 이면 응답 없이 연결을 끊는다. */
    record Reply(int status, String contentType, String body) {
    }

    final List<Request> requests = new CopyOnWriteArrayList<>();
    volatile Function<Request, Reply> handler = request -> json(500, "{}");
    private final HttpServer server;

    FakeTourApi() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext(PATH, this::handle);
        server.start();
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + PATH;
    }

    List<Request> requests(String operation) {
        return requests.stream().filter(r -> r.operation().equals(operation)).toList();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            Request request = new Request(exchange.getRequestURI().getPath().substring(PATH.length()),
                    decode(exchange.getRequestURI().getRawQuery()));
            requests.add(request);
            Reply reply;
            try {
                reply = handler.apply(request);
            } catch (RuntimeException e) {
                reply = json(500, "{\"fake\":\"" + e.getClass().getSimpleName() + "\"}");
            }
            if (reply.body() == null) {
                return;
            }
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", reply.contentType());
            exchange.sendResponseHeaders(reply.status(), bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        }
    }

    // 실제 서버처럼 application/x-www-form-urlencoded 규칙 (+ 는 공백) 으로 읽는다.
    private static Map<String, String> decode(String rawQuery) {
        Map<String, String> params = new LinkedHashMap<>();
        if (rawQuery == null) {
            return params;
        }
        for (String pair : rawQuery.split("&")) {
            String[] kv = pair.split("=", 2);
            params.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
                    kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return params;
    }

    static Reply json(int status, String body) {
        return new Reply(status, "application/json;charset=UTF-8", body);
    }

    /** 정상 응답. items 는 JSON 조각 — "\"\"" (0건), {"item":{...}}, {"item":[...]} */
    static Reply ok(int totalCount, String items) {
        return json(200, """
                {"response":{"header":{"resultCode":"0000","resultMsg":"OK"},\
                "body":{"items":%s,"numOfRows":1000,"pageNo":1,"totalCount":%d}}}""".formatted(items, totalCount));
    }

    static Reply okList(int totalCount, List<String> items) {
        return ok(totalCount, items.isEmpty() ? "\"\"" : "{\"item\":[" + String.join(",", items) + "]}");
    }

    /** 실제 오류 형식: 403 · 한도 초과 등에서 오는 OpenAPI_ServiceResponse. */
    static Reply serviceError(int status, String reasonCode, String errMsg) {
        return json(status, """
                {"OpenAPI_ServiceResponse":{"cmmMsgHeader":{"errMsg":"%s","returnAuthMsg":"%s",\
                "returnReasonCode":"%s"}}}""".formatted(errMsg, errMsg, reasonCode));
    }

    static String place(long contentId, String regn, String signgu, String modifiedTime, String showflag) {
        return place(contentId, "title " + contentId, "addr1 " + contentId, "", regn, signgu, modifiedTime,
                showflag, "https://example.com/" + contentId + ".jpg");
    }

    static String place(long contentId, String title, String addr1, String addr2, String regn, String signgu,
                        String modifiedTime, String showflag, String firstImage) {
        return """
                {"addr1":"%s","addr2":"%s","areacode":"","contentid":"%d","contenttypeid":"12",\
                "firstimage":"%s","mapx":"127.0155842775","mapy":"37.6475770283","modifiedtime":"%s",\
                "sigungucode":"","title":"%s",%s"lDongRegnCd":"%s","lDongSignguCd":"%s"}"""
                .formatted(addr1, addr2, contentId, firstImage, modifiedTime, title,
                        showflag == null ? "" : "\"showflag\":\"" + showflag + "\",", regn, signgu);
    }
}
