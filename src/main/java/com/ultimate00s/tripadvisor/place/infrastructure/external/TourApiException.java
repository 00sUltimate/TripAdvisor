package com.ultimate00s.tripadvisor.place.infrastructure.external;

/**
 * TourAPI 호출 실패. 메시지와 cause 체인에 서비스키 (요청 URL) 를 담지 않는다.
 * code 는 resultCode 또는 returnReasonCode (예: 22 한도 초과, 30 미등록 키), 알 수 없으면 null.
 * itemLevel 이면 게이트웨이 · 전송은 정상이고 그 요청 (예: 한 contentId) 만 거부된 것이다.
 * 그 밖 (게이트웨이 오류 · 비2xx · 비JSON · 전송 오류) 은 다음 요청도 실패할 전역 오류다.
 */
public class TourApiException extends RuntimeException {

    private final String code;
    private final boolean itemLevel;

    TourApiException(String message, String code, boolean itemLevel) {
        super(message);
        this.code = code;
        this.itemLevel = itemLevel;
    }

    public String code() {
        return code;
    }

    public boolean itemLevel() {
        return itemLevel;
    }
}
