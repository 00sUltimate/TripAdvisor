package com.ultimate00s.tripadvisor.common.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
// 표준 MVC 예외 (404 · 405 · 400 등) 는 상위 클래스의 ProblemDetail 처리를 그대로 쓴다.
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ProblemDetail handleBusiness(BusinessException e) {
        ErrorCode code = e.errorCode();
        // 5xx 는 내부 detail 을 응답에 싣지 않고 로그로만 남긴다.
        boolean serverError = code.status().is5xxServerError();
        if (serverError) {
            log.error("Business exception with server error code {}", code, e);
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                code.status(), serverError ? code.message() : e.getMessage());
        problem.setProperty("code", code.name());
        return problem;
    }

    // @ResponseStatus 예외도 여기서 500 이 되므로 도메인 오류는 BusinessException 만 쓴다.
    // 위에서 처리되지 않은 예상 밖 예외만 500 으로 바꾼다.
    // 예상 못 한 예외는 내부 정보를 응답에 싣지 않고 로그로만 남긴다.
    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception e) {
        log.error("Unhandled exception", e);
        ErrorCode code = ErrorCode.INTERNAL_ERROR;
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(code.status(), code.message());
        problem.setProperty("code", code.name());
        return problem;
    }
}
