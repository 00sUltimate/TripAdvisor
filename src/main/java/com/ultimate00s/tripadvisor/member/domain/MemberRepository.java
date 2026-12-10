package com.ultimate00s.tripadvisor.member.domain;

import java.util.Optional;

public interface MemberRepository {

    /** 이메일 UNIQUE 위반이면 구현체가 중복 예외를 던진다. 생성된 memberId 를 돌려준다. */
    Long insert(String email, String passwordHash, String nickname, Role role);

    Optional<Member> findByEmail(String email);

    Optional<Member> findById(Long memberId);
}
