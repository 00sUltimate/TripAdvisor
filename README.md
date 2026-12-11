# TripAdvisor

Spring Boot 4 + MyBatis + PostgreSQL 기반 관광지 서비스 (Java 27).

## 구조
```
com.ultimate00s.tripadvisor
├── common/error/            # ErrorCode, BusinessException, GlobalExceptionHandler
├── common/config/           # SecurityConfig (JWT 필터 체인), JwtProperties
└── place · member · review · trip/   # 바운디드 컨텍스트 (관광지 · 회원 · 리뷰 · 여행 일정)
    ├── domain/
    ├── application/
    ├── infrastructure/persistence/   # MyBatis Mapper
    ├── infrastructure/external/      # 외부 API ACL (place: data.go.kr)
    ├── infrastructure/batch/         # place 만: data.go.kr → DB 적재 Spring Batch job
    └── presentation/
```

## 레이어 의존 규칙
- `presentation → application → domain ← infrastructure`
- domain 은 Spring · MyBatis 를 import 하지 않는다.
- external 은 data.go.kr 응답 DTO 를 밖으로 내보내지 않고 도메인 모델로 변환한다.
- persistence 는 domain 의 Repository 인터페이스를 MyBatis Mapper 로 구현한다.

## 로컬 실행
```
cp .env.example .env   # JWT_SECRET 을 채운다 (비어 있으면 기동 실패, 생성 방법은 .env.example 주석)
docker compose up --build
curl localhost:8080/healthz
```
지표 (`/actuator/prometheus`) 는 관리 포트 `MANAGEMENT_PORT` (기본 8081) 로만 나간다. 메인 포트에서는 노출되지 않으므로 이 포트는 보안 그룹으로 Prometheus 에만 연다.
compose 는 PostgreSQL 과 함께 관광지 목록 캐시용 Redis 를 띄운다 (앱의 `REDIS_HOST` 는 compose 가 `redis` 로 준다).
외부 Redis 를 쓰면 `REDIS_HOST` · `REDIS_PORT` · `REDIS_PASSWORD` (인증이 없으면 비움) 를 `.env` 에 둔다.
Redis 에 접속할 수 없어도 앱은 캐시 없이 DB 로 조회한다 (fail-open).

운영에서 `DB_URL` 이 PgBouncer (transaction pooling) 를 가리키면 `DB_DIRECT_URL` 에 PgBouncer 가 아닌 PostgreSQL 직결 포트 주소를 반드시 준다. Spring Batch 가 JobExecution 을 만들 때 보내는 SERIALIZABLE 세션 설정이 PgBouncer 에서는 다른 클라이언트의 연결에 남기 때문이다.
Flyway 와 Spring Batch 메타데이터만 이 직결 풀 (최대 2, 계정은 `DB_USERNAME` · `DB_PASSWORD`) 을 쓰고, 비워 두면 모두 `DB_URL` 하나로 동작한다.
앱 연결은 `prepareThreshold=0` 을 설정으로 주므로 `DB_URL` 에 `prepareThreshold` 파라미터를 넣지 않는다 (URL 파라미터가 설정보다 우선한다).

## 테스트
Docker 가 필요하다 (Testcontainers 가 PostgreSQL 과 Redis 를 띄운다). JDK 27 환경에서:
```
./mvnw -B verify
```

## Java 버전 올리기
1. `pom.xml` 의 `<java.version>` 을 바꾼다.
2. `Dockerfile` 의 `ARG JAVA_VERSION` 을 같은 값으로 바꾼다 (테스트용 maven 컨테이너 태그도 맞춘다).
