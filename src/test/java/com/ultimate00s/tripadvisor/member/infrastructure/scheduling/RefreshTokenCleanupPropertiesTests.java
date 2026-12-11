package com.ultimate00s.tripadvisor.member.infrastructure.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.UnboundConfigurationPropertiesException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class RefreshTokenCleanupPropertiesTests {

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @EnableConfigurationProperties(RefreshTokenCleanupProperties.class)
    static class Config {
    }

    @Test
    void missingCronFailsStartup() {
        runner.run(context -> assertThat(context).hasFailed()
                .getFailure().rootCause().hasMessageContaining("app.refresh-token-cleanup.cron"));
    }

    @Test
    void unknownKeyFailsStartup() {
        runner.withPropertyValues("app.refresh-token-cleanup.cron=-", "app.refresh-token-cleanup.cro=x")
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause()
                        .isInstanceOf(UnboundConfigurationPropertiesException.class));
    }

    @Test
    void bindsCron() {
        runner.withPropertyValues("app.refresh-token-cleanup.cron=-").run(context ->
                assertThat(context.getBean(RefreshTokenCleanupProperties.class).cron()).isEqualTo("-"));
    }
}
