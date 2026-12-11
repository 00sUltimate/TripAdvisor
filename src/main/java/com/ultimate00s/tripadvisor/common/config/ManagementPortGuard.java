package com.ultimate00s.tripadvisor.common.config;

import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * 관리 포트가 메인 포트와 분리되지 않으면 기동을 실패시킨다.
 * /actuator/prometheus 가 permitAll 이라 같은 포트에서는 지표가 그대로 공개된다 (MANAGEMENT_PORT 가 비었거나 8080 인 경우).
 */
@Configuration(proxyBeanMethods = false)
public class ManagementPortGuard {

    ManagementPortGuard(Environment environment) {
        if (ManagementPortType.get(environment) != ManagementPortType.DIFFERENT) {
            throw new IllegalStateException(
                    "management.server.port must differ from server.port: set MANAGEMENT_PORT to a separate port (default 8081)");
        }
    }
}
