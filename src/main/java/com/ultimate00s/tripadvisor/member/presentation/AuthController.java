package com.ultimate00s.tripadvisor.member.presentation;

import com.ultimate00s.tripadvisor.member.application.AuthService;
import com.ultimate00s.tripadvisor.member.application.TokenPair;
import com.ultimate00s.tripadvisor.member.domain.Member;
import jakarta.validation.Valid;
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

    // 로그인은 형식 검증을 하지 않는다. 형식이 틀린 이메일도 "불일치" (401) 로 답한다.
    public record LoginRequest(@NotBlank String email, @NotBlank String password) {

        public LoginRequest {
            email = Member.normalizeEmail(email);
        }
    }

    public record RefreshTokenRequest(@NotBlank String refreshToken) {
    }
}
