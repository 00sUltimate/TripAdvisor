package com.ultimate00s.tripadvisor.common.config;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.springframework.boot.batch.autoconfigure.BatchTransactionManager;
import org.springframework.boot.batch.jdbc.autoconfigure.BatchDataSource;
import org.springframework.boot.flyway.autoconfigure.FlywayDataSource;
import org.springframework.boot.health.contributor.HealthContributor;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.jdbc.health.DataSourceHealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.jdbc.support.JdbcTransactionManager;

/**
 * DB_DIRECT_URL 이 있으면 Flyway 와 Spring Batch 메타 (JobRepository · JobOperator) 만 PgBouncer 를 거치지 않는
 * PostgreSQL 직결 풀을 쓴다. 앱 쿼리 · step 업무 트랜잭션은 기본 (@Primary) DataSource 그대로다. 계정은 앱과 같다.
 */
@Configuration(proxyBeanMethods = false)
@Conditional(DirectDataSourceConfig.DirectUrlPresent.class)
public class DirectDataSourceConfig {

    static final String DIRECT_URL = "DB_DIRECT_URL";
    static final String POOL_NAME = "direct";

    // defaultCandidate = false: 기본 DataSource 자동 구성이 물러나지 않고, 한정자 없는 주입은 앱 풀로 간다.
    @Bean(defaultCandidate = false)
    @FlywayDataSource
    @BatchDataSource
    HikariDataSource directDataSource(Environment environment, JdbcConnectionDetails app) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(environment.getProperty(DIRECT_URL));
        dataSource.setUsername(app.getUsername());
        dataSource.setPassword(app.getPassword());
        dataSource.setPoolName(POOL_NAME);
        // 커넥션 예산: 직결 포트는 태스크당 2 (기획서 "PgBouncer · 커넥션 예산")
        dataSource.setMaximumPoolSize(2);
        return dataSource;
    }

    @Bean(defaultCandidate = false)
    @BatchTransactionManager
    JdbcTransactionManager directTransactionManager(@BatchDataSource DataSource dataSource) {
        return new JdbcTransactionManager(dataSource);
    }

    // 직결 포트만 죽어도 /actuator/health 가 DOWN 이면 ALB · ECS 가 정상 태스크를 내리므로 db 는 앱 풀만 본다.
    // 이 이름의 빈이 있으면 Boot 의 DataSource health 자동 구성 (모든 DataSource 합성) 이 물러난다.
    @Bean
    HealthContributor dbHealthContributor(DataSource appDataSource) {
        return new DataSourceHealthIndicator(appDataSource);
    }

    static class DirectUrlPresent implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            String url = context.getEnvironment().getProperty(DIRECT_URL);
            return url != null && !url.isBlank();
        }
    }
}
