package com.ultimate00s.tripadvisor.member.presentation;

import com.ultimate00s.tripadvisor.common.validation.InputText;
import com.ultimate00s.tripadvisor.member.application.MemberService;
import com.ultimate00s.tripadvisor.member.domain.Member;
import com.ultimate00s.tripadvisor.member.domain.Password;
import com.ultimate00s.tripadvisor.member.domain.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/members")
public class MemberController {

    private static final int NICKNAME_MAX_LENGTH = 30;

    private final MemberService memberService;

    public MemberController(MemberService memberService) {
        this.memberService = memberService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SignupResponse signup(@Valid @RequestBody SignupRequest request) {
        Member member = memberService.register(request.email(), request.password(), request.nickname(), Role.USER);
        return new SignupResponse(member.memberId(), member.email(), member.nickname());
    }

    @GetMapping("/me")
    public MeResponse me(@AuthenticationPrincipal Jwt jwt) {
        Member member = memberService.get(Long.valueOf(jwt.getSubject()));
        return new MeResponse(member.memberId(), member.email(), member.nickname(), member.role());
    }

    /** 이메일은 검증 전에 정규화한다 (앞뒤 공백 · 대문자 허용). */
    public record SignupRequest(
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank String password,
            @NotBlank String nickname) {

        public SignupRequest {
            email = Member.normalizeEmail(email);
        }

        // 길이는 코드 포인트 기준이다 (@Size 는 UTF-16 단위). 비밀번호는 bcrypt 전에 72바이트도 거른다.
        @AssertTrue(message = "email must not contain NUL or unpaired surrogates")
        public boolean isEmailWellFormed() {
            return email == null || InputText.isWellFormed(email);
        }

        @AssertTrue(message = "password must be 8 to 64 characters and at most 72 bytes in UTF-8")
        public boolean isPasswordValid() {
            return password == null || Password.isValid(password);
        }

        @AssertTrue(message = "nickname must be 1 to 30 characters without NUL or unpaired surrogates")
        public boolean isNicknameValid() {
            return nickname == null || InputText.isValidText(nickname, NICKNAME_MAX_LENGTH);
        }
    }

    public record SignupResponse(Long memberId, String email, String nickname) {
    }

    public record MeResponse(Long memberId, String email, String nickname, Role role) {
    }
}
