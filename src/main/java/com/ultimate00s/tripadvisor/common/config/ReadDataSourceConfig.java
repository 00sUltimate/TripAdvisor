package com.ultimate00s.tripadvisor.common.config;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.context.properties.ConfigurationProperties;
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
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;

/**
 * DB_READ_URL 이 있으면 readOnly 트랜잭션만 읽기 풀 (복제본) 로 보낸다. 쓰기 트랜잭션과 트랜잭션 밖의 쿼리는
 * 기본 DataSource 그대로다. 계정은 앱과 같다. 읽기 풀 장애 때 쓰기 쪽으로 돌리지 않는다.
 */
@Configuration(proxyBeanMethods = false)
@Conditional(ReadDataSourceConfig.ReadUrlPresent.class)
public class ReadDataSourceConfig {

    static final String READ_URL = "DB_READ_URL";
    static final String POOL_NAME = "read";
    private static final String READ_BEAN = "readDataSource";
    private static final long CONNECTION_TIMEOUT_MS = 3_000;

    // defaultCandidate = false: 기본 DataSource 자동 구성이 물러나지 않고, 한정자 없는 주입은 앱 DataSource 로 간다.
    // 앱 풀과 같은 hikari 설정 (prepareThreshold=0) 을 바인딩한다. 읽기 주소도 PgBouncer 를 거친다.
    @Bean(name = READ_BEAN, defaultCandidate = false)
    @ConfigurationProperties("spring.datasource.hikari")
    HikariDataSource readDataSource(Environment environment, JdbcConnectionDetails app) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(environment.getProperty(READ_URL));
        dataSource.setUsername(app.getUsername());
        dataSource.setPassword(app.getPassword());
        dataSource.setPoolName(POOL_NAME);
        // 라우팅 프록시는 읽기 풀 연결에 readOnly 를 걸지 않는다. 읽기 주소가 주 노드로 전환된 동안에도 쓰기를 거부하게 한다.
        dataSource.setReadOnly(true);
        // 복제본이 없어도 풀을 만들고 뒤에서 재접속한다. 기본값이면 접속 시도가 락을 쥔 채 요청을 한 줄로 세운다.
        dataSource.setInitializationFailTimeout(-1);
        // 기본 30초면 복제본 장애 때 읽기 요청이 요청 스레드를 다 잡아 쓰기까지 막는다.
        dataSource.setConnectionTimeout(CONNECTION_TIMEOUT_MS);
        return dataSource;
    }

    // DataSource 빈을 새로 정의하면 자동 구성 (JdbcConnectionDetails 포함) 이 물러나므로 만들어진 앱 풀을 감싼다.
    // 트랜잭션 시작 때는 연결을 잡지 않고 첫 SQL 에서 readOnly 여부로 풀을 고른다.
    @Bean
    static BeanPostProcessor readRoutingPostProcessor(BeanFactory beanFactory) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (!"dataSource".equals(beanName)) {
                    return bean;
                }
                LazyConnectionDataSourceProxy routing = new LazyConnectionDataSourceProxy();
                routing.setTargetDataSource((DataSource) bean);
                routing.setReadOnlyDataSource(beanFactory.getBean(READ_BEAN, DataSource.class));
                return routing;
            }
        };
    }

    // 복제본만 죽어도 /healthz 가 DOWN 이면 정상 태스크가 내려가므로 db 는 앱 풀만 본다.
    // DB_DIRECT_URL 이 있으면 DirectDataSourceConfig 의 같은 이름 빈이 이 일을 한다.
    @Bean
    @Conditional(DirectUrlAbsent.class)
    HealthContributor dbHealthContributor(DataSource appDataSource) {
        return new DataSourceHealthIndicator(appDataSource);
    }

    static class DirectUrlAbsent extends DirectDataSourceConfig.DirectUrlPresent {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return !super.matches(context, metadata);
        }
    }

    static class ReadUrlPresent implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            String url = context.getEnvironment().getProperty(READ_URL);
            return url != null && !url.isBlank();
        }
    }
}
