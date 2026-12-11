package com.ultimate00s.tripadvisor.place.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.UnboundConfigurationPropertiesException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class PlaceCachePropertiesTests {

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @EnableConfigurationProperties(PlaceCacheProperties.class)
    static class Config {
    }

    @Test
    void missingZeroOrNegativeTtlFailsStartup() {
        runner.run(context -> assertThat(context).hasFailed()
                .getFailure().rootCause().hasMessageContaining("app.place-cache.ttl"));
        for (String ttl : new String[] {"0s", "-1s"}) {
            runner.withPropertyValues("app.place-cache.ttl=" + ttl).run(context -> assertThat(context).hasFailed()
                    .getFailure().rootCause().hasMessageContaining("app.place-cache.ttl"));
        }
    }

    @Test
    void unknownKeyFailsStartup() {
        runner.withPropertyValues("app.place-cache.ttl=5m", "app.place-cache.tll=1m")
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause()
                        .isInstanceOf(UnboundConfigurationPropertiesException.class));
    }

    @Test
    void bindsTtl() {
        runner.withPropertyValues("app.place-cache.ttl=5m").run(context ->
                assertThat(context.getBean(PlaceCacheProperties.class).ttl()).isEqualTo(Duration.ofMinutes(5)));
    }
}
