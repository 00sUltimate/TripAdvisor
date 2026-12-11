package com.ultimate00s.tripadvisor.common.writemode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 리뷰 · 일정 컨트롤러의 쓰기 매핑이 @NonCriticalWrite 를 빠뜨리면 락다운 중에도 쓰기가 통과한다. */
class WriteModeGuardTests {

    @Test
    void everyNonGetMappingInReviewAndTripControllersIsMarked() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));

        List<String> violations = new ArrayList<>();
        int mappings = 0;
        for (String pkg : List.of("com.ultimate00s.tripadvisor.review.presentation",
                "com.ultimate00s.tripadvisor.trip.presentation")) {
            for (var bd : scanner.findCandidateComponents(pkg)) {
                Class<?> type = ClassUtils.forName(bd.getBeanClassName(), getClass().getClassLoader());
                for (Method m : type.getDeclaredMethods()) {
                    if (AnnotatedElementUtils.hasAnnotation(m, RequestMapping.class)
                            && !AnnotatedElementUtils.hasAnnotation(m, GetMapping.class)) {
                        mappings++;
                        if (!m.isAnnotationPresent(NonCriticalWrite.class)) {
                            violations.add(type.getName() + "#" + m.getName());
                        }
                    }
                }
            }
        }

        assertThat(mappings).as("non-GET mappings scanned").isPositive();
        assertThat(violations).isEmpty();
    }
}
