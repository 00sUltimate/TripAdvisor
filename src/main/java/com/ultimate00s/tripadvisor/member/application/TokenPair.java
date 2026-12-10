package com.ultimate00s.tripadvisor.member.application;

/** 로그인 · 갱신 응답 (명세 4-3). 만료값 단위는 초. */
public record TokenPair(String accessToken, long accessTokenExpiresIn, String refreshToken, long refreshTokenExpiresIn) {
}
