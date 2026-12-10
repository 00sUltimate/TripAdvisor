package com.ultimate00s.tripadvisor.member.application;

import com.ultimate00s.tripadvisor.common.error.BusinessException;
import com.ultimate00s.tripadvisor.common.error.ErrorCode;
import com.ultimate00s.tripadvisor.member.domain.Member;
import com.ultimate00s.tripadvisor.member.domain.MemberRepository;
import com.ultimate00s.tripadvisor.member.domain.Role;
import java.nio.charset.StandardCharsets;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class MemberService {

    // BCrypt 는 72바이트를 넘는 비밀번호를 해시하지 못한다 (멀티바이트 64자는 넘을 수 있다).
    private static final int BCRYPT_MAX_BYTES = 72;

    private final MemberRepository members;
    private final PasswordEncoder passwordEncoder;

    public MemberService(MemberRepository members, PasswordEncoder passwordEncoder) {
        this.members = members;
        this.passwordEncoder = passwordEncoder;
    }

    /** email 은 호출자가 정규화해 넘긴다. 중복은 UNIQUE 제약으로 판정해 동시 가입도 409 가 된다. */
    public Member register(String email, String password, String nickname, Role role) {
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT, "Password must be at most 72 bytes in UTF-8");
        }
        String hash = passwordEncoder.encode(password);
        try {
            Long memberId = members.insert(email, hash, nickname, role);
            return new Member(memberId, email, hash, nickname, role);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.ERR_EMAIL_DUPLICATED, ErrorCode.ERR_EMAIL_DUPLICATED.message());
        }
    }

    public Member get(Long memberId) {
        // 토큰은 유효한데 회원이 없으면 인증 실패로 본다.
        return members.findById(memberId).orElseThrow(() -> new BusinessException(ErrorCode.ERR_UNAUTHORIZED));
    }
}
