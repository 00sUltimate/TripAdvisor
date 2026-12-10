package com.ultimate00s.tripadvisor.member.application;

import com.ultimate00s.tripadvisor.member.domain.Member;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * ADMIN 부트스트랩 설정 (ADMIN_EMAIL · ADMIN_PASSWORD). 둘 다 비면 부트스트랩하지 않는다.
 * 설정 오류는 바인딩 단계에서 기동을 멈춘다. email 은 정규화된 값으로 보관한다.
 */
@ConfigurationProperties(prefix = "app.admin", ignoreUnknownFields = false)
public record AdminProperties(String email, String password) {

    // 가입 API 와 같은 규칙 (명세 1-3, 4-1 의 VARCHAR(255)).
    static final int PASSWORD_MIN = 8;
    static final int PASSWORD_MAX = 64;
    static final int EMAIL_MAX = 255;
    // shortcut: 가입 API 의 @Email 보다 느슨한 최소 형식 검사다. 운영자 입력이라 오타 방지면 충분하다.
    private static final Pattern EMAIL_PATTERN = Pattern.compile("[^@\\s]+@[^@\\s]+");

    public AdminProperties {
        boolean hasEmail = StringUtils.hasText(email);
        boolean hasPassword = StringUtils.hasText(password);
        // 하나만 설정된 것은 "설정 없음" 이 아니라 설정 오류다.
        if (hasEmail != hasPassword) {
            throw new IllegalArgumentException("ADMIN_EMAIL and ADMIN_PASSWORD must be set together");
        }
        if (hasEmail) {
            email = Member.normalizeEmail(email);
            if (email.length() > EMAIL_MAX || !EMAIL_PATTERN.matcher(email).matches()) {
                throw new IllegalArgumentException("ADMIN_EMAIL must be a valid email of at most 255 characters");
            }
            if (password.length() < PASSWORD_MIN || password.length() > PASSWORD_MAX) {
                throw new IllegalArgumentException("ADMIN_PASSWORD must be 8 to 64 characters");
            }
        } else {
            email = null;
            password = null;
        }
    }

    public boolean configured() {
        return email != null;
    }
}
