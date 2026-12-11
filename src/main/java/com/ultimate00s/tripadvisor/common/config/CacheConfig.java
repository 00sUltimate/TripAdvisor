package com.ultimate00s.tripadvisor.common.config;

import io.lettuce.core.ClientOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/**
 * Redis 캐시 공통 설정. 캐시별 TTL · 키 · 직렬화는 각 컨텍스트가 {@link RedisCacheCustomizer} 로 등록한다.
 * Redis 오류는 로그만 남기고 원본 조회로 계속한다 (fail-open).
 */
@Configuration
// 캐시 적중 시 읽기 전용 트랜잭션 (DB 커넥션) 을 열지 않도록 트랜잭션 advice (기본 LOWEST) 바로 바깥에 둔다.
// 더 바깥 (HIGHEST) 이면 메서드 보안 등 다른 advice 를 건너뛰고 캐시가 응답할 수 있다.
@EnableCaching(order = Ordered.LOWEST_PRECEDENCE - 1)
public class CacheConfig implements CachingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(CacheConfig.class);

    @Bean
    RedisCacheManager cacheManager(
            RedisConnectionFactory connectionFactory, ObjectProvider<RedisCacheCustomizer> customizers) {
        // Lettuce 기본값인 비동기 쓰기는 put 실패를 CacheErrorHandler 로 넘기지 않아 로그 없이 사라진다.
        RedisCacheWriter writer = RedisCacheWriter.create(connectionFactory, writes -> writes.immediateWrites());
        // 등록되지 않은 캐시 이름은 기본 설정 (TTL 없음 · JDK 직렬화) 으로 조용히 만들지 않고 실패시킨다.
        RedisCacheManager.RedisCacheManagerBuilder builder = RedisCacheManager.builder(writer)
                .disableCreateOnMissingCache();
        customizers.orderedStream().forEach(customizer -> customizer.customize(builder));
        return builder.build();
    }

    // 끊긴 연결에 보낸 명령을 재연결까지 큐에 쌓아 두면 Redis 장애 동안 요청마다 timeout 만큼 지연된다. 즉시 실패시킨다.
    @Bean
    LettuceClientOptionsBuilderCustomizer rejectCommandsWhileDisconnected() {
        return options -> options.disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new FailOpenCacheErrorHandler();
    }

    /** 캐시는 성능 최적화일 뿐이라 Redis 장애 · 역직렬화 실패가 조회 실패로 번지지 않게 한다. */
    static class FailOpenCacheErrorHandler implements CacheErrorHandler {

        @Override
        public void handleCacheGetError(RuntimeException e, Cache cache, Object key) {
            warn("get", cache, key, e);
        }

        @Override
        public void handleCachePutError(RuntimeException e, Cache cache, Object key, Object value) {
            warn("put", cache, key, e);
        }

        @Override
        public void handleCacheEvictError(RuntimeException e, Cache cache, Object key) {
            warn("evict", cache, key, e);
        }

        @Override
        public void handleCacheClearError(RuntimeException e, Cache cache) {
            warn("clear", cache, "*", e);
        }

        private static void warn(String operation, Cache cache, Object key, RuntimeException e) {
            log.warn("Cache {} failed, falling back to source: cache={} key={} error={}: {}",
                    operation, cache.getName(), key, e.getClass().getName(), e.getMessage());
        }
    }
}
