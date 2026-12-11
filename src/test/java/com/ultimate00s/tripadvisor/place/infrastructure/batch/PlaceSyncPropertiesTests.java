package com.ultimate00s.tripadvisor.place.infrastructure.batch;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.UnboundConfigurationPropertiesException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class PlaceSyncPropertiesTests {

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @EnableConfigurationProperties(PlaceSyncProperties.class)
    static class Config {
    }

    @Test
    void missingOrTooShortLockTtlFailsStartup() {
        runner.run(context -> assertThat(context).hasFailed()
                .getFailure().rootCause().hasMessageContaining("app.place-sync.lock-ttl"));
        for (String ttl : new String[] {"0s", "-1s", "999ms"}) {
            runner.withPropertyValues("app.place-sync.lock-ttl=" + ttl).run(context -> assertThat(context).hasFailed()
                    .getFailure().rootCause().hasMessageContaining("app.place-sync.lock-ttl"));
        }
    }

    @Test
    void unknownKeyFailsStartup() {
        runner.withPropertyValues("app.place-sync.lock-ttl=10m", "app.place-sync.lock-tll=1m")
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause()
                        .isInstanceOf(UnboundConfigurationPropertiesException.class));
    }

    @Test
    void bindsCronAndLockTtl() {
        runner.withPropertyValues("app.place-sync.cron=-", "app.place-sync.lock-ttl=10m").run(context ->
                assertThat(context.getBean(PlaceSyncProperties.class))
                        .isEqualTo(new PlaceSyncProperties("-", Duration.ofMinutes(10))));
        runner.withPropertyValues("app.place-sync.lock-ttl=1s").run(context ->
                assertThat(context.getBean(PlaceSyncProperties.class).lockTtl()).isEqualTo(Duration.ofSeconds(1)));
    }
}
