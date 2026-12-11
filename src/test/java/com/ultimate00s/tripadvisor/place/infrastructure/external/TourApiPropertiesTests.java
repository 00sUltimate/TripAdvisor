package com.ultimate00s.tripadvisor.place.infrastructure.external;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.UnboundConfigurationPropertiesException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class TourApiPropertiesTests {

    // 테스트 전용 값 (실제 키 아님)
    private static final String KEY = "test+only/key==";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues("app.tour-api.base-url=http://localhost:1/KorService2");

    @EnableConfigurationProperties(TourApiProperties.class)
    static class Config {
    }

    @Test
    void missingOrBlankServiceKeyFailsStartup() {
        runner.run(context -> assertThat(context).hasFailed()
                .getFailure().rootCause().hasMessageContaining("DATA_GO_KR_SERVICE_KEY"));
        runner.withPropertyValues("app.tour-api.service-key=   ")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().rootCause().hasMessageContaining("DATA_GO_KR_SERVICE_KEY"));
    }

    @Test
    void unknownKeyFailsStartup() {
        runner.withPropertyValues("app.tour-api.service-key=" + KEY, "app.tour-api.servce-key=typo")
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause()
                        .isInstanceOf(UnboundConfigurationPropertiesException.class)
                        .hasMessageContaining("app.tour-api.servce-key"));
    }

    @Test
    void bindsKeyVerbatimAndHidesItFromToString() {
        runner.withPropertyValues("app.tour-api.service-key=" + KEY).run(context -> {
            TourApiProperties properties = context.getBean(TourApiProperties.class);
            assertThat(properties.serviceKey()).isEqualTo(KEY);
            assertThat(properties.baseUrl()).isEqualTo("http://localhost:1/KorService2/");
            assertThat(properties.toString()).doesNotContain(KEY);
        });
    }
}
