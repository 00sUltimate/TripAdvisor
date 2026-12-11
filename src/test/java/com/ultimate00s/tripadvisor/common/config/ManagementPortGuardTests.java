package com.ultimate00s.tripadvisor.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ManagementPortGuardTests {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ManagementPortGuard.class);

    @Test
    void failsWhenManagementPortIsEmptyOrSameAsServerPort() {
        for (String managementPort : new String[] {"", "8080"}) {
            runner.withPropertyValues("server.port=8080", "management.server.port=" + managementPort)
                    .run(context -> assertThat(context).hasFailed().getFailure()
                            .hasRootCauseInstanceOf(IllegalStateException.class)
                            .rootCause().hasMessageContaining("MANAGEMENT_PORT"));
        }
    }

    @Test
    void startsWhenManagementPortDiffersOrIsRandom() {
        for (String managementPort : new String[] {"8081", "0"}) {
            runner.withPropertyValues("server.port=8080", "management.server.port=" + managementPort)
                    .run(context -> assertThat(context).hasNotFailed());
        }
    }
}
