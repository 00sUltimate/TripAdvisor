/**
 * 관광지 조회 결과의 Redis 캐시 구성 (이름 · TTL · 키 접두사 · 직렬화).
 * 캐시할 응답 타입 때문에 application 에 의존하고, 다른 레이어는 이 패키지에 의존하지 않는다.
 */
package com.ultimate00s.tripadvisor.place.infrastructure.cache;
