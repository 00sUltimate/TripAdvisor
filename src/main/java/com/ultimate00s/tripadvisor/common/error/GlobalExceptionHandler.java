package com.ultimate00s.tripadvisor.common.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
// 표준 MVC 예외 (404 · 405 · 400 등) 는 상위 클래스의 ProblemDetail 처리를 쓰고 code 만 덧붙인다.
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail handleBusiness(BusinessException e) {
        ErrorCode code = e.errorCode();
        // 5xx 는 내부 detail 을 응답에 싣지 않고 로그로만 남긴다. 의도된 503 은 요청마다 ERROR 로 남기지 않는다.
        boolean serverError = code.status().is5xxServerError() && code != ErrorCode.ERR_SERVICE_READ_ONLY;
        if (serverError) {
            log.error("Business exception with server error code {}", code, e);
        }
        return problem(code, serverError ? code.message() : e.getMessage());
    }

    // 보안 필터의 EntryPoint · AccessDeniedHandler 가 HandlerExceptionResolver 로 위임해 여기로 온다.
    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail handleAuthentication(AuthenticationException e) {
        return problem(ErrorCode.ERR_UNAUTHORIZED, ErrorCode.ERR_UNAUTHORIZED.message());
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleAccessDenied(AccessDeniedException e) {
        return problem(ErrorCode.ERR_FORBIDDEN, ErrorCode.ERR_FORBIDDEN.message());
    }

    // @ResponseStatus 예외도 여기서 500 이 되므로 도메인 오류는 BusinessException 만 쓴다.
    // 위에서 처리되지 않은 예상 밖 예외만 500 으로 바꾼다.
    // 예상 못 한 예외는 내부 정보를 응답에 싣지 않고 로그로만 남긴다.
    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception e) {
        log.error("Unhandled exception", e);
        return problem(ErrorCode.ERR_INTERNAL, ErrorCode.ERR_INTERNAL.message());
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail problem) {
            ErrorCode code = codeFor(statusCode);
            // 5xx 는 표준 MVC 경로에서도 내부 detail 을 응답에 싣지 않고 로그로만 남긴다.
            if (statusCode.is5xxServerError()) {
                log.error("MVC exception with server error status {}", statusCode.value(), ex);
                problem.setDetail(code.message());
            }
            problem.setProperty("code", code.name());
        }
        return response;
    }

    // 명세 4-8 에 전용 코드가 없는 4xx (406 · 415 등) 는 요청 형식 위반으로 본다.
    private static ErrorCode codeFor(HttpStatusCode status) {
        if (status.is5xxServerError()) {
            return ErrorCode.ERR_INTERNAL;
        }
        return switch (status.value()) {
            case 401 -> ErrorCode.ERR_UNAUTHORIZED;
            case 403 -> ErrorCode.ERR_FORBIDDEN;
            case 404 -> ErrorCode.ERR_NOT_FOUND;
            case 405 -> ErrorCode.ERR_METHOD_NOT_ALLOWED;
            default -> ErrorCode.ERR_INVALID_INPUT;
        };
    }

    private static ProblemDetail problem(ErrorCode code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.status(), detail);
        problem.setProperty("code", code.name());
        return problem;
    }
}
