/**
 * data.go.kr → DB 적재용 Spring Batch job 자리. 외부 응답은 external 의 ACL 을 거쳐 도메인 모델로 받는다.
 * domain 의 Repository 인터페이스로 저장하며, 다른 레이어는 이 패키지에 의존하지 않는다.
 */
package com.ultimate00s.tripadvisor.place.infrastructure.batch;
