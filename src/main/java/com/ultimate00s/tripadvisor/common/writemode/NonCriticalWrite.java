package com.ultimate00s.tripadvisor.common.writemode;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** DB 락다운 L2 (READ_ONLY_NON_CRITICAL) 에서 503 으로 거절할 쓰기 핸들러 표식 (명세 1-10 (L2) · 4-8 (에러 코드)). */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface NonCriticalWrite {
}
