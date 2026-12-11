package com.ultimate00s.tripadvisor.place.infrastructure.external;

/**
 * TourAPI 호출 실패. 메시지와 cause 체인에 서비스키 (요청 URL) 를 담지 않는다.
 * code 는 resultCode 또는 returnReasonCode (예: 22 한도 초과, 30 미등록 키), 알 수 없으면 null.
 */
public class TourApiException extends RuntimeException {

    private final String code;

    TourApiException(String message, String code) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
