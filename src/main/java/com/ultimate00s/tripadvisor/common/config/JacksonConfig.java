package com.ultimate00s.tripadvisor.common.config;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.type.LogicalType;

@Configuration
public class JacksonConfig {

    // 문자열 필드에 숫자 · 불리언이 오면 "123" · "true" 로 바꿔 받지 않고 400 으로 거부한다.
    // spring.jackson.mapper.allow-coercion-of-scalars 는 문자열 대상 강제 변환을 막지 않아 (Jackson 3.1) 여기서 정한다.
    @Bean
    JsonMapperBuilderCustomizer rejectScalarToTextCoercion() {
        return builder -> builder.withCoercionConfig(LogicalType.Textual, config -> config
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail));
    }
}
