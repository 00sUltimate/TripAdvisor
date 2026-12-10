package com.ultimate00s.tripadvisor.member.application;

import com.ultimate00s.tripadvisor.common.error.BusinessException;
import com.ultimate00s.tripadvisor.common.error.ErrorCode;
import com.ultimate00s.tripadvisor.member.domain.Member;
import com.ultimate00s.tripadvisor.member.domain.MemberRepository;
import com.ultimate00s.tripadvisor.member.domain.Role;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/** ADMIN 은 가입 API 로 만들지 않는다. ADMIN_EMAIL · ADMIN_PASSWORD 로 기동 시 한 번 만든다. */
@Component
@EnableConfigurationProperties(AdminProperties.class)
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    private static final String ADMIN_NICKNAME = "admin";

    private final MemberService memberService;
    private final MemberRepository members;
    private final AdminProperties properties;

    public AdminBootstrap(MemberService memberService, MemberRepository members, AdminProperties properties) {
        this.memberService = memberService;
        this.members = members;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.configured()) {
            return;
        }
        Optional<Member> existing = members.findByEmail(properties.email());
        if (existing.isPresent()) {
            // 같은 이메일의 일반 회원이 있으면 ADMIN 이 만들어지지 않는다. 운영자가 알아야 하므로 warn.
            if (existing.get().role() != Role.ADMIN) {
                log.warn("Admin bootstrap skipped: existing member {} with the admin email is not ADMIN",
                        existing.get().memberId());
            } else {
                log.info("Admin bootstrap skipped: admin already exists");
            }
            return;
        }
        try {
            memberService.register(properties.email(), properties.password(), ADMIN_NICKNAME, Role.ADMIN);
            log.info("Admin account bootstrapped");
        } catch (BusinessException e) {
            // 여러 인스턴스가 동시에 기동하면 다른 쪽이 먼저 만들 수 있다. 그 밖의 오류는 기동 실패로 둔다.
            if (e.errorCode() != ErrorCode.ERR_EMAIL_DUPLICATED) {
                throw e;
            }
            log.info("Admin bootstrap skipped: created concurrently by another instance");
        }
    }
}
