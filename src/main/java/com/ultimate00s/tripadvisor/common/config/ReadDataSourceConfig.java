package com.ultimate00s.tripadvisor.common.config;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.apache.ibatis.exceptions.PersistenceException;
import org.mybatis.spring.SqlSessionTemplate;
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
import org.springframework.jdbc.support.SQLErrorCodesFactory;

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
    private static final long CONNECTION_TIMEOUT_MS = 1_000;
    private static final long MAX_LIFETIME_MS = 300_000;

    // defaultCandidate = false: 기본 DataSource 자동 구성이 물러나지 않고, 한정자 없는 주입은 앱 DataSource 로 간다.
    // 앱 풀과 같은 hikari 설정 (prepareThreshold=0) 을 바인딩한다. 읽기 주소도 PgBouncer 를 거친다.
    @Bean(name = READ_BEAN, defaultCandidate = false)
    @ConfigurationProperties("spring.datasource.hikari")
    HikariDataSource readDataSource(Environment environment, JdbcConnectionDetails app) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(environment.getProperty(READ_URL));
        dataSource.setUsername(app.getUsername());
        dataSource.setPassword(app.getPassword());
        return dataSource;
    }

    // DataSource 빈을 새로 정의하면 자동 구성 (JdbcConnectionDetails 포함) 이 물러나므로 만들어진 앱 풀을 감싼다.
    // 트랜잭션 시작 때는 연결을 잡지 않고 첫 SQL 에서 readOnly 여부로 풀을 고른다. 단 프록시의 첫 getConnection() 은
    // autoCommit · 격리 수준의 기본값을 알아내려고 앱 풀에서 연결을 한 번 빌린다.
    @Bean
    static BeanPostProcessor readRoutingPostProcessor(BeanFactory beanFactory) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof SqlSessionTemplate template) {
                    initExceptionTranslator(template);
                }
                if (!"dataSource".equals(beanName)) {
                    return bean;
                }
                HikariDataSource read = beanFactory.getBean(READ_BEAN, HikariDataSource.class);
                // 아래 값은 spring.datasource.hikari.* 바인딩이 덮지 못하게 바인딩이 끝난 여기서 정한다.
                read.setPoolName(POOL_NAME);
                // 라우팅 프록시는 읽기 풀 연결에 readOnly 를 걸지 않는다. 읽기 주소가 주 노드로 전환된 동안에도 쓰기를 거부하게 한다.
                read.setReadOnly(true);
                // 복제본이 없어도 풀을 만들고 뒤에서 재접속한다. 기본값이면 접속 시도가 락을 쥔 채 요청을 한 줄로 세운다.
                read.setInitializationFailTimeout(-1);
                // 실패하는 읽기가 이 시간만큼 요청 스레드를 잡는다. 기본 30초면 적은 읽기 부하로도 쓰기 · /healthz 가 밀린다.
                read.setConnectionTimeout(CONNECTION_TIMEOUT_MS);
                // Nginx 는 새 TCP 연결마다 복제본 · 주 DB 를 고르므로, 연결 수명이 복제본 기동 · 중단 뒤 읽기가 넘어가는 시간의 상한이다.
                read.setMaxLifetime(MAX_LIFETIME_MS);
                LazyConnectionDataSourceProxy routing = new LazyConnectionDataSourceProxy();
                routing.setTargetDataSource((DataSource) bean);
                routing.setReadOnlyDataSource(read);
                return routing;
            }
        };
    }

    // 변환기는 첫 SQL 오류 때 잠금을 쥔 채 그 연결로 DB 종류를 알아낸다. 죽은 읽기 풀이면 다른 요청의 오류 변환까지 기다리므로
    // 기동 때 연결 없이 정해 둔다. 팩토리 캐시는 soft 참조라 등록만으로는 GC 에 사라질 수 있어, 변환을 한 번 돌려 변환기가 쥐게 한다.
    private static void initExceptionTranslator(SqlSessionTemplate template) {
        SQLErrorCodesFactory.getInstance().registerDatabase(
                template.getConfiguration().getEnvironment().getDataSource(), "PostgreSQL");
        template.getPersistenceExceptionTranslator().translateExceptionIfPossible(
                new PersistenceException(new SQLException("Exception translator warm-up")));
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
