package com.ultimate00s.tripadvisor.common.validation;

/** 문자열의 공통 규칙. 요청 record 의 {@code @AssertTrue} 메서드와 도메인 규칙이 쓴다. */
public final class InputText {

    private InputText() {
    }

    // NUL 은 PostgreSQL 이 거부하고, 짝 없는 surrogate 는 UTF-8 로 인코딩할 수 없다.
    public static boolean isWellFormed(String text) {
        return text.codePoints().noneMatch(cp -> cp == 0 || Character.getType(cp) == Character.SURROGATE);
    }

    // DB VARCHAR 는 코드 포인트 기준이라 UTF-16 단위인 @Size 대신 직접 센다.
    public static boolean isValidText(String text, int maxLength) {
        return isValidText(text, 1, maxLength);
    }

    public static boolean isValidText(String text, int minLength, int maxLength) {
        int length = text.codePointCount(0, text.length());
        return length >= minLength && length <= maxLength && isWellFormed(text);
    }
}
