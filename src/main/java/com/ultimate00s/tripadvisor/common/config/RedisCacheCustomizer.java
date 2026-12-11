package com.ultimate00s.tripadvisor.common.config;

import org.springframework.data.redis.cache.RedisCacheManager.RedisCacheManagerBuilder;

/**
 * 컨텍스트별 Redis 캐시 (이름 · TTL · 키 접두사 · 직렬화) 를 {@link CacheConfig} 의 캐시 매니저에 등록한다.
 * Boot 의 RedisCacheManagerBuilderCustomizer 는 spring-boot-cache 모듈에 있어 의존성 없이 같은 역할을 둔다.
 */
@FunctionalInterface
public interface RedisCacheCustomizer {

    void customize(RedisCacheManagerBuilder builder);
}
