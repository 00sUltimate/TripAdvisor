package com.ultimate00s.tripadvisor.member.presentation;

import com.ultimate00s.tripadvisor.common.validation.InputText;
import com.ultimate00s.tripadvisor.member.application.AuthService;
import com.ultimate00s.tripadvisor.member.application.TokenPair;
import com.ultimate00s.tripadvisor.member.domain.Member;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public TokenPair login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request.email(), request.password());
    }

    @PostMapping("/refresh")
    public TokenPair refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return authService.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RefreshTokenRequest request) {
        authService.logout(Long.valueOf(jwt.getSubject()), request.refreshToken());
    }

    // 로그인은 이메일 형식을 검증하지 않는다. 형식이 틀린 이메일도 "불일치" (401) 로 답한다.
    // 다만 NUL · 짝 없는 surrogate 는 어떤 계정과도 맞을 수 없는 입력 위반이라 인증 판정 전에 400 으로 거부한다.
    public record LoginRequest(@NotBlank String email, @NotBlank String password) {

        public LoginRequest {
            email = Member.normalizeEmail(email);
        }

        @AssertTrue(message = "email and password must not contain NUL or unpaired surrogates")
        public boolean isTextWellFormed() {
            return (email == null || InputText.isWellFormed(email))
                    && (password == null || InputText.isWellFormed(password));
        }
    }

    public record RefreshTokenRequest(@NotBlank String refreshToken) {

        @AssertTrue(message = "refreshToken must not contain NUL or unpaired surrogates")
        public boolean isTextWellFormed() {
            return refreshToken == null || InputText.isWellFormed(refreshToken);
        }
    }
}
