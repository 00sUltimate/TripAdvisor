package com.ultimate00s.tripadvisor.member.domain;

import java.util.Locale;

public record Member(Long memberId, String email, String passwordHash, String nickname, Role role) {

    /** 저장 · 조회 모두 이 규칙을 거쳐야 UNIQUE 제약이 대소문자 무관하게 동작한다. */
    public static String normalizeEmail(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }
}
