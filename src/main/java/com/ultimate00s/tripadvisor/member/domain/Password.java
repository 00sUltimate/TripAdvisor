package com.ultimate00s.tripadvisor.member.domain;

import com.ultimate00s.tripadvisor.common.validation.InputText;
import java.nio.charset.StandardCharsets;

/** 비밀번호 규칙의 단일 출처. 가입 · ADMIN 부트스트랩 · 로그인이 같은 판정을 쓴다. */
public final class Password {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 64;
    // BCrypt 는 72바이트까지만 입력으로 쓴다 (멀티바이트 64자는 넘을 수 있다).
    public static final int MAX_BYTES = 72;

    private Password() {
    }

    public static boolean isValid(String password) {
        return InputText.isValidText(password, MIN_LENGTH, MAX_LENGTH) && fitsBcrypt(password);
    }

    public static boolean fitsBcrypt(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
    }
}
