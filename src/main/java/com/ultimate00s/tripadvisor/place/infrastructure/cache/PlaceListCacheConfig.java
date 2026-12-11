package com.ultimate00s.tripadvisor.place.infrastructure.cache;

import com.ultimate00s.tripadvisor.common.config.RedisCacheCustomizer;
import com.ultimate00s.tripadvisor.place.application.PlacePage;
import com.ultimate00s.tripadvisor.place.application.PlaceQueryService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.databind.json.JsonMapper;

/** 관광지 목록 조회 캐시 (명세 F02). 키는 {@code places:list:<질의 해시>}, TTL 은 app.place-cache.ttl. */
@Configuration
@EnableConfigurationProperties(PlaceCacheProperties.class)
public class PlaceListCacheConfig {

    @Bean
    RedisCacheCustomizer placeListCache(JsonMapper jsonMapper, PlaceCacheProperties properties) {
        // 타입을 고정한 serializer 라 JSON 에 클래스 정보를 싣지 않고 임의 클래스를 역직렬화하지 않는다.
        RedisCacheConfiguration placeList = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(properties.ttl())
                // 기본 접두사는 "이름::" 이라 명세의 places:list:{해시} 에 맞춘다.
                .computePrefixWith(name -> name + ":")
                .serializeValuesWith(SerializationPair.fromSerializer(
                        new JacksonJsonRedisSerializer<>(jsonMapper, PlacePage.class)));
        return builder -> builder.withCacheConfiguration(PlaceQueryService.LIST_CACHE, placeList);
    }
}
