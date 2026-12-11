package com.ultimate00s.tripadvisor.common.writemode;

import com.ultimate00s.tripadvisor.common.error.BusinessException;
import com.ultimate00s.tripadvisor.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class WriteModeInterceptor implements HandlerInterceptor {

    private static final String RETRY_AFTER_SECONDS = "60";

    private final WriteModeFlag flag;

    public WriteModeInterceptor(WriteModeFlag flag) {
        this.flag = flag;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (handler instanceof HandlerMethod method
                && method.hasMethodAnnotation(NonCriticalWrite.class)
                && flag.isReadOnly()) {
            // 던진 예외는 GlobalExceptionHandler 가 ProblemDetail 로 바꾸므로 헤더만 먼저 붙인다.
            response.setHeader(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
            throw new BusinessException(ErrorCode.ERR_SERVICE_READ_ONLY);
        }
        return true;
    }
}
