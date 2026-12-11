package com.ultimate00s.tripadvisor.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ClassUtils;

/**
 * PgBouncer transaction pooling 에서 @Transactional(isolation) 은 세션 기본값 변경 문장이 다른 클라이언트로 샌다 (D-015).
 * 격리 수준은 트랜잭션 안 SET TRANSACTION 으로 건다.
 */
class TransactionalIsolationGuardTests {

    @Test
    void noTransactionalDeclaresNonDefaultIsolation() throws Exception {
        // 테스트 클래스도 스캔된다 — 의도다 (테스트에서도 isolation 속성을 쓰지 않는다).
        // 모든 클래스를 후보로 본다 (기본 스캐너는 인터페이스 · 비컴포넌트를 거른다).
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition beanDefinition) {
                return true;
            }
        };
        scanner.addIncludeFilter(new AssignableTypeFilter(Object.class));

        List<String> violations = new ArrayList<>();
        int scanned = 0;
        for (var bd : scanner.findCandidateComponents("com.ultimate00s.tripadvisor")) {
            Class<?> type = ClassUtils.forName(bd.getBeanClassName(), getClass().getClassLoader());
            scanned++;
            check(type, type.getName(), violations);
            for (Method m : type.getDeclaredMethods()) {
                check(m, type.getName() + "#" + m.getName(), violations);
            }
        }

        assertThat(scanned).as("scanned classes").isPositive();
        assertThat(violations).isEmpty();
    }

    private static void check(java.lang.reflect.AnnotatedElement element, String where, List<String> violations) {
        Transactional tx = AnnotatedElementUtils.findMergedAnnotation(element, Transactional.class);
        if (tx != null && tx.isolation() != Isolation.DEFAULT) {
            violations.add(where + " -> " + tx.isolation());
        }
    }
}
