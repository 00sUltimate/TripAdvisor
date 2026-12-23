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
`DB_READ_URL` 에 읽기 복제본 주소 (PgBouncer 경유 가능, 계정은 `DB_URL` 과 같다) 를 주면 `@Transactional(readOnly = true)` 조회만 그 주소의 읽기 풀 (`read`) 로 가고, 쓰기 트랜잭션과 트랜잭션 밖의 쿼리는 `DB_URL` 로 간다. 비워 두면 모두 `DB_URL` 이다.
읽기 풀의 연결 수명은 5분이라 (`spring.datasource.hikari.max-lifetime` 은 앱 풀에만 적용된다), 읽기 주소 뒤의 대상이 바뀌면 기존 읽기 연결은 약 5분 안에 새 대상으로 옮겨 간다.
일정 상세 (`GET /api/v1/plans/{id}`) 는 편집의 기준이라 주 노드에서 읽는다. 복제 지연으로 옛 내용을 받아 수정하면 방금 추가한 항목이 지워지기 때문이다. 그 밖의 readOnly 조회 (관광지 · 지역) 에는 복제 지연만큼 방금 쓴 데이터가 보이지 않을 수 있다.
읽기 주소가 죽으면 readOnly 조회만 실패하고 (주 DB 로 자동 재시도하지 않는다) 기동 · 쓰기 · `/healthz` 는 동작한다. 실패하는 읽기는 요청당 약 1초를 기다린다 (PgBouncer 는 살아 있고 복제본만 죽었으면 이미 맺은 연결을 검사하는 처음 몇 건은 약 5초).
그동안 요청 스레드를 잡으므로 읽기 부하가 매우 크면 (스레드 200개 / 대기 1초 = 초당 약 200건) 쓰기와 `/healthz` 도 밀린다.
앱 연결은 `prepareThreshold=0` 을 설정으로 주므로 `DB_URL` · `DB_READ_URL` 에 `prepareThreshold` 파라미터를 넣지 않는다 (URL 파라미터가 설정보다 우선한다).

## 테스트
Docker 가 필요하다 (Testcontainers 가 PostgreSQL 과 Redis 를 띄운다). JDK 27 환경에서:
```
./mvnw -B verify
```

## Java 버전 올리기
1. `pom.xml` 의 `<java.version>` 을 바꾼다.
2. `Dockerfile` 의 `ARG JAVA_VERSION` 을 같은 값으로 바꾼다 (테스트용 maven 컨테이너 태그도 맞춘다).

## ECR 배포 (CD)

`.github/workflows/cd-ecr.yml` 이 `main` push (PR 머지) 와 수동 실행 (`workflow_dispatch`) 때 루트 `Dockerfile` 로 WAS 이미지를 빌드해 Amazon ECR 에 올린다. 배포 실행은 `concurrency` 로 직렬화된다. 서드파티 액션 없이 러너의 aws CLI 만 쓴다.

- **secret 3개** (저장소 Settings › Secrets): `AWS_ACCESS_KEY_ID` · `AWS_SECRET_ACCESS_KEY` · `AWS_REGION`. 하나라도 비면 첫 단계에서 `::error::` 로 실패한다.
- **리포 이름**: `tripadvisor/was-api`, 태그는 커밋 SHA 와 `latest` 둘 다. 이미지 URI 는 `<계정>.dkr.ecr.<리전>.amazonaws.com/tripadvisor/was-api:<태그>`. 워크플로는 리포를 만들지 않는다 (Terraform 이 미리 만든다).
- **리포 태그 불변성은 MUTABLE** 이어야 한다. `latest` 를 매번 덮어쓰기 때문이다.
- **IAM 최소 권한** (`sts:GetCallerIdentity` 는 권한이 필요 없다):
  - `ecr:GetAuthorizationToken` — 리소스 `*`
  - `ecr:BatchCheckLayerAvailability` · `ecr:InitiateLayerUpload` · `ecr:UploadLayerPart` · `ecr:CompleteLayerUpload` · `ecr:PutImage` · `ecr:BatchGetImage` — 리소스 `arn:aws:ecr:<region>:<account>:repository/tripadvisor/was-api`
- **main 에서만 실행된다.** 다른 브랜치에서 수동 실행하면 잡을 건너뛴다.
- **`latest` 는 push 시점에 main head 인 커밋일 때만 갱신된다.** 재실행이나 옛 커밋 실행이 `latest` 를 과거로 돌리지 않는다. 연속 push 하면 중간 pending run 은 취소되므로 중간 커밋의 SHA 태그는 생기지 않을 수 있다.
- 이미지는 러너 아키텍처 (linux/amd64) 로 빌드된다. ECS Fargate 태스크 정의의 `runtimePlatform` 은 `X86_64` 여야 한다.
- 레지스트리 주소의 계정 ID 가 공개 저장소의 Actions 로그에 보인다. AWS 는 계정 ID 를 비밀로 보지 않는다.
- CD 는 main 의 Test 를 기다리지 않는다. PR 단계의 Build · Test 통과가 머지 조건이다. 다만 룰셋이 머지 전 최신 main 반영을 강제하지 않으므로 (strict 꺼짐) 머지 결과 커밋 자체는 테스트를 거치지 않은 채 올라갈 수 있다.
- 어떤 커밋의 run 이 실패하거나 (`[skip ci]` 등으로) 생기지 않으면 `latest` 는 그 전 커밋에 머문다. 실패한 run 을 재실행하거나 다음 머지로 갱신된다. Maven Central 일시 오류 (429 등) 로 빌드가 실패하면 재실행한다.
- ECS 태스크 정의 갱신 · 서비스 재배포는 하지 않는다.
