package com.ultimate00s.tripadvisor.place.infrastructure.external;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * TourAPI (한국관광공사 KorService2) 접속 설정. 서비스키가 없거나 공백이면 바인딩 단계에서 기동을 멈춘다.
 * 서비스키는 data.go.kr 의 Decoding 키 (인코딩 전 원문) 다. 요청 시 클라이언트가 인코딩한다.
 */
@ConfigurationProperties(prefix = "app.tour-api", ignoreUnknownFields = false)
public record TourApiProperties(String serviceKey, String baseUrl) {

    public TourApiProperties {
        if (!StringUtils.hasText(serviceKey)) {
            throw new IllegalArgumentException("app.tour-api.service-key (DATA_GO_KR_SERVICE_KEY) is required");
        }
        if (!StringUtils.hasText(baseUrl)) {
            throw new IllegalArgumentException("app.tour-api.base-url is required");
        }
        // 오퍼레이션 이름을 그대로 이어 붙이므로 경로 끝을 맞춘다.
        if (!baseUrl.endsWith("/")) {
            baseUrl = baseUrl + "/";
        }
    }

    // record 기본 toString 은 서비스키를 그대로 찍는다.
    @Override
    public String toString() {
        return "TourApiProperties[serviceKey=***, baseUrl=" + baseUrl + "]";
    }
}
