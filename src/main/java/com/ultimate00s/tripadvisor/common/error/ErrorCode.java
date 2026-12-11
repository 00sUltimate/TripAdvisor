package com.ultimate00s.tripadvisor.common.error;

import org.springframework.http.HttpStatus;

/** 상수명이 곧 응답의 {@code code} 값이다 (명세 4-8 에러 코드 표). */
public enum ErrorCode {
    ERR_INVALID_INPUT(HttpStatus.BAD_REQUEST, "Invalid request"),
    ERR_INVALID_FILTER(HttpStatus.BAD_REQUEST, "Invalid filter"),
    ERR_INVALID_PLAN(HttpStatus.BAD_REQUEST, "Invalid plan"),
    ERR_UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "Authentication required"),
    ERR_LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "Invalid email or password"),
    ERR_INVALID_TOKEN(HttpStatus.UNAUTHORIZED, "Invalid refresh token"),
    ERR_FORBIDDEN(HttpStatus.FORBIDDEN, "Access denied"),
    ERR_REVIEW_FORBIDDEN(HttpStatus.FORBIDDEN, "Only the author can modify this review"),
    ERR_PLAN_FORBIDDEN(HttpStatus.FORBIDDEN, "Only the owner can access this plan"),
    ERR_NOT_FOUND(HttpStatus.NOT_FOUND, "Resource not found"),
    ERR_PLACE_NOT_FOUND(HttpStatus.NOT_FOUND, "Place not found"),
    ERR_REVIEW_NOT_FOUND(HttpStatus.NOT_FOUND, "Review not found"),
    ERR_PLAN_NOT_FOUND(HttpStatus.NOT_FOUND, "Plan not found"),
    ERR_METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"),
    ERR_EMAIL_DUPLICATED(HttpStatus.CONFLICT, "Email already registered"),
    ERR_REVIEW_DUPLICATED(HttpStatus.CONFLICT, "Review already exists for this place"),
    ERR_SERVICE_READ_ONLY(HttpStatus.SERVICE_UNAVAILABLE, "Service is temporarily read-only"),
    ERR_INTERNAL(HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error");

    private final HttpStatus status;
    private final String message;

    ErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus status() {
        return status;
    }

    public String message() {
        return message;
    }
}
