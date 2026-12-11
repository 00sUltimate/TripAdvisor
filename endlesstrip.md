# PROJECT_SPEC.md — Endless Trip (AIOps 를 통한 실시간 클라우드 최적화 여행 Agent)

> **문서 성격**: 본 문서는 Endless Trip 프로젝트의 단일 진실 공급원(SSOT, Single Source of Truth)입니다.
>
> **작성 원칙**: 요구사항 변경 또는 구현 중 스펙 누락이 발견되면 코드를 바로 고치지 않고 본 문서를 먼저 수정(Spec-First)한 뒤 구현에 반영합니다.
>
> **문서 상태**: `Draft (AI 명세 리뷰 2회 · 팀 결정 반영)` · 최종 수정일: 2026-12-10
>
> **표기**: `[가정]` 은 팀 합의 전 임시로 정한 값입니다. 합의되면 표기를 지우고 확정합니다. 팀 결정 내용과 남은 미결 항목은 `5-1` 에 모았습니다.

---

## 0. 프로젝트 개요

- **서비스명**: Endless Trip (엔드리스 트립)
- **한 줄 소개**: 공공데이터 기반 여행 서비스와, 그 서비스를 끊김 없이 운영하기 위해 인프라를 스스로 최적화하는 AIOps Agent
- **타깃 사용자**
  - 서비스 사용자: 관광지를 지도에서 찾고 리뷰를 참고해 일정을 짜는 국내 여행객
  - 운영 사용자: 소규모 팀으로 클라우드 비용과 가용성을 함께 관리해야 하는 운영자 (본 팀)
- **해결하려는 문제**
  - 여행 서비스 트래픽은 주말·연휴·축제 시즌에 몰리고 평일 새벽에는 거의 없습니다. 정적 용량으로는 피크에 장애가 나거나 평시에 비용이 낭비됩니다.
  - 관리형 서비스 (RDS · ElastiCache · NAT Gateway · 관리형 모니터링) 는 소규모 팀에게 고정 비용 부담이 큽니다.
  - 단순 임계값 오토 스케일링은 "왜 느린가" 를 구분하지 못합니다. WAS 부족인지 DB 병목인지에 따라 대응이 달라야 합니다.
- **핵심 해결책**
  1. **여행 서비스**: 한국관광공사 TourAPI 관광지 데이터를 Spring Batch 로 적재하고, 카카오맵 위에서 탐색 · 리뷰 · 여행 일정 기능을 제공합니다.
  2. **AIOps Agent**: Prometheus 리소스 지표와 ALB 트래픽 라우팅 지표를 종합하는 결정적 알고리즘이 임계값 초과를 감지합니다. **임계값을 넘은 대상에 대해서만** AI 를 트리거합니다. AI 는 최적화 여부와 방향 (오토 스케일링 · DB 락다운) 을 판단하고, 가드레일을 통과한 조치만 인프라에 적용합니다. 적용 대상 서비스는 허용 목록 (`1-9`) 으로 제한합니다.
  3. **비용 절감**: 관리형 서비스 대신 EC2 자체 운영 (NAT · DB · 캐시 · 커넥션 풀러 · 모니터링 · AI) 으로 고정 비용을 낮춥니다. AI 는 상시 호출하지 않고 임계값 초과 시에만 호출합니다.
- **프로젝트 기간**: 2026-12-10 시작, 고정 마감 없이 빠르게 진행합니다. 목표 일정은 `6` 장 (주말 · 공휴일 제외 영업일 기준)
- **팀**: 2인 (jiho · juhyun) 공동 작업, 역할 구분 없음

### 0-1. 페르소나 및 핵심 시나리오

| 구분 | 페르소나 | 목표 | 불편 |
| :--- | :--- | :--- | :--- |
| `P1` | 28세 직장인 여행객. 연휴마다 국내 여행을 계획 | 지도에서 관광지를 보고 리뷰를 참고해 일자별 일정을 빠르게 짠다 | 연휴 직전 접속이 몰리면 여행 앱이 느려지거나 오류가 난다 |
| `P2` | 2인 팀의 운영 담당 | 트래픽 변화에 자동으로 대응하면서 클라우드 비용을 최소화한다 | 새벽 알림 대응, 과다 프로비저닝 비용, 원인 파악에 드는 시간 |

| 시나리오 | 흐름 | 관련 기능 |
| :---: | :--- | :--- |
| `SC1` 일정 만들기 | `P1` 이 지역·콘텐츠 유형으로 관광지 탐색 → 지도에서 위치 확인 → 리뷰 확인 → `[일정에 추가]` 로 내 일정과 일차를 골라 추가 → 내 일정에서 확인 | `F02` `F03` `F04` `F05` |
| `SC2` 트래픽 급증 | 연휴 전날 저녁 요청 급증 → WAS 응답 지연 p95 · 대상당 요청 수가 임계값 초과, PgBouncer 대기 없음 → AI 가 "WAS 부족" 으로 판단 → ECS 태스크 2→4 스케일 아웃 → 2분 안정화 + 5분 관찰 후 정상화 확인 (`SUCCEEDED`) | `A01` ~ `A05` `A07` |
| `SC3` DB 병목 | 응답 지연이 늘지만 WAS CPU 는 여유, PgBouncer 대기 클라이언트 증가 → 기본 정책도 스케일 아웃을 고르지 않음 (PgBouncer 대기 > 0) → AI 가 "DB 병목, WAS 증설 무효" 로 판단 → DB 락다운 L1 (커넥션 제한) → 관찰 구간에서 PG 락 대기 · PG CPU · WAS p95 가 개선되지 않으면 L1 결정은 `ESCALATED`, 가드레일 통과 시 L2 (비핵심 쓰기 차단) 로 자동 상향 → 지표 회복 10분 유지 후 해제. (앞서 WAS 증설이 먼저 실행됐다면 그 결정은 롤백하지 않고 `ESCALATED` 로 닫히고 DB 원인으로 재진단됨) | `A01` ~ `A04` `A06` `A07` |
| `SC3` 이어서: L3 권고 | L2 로도 락 대기가 줄지 않으면 Agent 는 L3 (DB 일시정지) 를 **실행하지 않고** 결정 `MANUAL_ACTION_REQUIRED` 로 운영자에게 알림 → `P2` 가 `S07` 에서 런북을 열어 Bastion 에서 PgBouncer `PAUSE` / `RESUME` 을 수동 실행 → `S07` 에서 `[조치 완료 표시]` (`MANUAL_DONE`) | `A06` `A08` |

---

## 1. 요구사항 정의 및 인수 조건 (AC)

### 1-1. 기능 목록 및 우선순위 (MoSCoW)

#### 여행 서비스 (`F`)

| 기능 ID | 우선순위 | 기능명 | 대상 액터 | 비고 |
| :---: | :---: | :--- | :--- | :--- |
| `F01` | `[Must]` | 회원가입 / 로그인 / 토큰 갱신 / 로그아웃 (JWT) | 비회원, 회원 | 회원 전용 기능 접근 제어. `ADMIN` 은 환경변수 부트스트랩 |
| `F02` | `[Must]` | 관광지 탐색 (지역 · 콘텐츠 유형 · 키워드) 및 지도 표시 | 비회원, 회원 | 좌표 제공 → FE 가 카카오맵에 표시 |
| `F03` | `[Must]` | 관광지 상세 조회 | 비회원, 회원 | 개요 · 주소 · 대표 이미지 · 리뷰 요약 |
| `F04` | `[Must]` | 관광지 리뷰 작성 / 조회 / 수정 / 삭제 | 회원 (조회는 비회원 포함) | `F03` 선택 확장 (`«extend»`) |
| `F05` | `[Must]` | 여행 일정 생성 / 조회 / 수정 / 삭제, 상세 화면에서 일정에 관광지 추가 | 회원 | 관광지를 일차별로 배치 |
| `F06` | `[Must]` | 관광지 데이터 적재 배치 | 시스템 (스케줄러) | TourAPI → PostgreSQL, Spring Batch |
| `F07` | `[Could]` | 관광지 사진 갤러리 (관광사진정보 API) | 비회원, 회원 | 대표 이미지 외 추가 사진. **AC 생략 (Could)** |
| `-` | `[Won't]` | 공지사항 · 공유게시판 · 핫플레이스 등록 · 뉴스 크롤링 · 날씨 · 전기차 충전소 · 일정 공유 · 경로 최적화 | `-` | **구현 범위 제외 (과잉 구현 금지)** |

#### AIOps Agent (`A`)

| 기능 ID | 우선순위 | 기능명 | 대상 액터 | 비고 |
| :---: | :---: | :--- | :--- | :--- |
| `A01` | `[Must]` | 리소스 · 트래픽 지표 수집 | 시스템 (Prometheus) | 노드 · WAS (Micrometer) · DB · ALB · ECS 지표 |
| `A02` | `[Must]` | 임계값 알고리즘 기반 이상 감지 및 AI 트리거 | 시스템 | 임계값을 넘은 대상에 대해서만 AI 호출 |
| `A03` | `[Must]` | AI 최적화 판단 (여부 · 방향 · 파라미터) | 시스템 (AI), 외부 LLM API | 구조화 JSON 출력 |
| `A04` | `[Must]` | 가드레일 검증 (대상 서비스 제한 · 범위 · 쿨다운 · 전역 뮤텍스) | 시스템 | `A03` 필수 포함 (`«include»`) |
| `A05` | `[Must]` | 최적화 실행: 오토 스케일링 (ECS Fargate WAS) | 시스템, AWS API | 스케일 아웃 (축소는 `A10`) |
| `A06` | `[Must]` | 최적화 실행: DB 락다운 (단계적 DB 보호) | 시스템, 운영자 (L3 수동 런북) | L1 커넥션 제한 · L2 비핵심 쓰기 차단 자동, L3 DB 일시정지는 **권고만** (운영자 수동 실행) |
| `A07` | `[Must]` | 실행 후 검증 및 롤백 · 단계 상향 | 시스템 | `A05`, `A06` 필수 포함 (`«include»`) |
| `A08` | `[Must]` | AIOps 콘솔: 현재 상태 · 이벤트 · 결정 이력 조회, 승인 · 롤백 · 수동 조치 완료 표시, 실행 모드 전환 | 운영자 | 감사 로그 겸용 |
| `A09` | `[Should]` | AIOps 정책 편집 · 버전 되돌리기 | 운영자 | `A08` 선택 확장 (`«extend»`) |
| `A10` | `[Should]` | 저부하 시 비용 최적화 스케일 인 | 시스템 | `A05` 의 축소 방향 (`«extend»`). **AC 생략 (Should)**, 판정 · 롤백 규칙은 `1-10` 에 있음 |
| `A11` | `[Could]` | PostgreSQL 읽기 복제본 스케일 | 시스템 | 복제 자동화 선행 필요. **AC 생략 (Could)** |
| `A12` | `[Could]` | 외부 알림 (Slack 등) | 운영자 | 결정 · 실행 · 롤백 통지. **AC 생략 (Could)** |
| `-` | `[Won't]` | AI 에 의한 리소스 생성·삭제, 네트워크 · 보안 그룹 · IAM 변경, ML 모델 학습 기반 예측 스케일링, 멀티 리전, L3 자동 실행 | `-` | **구현 범위 제외 (안전상 금지)** |

### 1-2. 비기능 요구사항

| 번호 | 분류 | 요구사항명 | 요구사항 상세 | 우선순위 |
| :---: | :--- | :--- | :--- | :---: |
| `NF1` | 정확성 | 공공데이터 정확성 | TourAPI 원본 식별자 (`contentid`) 를 그대로 키로 쓰고, 배치는 변경분만 갱신 (`areaBasedSyncList2` · `modifiedtime` 기준). 비공개 전환 항목은 삭제하지 않고 `is_visible=false`. 적재 실패 건은 건너뛰지 않고 실패 기록 | `[Must]` |
| `NF2` | 가용성 | 서비스 가용성 · 복구 목표 | 서비스 API 월 가용성 `[가정]` 99.5% (계획 점검 제외). WAS 최소 2 태스크 유지, 스케일 인으로도 최소치 미만 불가. AIOps Agent 장애 시에도 서비스는 마지막 용량으로 계속 동작 (Fail-Static), 조치는 수동 런북 (Bastion). DB 계층 TCP 프록시 Nginx 는 단일 장애점이므로 EC2 auto-recovery 로 복구 (`4-0`). 자체 운영 DB 복구 목표 `[가정]`: PostgreSQL RPO 15분 (WAL 아카이브 → S3) · RTO 1시간, MongoDB (AIOps 감사) RPO 24시간 (일 1회 백업) · RTO 1시간. Redis 는 재생성 가능한 데이터만 둠 (RPO 해당 없음) | `[Must]` |
| `NF3` | 효율성 | 응답성 | 평상 부하에서 조회 API p95 500ms 이내 | `[Must]` |
| `NF4` | 효율성 | AIOps 반응 시간 | 임계값 초과 감지 → AI 판단 완료 30초 이내 → (승인이 필요 없는 결정에 한해) 실행 시작 60초 이내. AI 30초 초과 시 결정적 기본 정책으로 대체 | `[Must]` |
| `NF5` | 안전성 | 실행 범위 통제 | 허용 대상 · 허용 조치 · 범위 밖 실행 0건. 모든 결정 · 실행 · 롤백을 감사 로그에 100% 기록. 감사 기록 저장이 실패하면 실행하지 않음 (fail-closed) | `[Must]` |
| `NF6` | 비용 | 비용 효율 | 표시된 구성요소는 관리형 서비스 대신 EC2 자체 운영. AI 호출은 시간당 상한 (`[가정]` 20회) 과 이벤트 중복 제거로 제한 | `[Must]` |
| `NF7` | 보안 | 접근 통제 | 앱 · DB · AI 는 Private subnet, 운영 접근은 Bastion 경유만. 비밀값 (JWT 서명키 · 웹훅 토큰 · DB 비밀번호 · LLM 키) 은 SSM Parameter Store, Agent IAM 은 허용 조치만 가능한 최소 권한. `/internal/*` 경로는 ALB 에 노출하지 않음. 외부 LLM API 로 보내는 입력 (인프라 지표 포함, NAT 경유) 에서는 전송 전 비밀값 · 식별 정보 (회원 정보 · 내부 호스트명 · IP · 키) 를 제외 | `[Must]` |
| `NF8` | 관측성 | 추적 가능성 | 모든 AIOps 결정은 AI 입력 원문 (비밀값 제외) · AI 출력 · 가드레일 판정 · 실행 결과를 함께 저장하고 Grafana 주석으로 표시 | `[Should]` |
| `NF9` | UX | 사용자 편의성 | 사전 지식 없이 지도 · 목록만으로 탐색 가능. DB 락다운 L2 중 쓰기 차단 시 사용자에게 재시도 안내 | `[Should]` |

### 1-3. 핵심 기능 상세 명세: `[F01]` 회원가입 / 로그인 (JWT) `[Must]`

- **대상 액터**: 비회원, 회원
- **관련 API**: `POST /api/v1/members`, `POST /api/v1/auth/login`, `POST /api/v1/auth/refresh`, `POST /api/v1/auth/logout`, `GET /api/v1/members/me`
- **관련 화면**: `[S01]` 로그인 · 회원가입 화면

#### 인수 조건 (Acceptance Criteria)
- **Given**: 비회원이 이메일 (`traveler@example.com`), 비밀번호 (8~64자, UTF-8 72바이트 이하 — BCrypt 한도), 닉네임 (1~30자) 을 입력
- **When**: 회원가입 후 로그인 요청
- **Then (정상)**:
  - 회원가입은 `201 Created`, 이메일은 소문자로 정규화해 저장, 비밀번호는 BCrypt 해시로만 저장
  - 로그인은 `200 OK` 와 `accessToken` (JWT, 30분) · `refreshToken` (불투명 랜덤 값, 14일) 반환
  - `accessToken` 은 `sub` (memberId) 와 `role` (`USER` | `ADMIN`) claim 을 담고, SSM 의 서명키로 서명. AIOps Agent 도 같은 서명키로 검증하고 `role` claim 으로 `ADMIN` 을 판정
  - 토큰 갱신 시 기존 refresh 토큰은 폐기되고 새 토큰 쌍 발급 (Rotation)
  - DB 에는 refresh 토큰의 SHA-256 해시만 저장
  - `ADMIN` 계정은 가입 API 로 만들지 않음. 최초 기동 시 1회 환경변수 (`[가정]` `ADMIN_EMAIL` · `ADMIN_PASSWORD`, SSM 주입) 로 부트스트랩하고, 같은 이메일이 이미 있으면 아무것도 하지 않음
- **Then (예외)**:
  - 이메일 중복 → `409 Conflict` (`ERR_EMAIL_DUPLICATED`)
  - 형식 오류 (이메일 · 비밀번호 길이 · 닉네임) → `400 Bad Request` (`ERR_INVALID_INPUT`)
  - 이메일 또는 비밀번호 불일치 → `401 Unauthorized` (`ERR_LOGIN_FAILED`), 어느 쪽이 틀렸는지 구분하지 않음
  - 만료 · 폐기된 refresh 토큰 → `401 Unauthorized` (`ERR_INVALID_TOKEN`)
  - 이미 폐기된 refresh 토큰 재사용 감지 → 해당 회원의 모든 refresh 토큰 폐기 후 `401` (`ERR_INVALID_TOKEN`)
  - 인증이 필요한 API 에 access 토큰 없음 · 만료 · 서명 불일치 → `401` (`ERR_UNAUTHORIZED`)

#### 범위 제외 (Won't Have)
- 이메일 인증, 비밀번호 찾기, 소셜 로그인, 회원 탈퇴, 가입 API 로 `ADMIN` 생성

### 1-4. 핵심 기능 상세 명세: `[F02]` 관광지 탐색 및 지도 표시 `[Must]`

- **대상 액터**: 비회원, 회원
- **관련 API**: `GET /api/v1/places`, `GET /api/v1/areas`
- **관련 화면**: `[S02]` 관광지 탐색 (지도 + 목록) 화면

#### 인수 조건 (Acceptance Criteria)
- **Given**: 사용자가 지역 (`areaCode=26` 부산), 콘텐츠 유형 (`contentTypeId=12` 관광지), 키워드 (`해변`) 를 선택
- **When**: `GET /api/v1/places?areaCode=26&contentTypeId=12&keyword=해변&page=0&size=20`
- **Then (정상)**:
  - `200 OK` 와 관광지 목록 반환. 각 항목은 `placeId`, `title`, `addr`, `lat`, `lng`, `thumbnailUrl`, `avgRating`, `reviewCount` 포함
  - `lat` / `lng` 는 FE 가 카카오맵 마커로 바로 쓸 수 있는 WGS84 위경도. 좌표가 없는 항목은 `lat` / `lng` 가 `null` 이고, FE 는 목록에만 표시하고 마커를 그리지 않음
  - 결과가 없으면 `items: []`
  - 응답은 페이지 정보 (`page`, `size`, `totalCount`) 포함, `size` 최대 50
  - 지역 · 시군구 선택지는 `GET /api/v1/areas` 로 받음 (`area_code` 테이블)
- **Then (예외)**:
  - `areaCode` · `sigunguCode` 가 `area_code` 테이블에 없거나 `contentTypeId` 가 8개 유형이 아니면 `400 Bad Request` (`ERR_INVALID_FILTER`)
  - `keyword` 가 50자 초과면 `400 Bad Request` (`ERR_INVALID_FILTER`)
  - `page` 음수, `size` 가 1~50 밖 → `400 Bad Request` (`ERR_INVALID_INPUT`)

#### 조회 규칙
- 지원 질의 파라미터는 `areaCode`, `sigunguCode`, `contentTypeId`, `keyword`, `page`, `size` 로 제한
- `keyword` 는 관광지명 부분 일치
- 정렬 기본값은 리뷰 수 내림차순, 동률이면 `placeId` 오름차순 (결정적 정렬)
- `is_visible=false` (TourAPI 비공개 전환) 항목은 목록에서 제외. 기존 리뷰 · 일정의 참조는 유지
- 데이터는 DB 에서만 조회하고 요청 시점에 외부 API 를 호출하지 않음 (`F06` 이 적재)
- 목록 조회 결과는 Redis 에 캐시 (`[가정]` TTL 5분). Redis 장애 시 캐시 없이 DB 에서 조회 (fail-open)

#### 범위 제외 (Won't Have)
- 현재 위치 기반 반경 검색, 실시간 영업 정보, 길찾기

### 1-5. 핵심 기능 상세 명세: `[F04]` 관광지 리뷰 `[Must]`

- **대상 액터**: 회원 (작성 · 수정 · 삭제), 비회원 포함 (조회)
- **관련 API**: `GET /api/v1/places/{placeId}/reviews`, `POST /api/v1/places/{placeId}/reviews`, `PATCH /api/v1/reviews/{reviewId}`, `DELETE /api/v1/reviews/{reviewId}`
- **관련 화면**: `[S03]` 관광지 상세 · 리뷰 화면

#### 인수 조건 (Acceptance Criteria)
- **Given**: 로그인한 회원이 관광지 상세에서 별점 (`1~5`) 과 내용 (`1~1000자`) 을 입력
- **When**: 리뷰 작성 요청
- **Then (정상)**:
  - `201 Created`, 관광지 상세 (`F03`) 의 `avgRating` · `reviewCount` 에 즉시 반영. 목록 (`F02`) 은 캐시 TTL 만큼 늦게 반영될 수 있음
  - 리뷰 목록은 최신순, 페이지 단위 조회
  - 수정은 `200 OK`, 삭제는 `204 No Content`
- **Then (예외)**:
  - 비회원 작성 시도 → `401` (`ERR_UNAUTHORIZED`)
  - 별점 · 내용 형식 위반 → `400` (`ERR_INVALID_INPUT`)
  - 같은 관광지에 이미 리뷰가 있음 → `409` (`ERR_REVIEW_DUPLICATED`), 회원당 관광지당 1개
  - 존재하지 않는 관광지 · 리뷰 → `404` (`ERR_PLACE_NOT_FOUND` · `ERR_REVIEW_NOT_FOUND`)
  - 다른 회원의 리뷰 수정 · 삭제 → `403` (`ERR_REVIEW_FORBIDDEN`)
  - DB 락다운 L2 중 쓰기 → `503` (`ERR_SERVICE_READ_ONLY`), `Retry-After` 헤더 포함

#### 범위 제외 (Won't Have)
- 리뷰 사진 첨부, 좋아요 · 신고, 리뷰 답글

### 1-6. 핵심 기능 상세 명세: `[F05]` 여행 일정 `[Must]`

- **대상 액터**: 회원
- **관련 API**: `POST /api/v1/plans`, `GET /api/v1/plans`, `GET /api/v1/plans/{planId}`, `PUT /api/v1/plans/{planId}`, `DELETE /api/v1/plans/{planId}`, `POST /api/v1/plans/{planId}/items`
- **관련 화면**: `[S03]` 상세 화면의 `[일정에 추가]` 모달, `[S04]` 일정 편집 화면, `[S05]` 내 일정 목록 · 상세 화면

#### 인수 조건 (Acceptance Criteria)
- **Given**: 로그인한 회원이 제목, 시작일 · 종료일, 일차별 관광지 목록을 입력
- **When**: 일정 생성 또는 전체 수정 요청
- **Then (정상)**:
  - 생성은 `201 Created`, 전체 수정 (`PUT`) 은 `200 OK`. 항목은 요청 순서대로 `dayNo`, `seq` 가 저장
  - 목록은 본인 일정만 생성일 최신순으로 반환, 없으면 `items: []`
  - 상세는 일차별 항목과 각 관광지의 `title`, `lat`, `lng` 를 포함 (FE 가 일차별 경로를 지도에 표시)
  - 일정 삭제 시 항목도 함께 삭제 (`204 No Content`)
  - 모든 변경은 하나의 트랜잭션으로 처리, 부분 반영 없음
- **Given / When (항목 추가)**: 관광지 상세 (`S03`) 에서 `[일정에 추가]` → 내 일정과 일차를 고름 → `POST /api/v1/plans/{planId}/items`
- **Then (항목 추가 정상)**: `201 Created`, 해당 일차의 맨 뒤 (`seq = 현재 최대 + 1`) 에 추가. 같은 일정에 대한 동시 추가는 `trip_plan` 행 잠금으로 직렬화
- **Then (예외)**:
  - 기간이 1~30일 범위를 벗어나거나 종료일이 시작일보다 앞섬 → `400` (`ERR_INVALID_PLAN`)
  - `dayNo` 가 일정 일수 범위 밖, 항목 수가 일차당 20개 초과 → `400` (`ERR_INVALID_PLAN`)
  - 존재하지 않는 관광지 포함 → `400` (`ERR_INVALID_PLAN`)
  - 제목 (1~100자) 등 형식 위반 → `400` (`ERR_INVALID_INPUT`)
  - 비회원 → `401` (`ERR_UNAUTHORIZED`)
  - 존재하지 않는 일정 → `404` (`ERR_PLAN_NOT_FOUND`), 다른 회원의 일정 → `403` (`ERR_PLAN_FORBIDDEN`)
  - DB 락다운 L2 중 쓰기 → `503` (`ERR_SERVICE_READ_ONLY`)

#### 범위 제외 (Won't Have)
- 일정 공유 URL, 공동 편집, 이동 경로 최적화, AI 일정 자동 생성

### 1-7. 핵심 기능 상세 명세: `[F06]` 관광지 데이터 적재 배치 `[Must]`

- **대상 액터**: 시스템 (스케줄러), 외부 시스템 (TourAPI)
- **관련 API**: 공개 API 없음 (외부: 한국관광공사 국문관광정보 서비스_GW `areaBasedList2`, `areaBasedSyncList2`, `detailCommon2`, `ldongCode2` (법정동 코드 조회))
- **관련 화면**: 없음

#### 인수 조건 (Acceptance Criteria)
- **Given**: 서비스키가 설정되고 배치가 매일 04:00 (`[가정]`) 에 실행
- **When**: Spring Batch job `placeSyncJob` 실행
- **Then (정상)**:
  - 최초 적재는 `areaBasedList2` 로 지역 · 콘텐츠 유형별 페이지를 순회해 `place` 테이블에 upsert (`contentid` 기준)
  - 이후 증분은 `areaBasedSyncList2` 기준으로 `modifiedtime` 이 바뀐 항목만 갱신. `modifiedtime=YYYYMMDD` 는 그 날 하루만 걸러내므로, 마지막으로 완료된 placeStep 의 시작일 (KST) 부터 오늘까지 날짜별로 호출. `showflag` 가 비공개인 항목은 삭제하지 않고 `is_visible=false` (리뷰 · 일정 FK 보존)
  - `overview` 는 별도 step 이 `overview IS NULL` 인 행을 골라 `detailCommon2` 로 채움. 중단되면 다음 실행이 같은 조건으로 이어받음 (JobInstance 재시작에 의존하지 않음)
  - 지역 · 시군구 코드는 `ldongCode2` 로 받은 법정동 코드 (시도 `lDongRegnCd`, 시군구 `lDongSignguCd`) 를 `area_code` 테이블에 적재
  - job 실행 이력 · 처리 건수는 Spring Batch 메타 테이블에 남음
- **Then (예외)**:
  - 외부 API 오류 응답 (`resultCode != 0000`, 인증 오류 (HTTP 403 + JSON) 포함) → 해당 step 실패로 기록, 조용히 건너뛰지 않음
  - 일일 호출 한도 (`[가정]` 개발계정 한도, 수치 확인 필요. 운영계정 신청은 WBS `1.4`) 도달 → job 을 실패로 종료하고 다음 실행에서 이어서 처리
  - 서비스키 미설정 → 애플리케이션 기동 실패
- **결정 D-008**: 지역 코드는 TourAPI 구 지역코드 (`areaCode2`, deprecated) 대신 법정동 코드 (`ldongCode2`) 를 쓴다. 장소 응답의 `areacode` 는 빈 값이라 쓰지 않고 `lDongRegnCd` · `lDongSignguCd` 를 쓴다

#### 범위 제외 (Won't Have)
- 실시간 프록시 조회, 사용자 요청에 의한 즉시 동기화

### 1-8. 핵심 기능 상세 명세: `[A02]` 이상 감지 및 AI 트리거 `[Must]`

- **대상 액터**: 시스템
- **관련 API**: `POST /internal/v1/alerts` (Alertmanager → Agent webhook, VPC 내부 전용, ALB 비노출)
- **관련 화면**: `[S06]` AIOps 대시보드

#### 감지 알고리즘
1. **수집** (`A01`): Prometheus 가 15초 주기로 수집합니다.
   - 대상: node_exporter (EC2), postgres_exporter, pgbouncer_exporter, redis_exporter, mongodb_exporter, nginx exporter (Nginx `stub_status`), WAS Micrometer `/actuator/prometheus` (`micrometer-registry-prometheus`).
   - WAS 는 ECS Fargate 태스크라 node_exporter 를 둘 수 없습니다. Prometheus 는 WAS 태스크를 Cloud Map DNS 서비스 탐색 (`[가정]`, ECS 서비스 검색 등록) 으로 찾아 각 태스크의 Micrometer 엔드포인트를 수집합니다. **WAS 판정의 주 지표는 Micrometer (15초)** 입니다.
   - CloudWatch 지표는 수집하지 않습니다 (cloudwatch_exporter 제외, `D-024`). 요청 수 · 지연 · 5xx · CPU 는 WAS Micrometer 가 내는 `http_server_requests_seconds_count` · `_sum` · `_bucket` (percentiles-histogram, 버킷 5ms~10s), `process_cpu_usage` 로 대체하고, 태스크 합산 · 태스크당 값은 PromQL 로 계산합니다. 대신 ALB 가 자체 응답한 503 · 504 와 ALB 단의 지연은 지표에 잡히지 않습니다.
2. **후보 감지 (Prometheus)**: Prometheus 알림 규칙에는 정책과 무관한 **고정 "후보 감지" 규칙** 만 둡니다. 후보 규칙 값은 정책이 허용하는 임계값 하한보다 낮게 두어 (`[가정]`) 정책 임계값을 넘는 상황을 놓치지 않게 합니다. 후보 알림은 Alertmanager 웹훅으로 Agent 에 전달됩니다.
3. **판정 · 점수화 (Agent)**: 임계값 · 가중치 · 지속 시간의 원본은 **Agent 정책 하나** 입니다 (`aiops_policies`, `S08` 에서 편집). Agent 는 후보 알림을 받으면 정책 값으로 PromQL 을 평가해 대상별 점수를 계산합니다.
   - 확대 방향: `score = Σ wᵢ · max(0, (xᵢ − tᵢ) / tᵢ)`
   - 축소 방향 (`A10`): `score = Σ wᵢ · max(0, (tᵢ − xᵢ) / tᵢ)`
   - 임계값이 0 인 규칙 (PgBouncer 대기 등) 은 점수에서 빼고 boolean 조건으로만 씁니다.
   - `score ≥ 1.0` 이거나 `critical` 규칙이 하나라도 정책 임계값을 넘으면 이벤트를 엽니다. 점수 미달이면 이벤트를 만들지 않습니다 (Agent 로그만).
4. **억제**: 아래 경우에는 AI 를 호출하지 않습니다.
   - 같은 대상에 `OPEN` 이벤트가 있음 → 기존 이벤트에 병합 (중복 제거)
   - 쿨다운 중 (스케일 아웃 후 5분, 스케일 인 후 15분, 락다운 단계 변경 후 3분) → 이벤트 `SUPPRESSED`
   - 활성 결정이 있음 (전역 뮤텍스, `1-9`) → 이벤트 `SUPPRESSED`
   - 감지 대상이 알림 전용 (Redis · Nginx) → 운영자 알림만, AI 트리거 없음
5. **트리거**: 억제되지 않은 이벤트만 AI 판단 (`A03`) 을 요청합니다. 요청에는 해당 대상의 최근 15분 지표, WAS 태스크별 Micrometer 지표, 최근 실행 이력, 아래 매핑표의 허용 조치 목록을 묶어 보냅니다. 시간당 AI 호출 상한을 넘으면 AI 없이 결정적 기본 정책 (`1-9`) 으로 결정합니다.

| 대상 | 지표 (출처) | 임계값 `[가정]` (정책 v1 기본값) | 지속 | 등급 | 점수 반영 |
| :--- | :--- | :--- | :---: | :---: | :--- |
| ECS WAS | 태스크 평균 CPU (`process_cpu_usage` 의 태스크 평균, Micrometer) | > 70% | 3분 | warning | 확대 |
| ECS WAS | 응답 지연 p95 (Micrometer `http_server_requests_seconds_bucket` 의 `histogram_quantile`, 태스크 합산) | > 800ms | 3분 | warning | 확대 |
| ECS WAS | 태스크당 요청률 (`sum(rate(http_server_requests_seconds_count))` / 태스크 수, Micrometer) | > 태스크당 처리량의 80% (초안: WBS `5.3` 예비 부하측정, 확정: `6.2`) | 3분 | warning | 확대 |
| ECS WAS | 5xx 비율 = 5xx 응답 요청률 / 전체 요청률 (`http_server_requests_seconds_count` 의 `status` 라벨, Micrometer. ALB 자체 503 · 504 는 포함하지 않음) | > 2% | 2분 | critical | 확대 |
| ECS WAS (축소, `A10`) | CPU < 25% 그리고 대상당 요청 < 처리량의 30% | CPU 25% · 처리량 30% | 15분 | info | 축소 `(t−x)/t` |
| PostgreSQL | 활성 커넥션 / `max_connections` (postgres_exporter) | > 80% | 2분 | warning | 확대 |
| PostgreSQL | CPU (node_exporter) | > 75% | 5분 | warning | 확대 |
| PostgreSQL | 락 대기 세션 수 (postgres_exporter) | > 10 | 1분 | critical | 확대 |
| PgBouncer | 대기 클라이언트 `cl_waiting > 0` 이고 평균 대기 > 100ms (pgbouncer_exporter) | boolean | 1분 | warning | 점수 제외 (조건으로만) |
| Redis | 메모리 사용률 (redis_exporter) | > 80% | 5분 | warning | **알림 전용** (AI 트리거 제외) |
| Nginx (DB 프록시) | exporter `up == 0` 또는 node_exporter 수집 실패 | boolean | 1분 | critical | **알림 전용** (AI 트리거 제외) |

#### 감지 대상 → 조치 대상 매핑

| 감지 대상 | 조치 대상 (Allowlist) | AI 에 허용하는 조치 |
| :--- | :--- | :--- |
| `ecs:was-api` | `ecs:was-api`, `db:lockdown` | `SCALE_OUT`, `SCALE_IN` (`A10`), `DB_LOCKDOWN` (DB 원인 진단 시), `NO_ACTION` |
| `postgres:main` | `db:lockdown` | `DB_LOCKDOWN` (`level` 1~3), `DB_LOCKDOWN_RELEASE`, `NO_ACTION` |
| `pgbouncer:main` | `db:lockdown` | `DB_LOCKDOWN` (`level` 1~3), `DB_LOCKDOWN_RELEASE`, `NO_ACTION` |
| `redis:main` | 없음 | 알림 전용 |
| `nginx:db-proxy` | 없음 | 알림 전용 (AIOps 최적화 대상 아님) |

- 락다운은 단계마다 대상을 나누지 않고 단일 대상 `db:lockdown` 에 `level` 파라미터로 표현합니다.
- `SCALE_IN` 은 `A10` 을 구현하기 전까지 허용 조치 목록에서 뺍니다 (WBS `7.1`).
- Redis 의 앱 용도는 두 가지로 한정합니다: 앱 쓰기 모드 플래그 (`L2`), 관광지 목록 조회 캐시 (`F02`).

#### 이벤트 수명주기 (`aiops_events.status`)

| 현재 상태 | 사건 | 다음 상태 |
| :---: | :--- | :---: |
| (없음) | 정책 판정 통과, 같은 대상 `OPEN` 없음, 억제 조건 없음 | `OPEN` |
| (없음) | 정책 판정 통과, 쿨다운 · 전역 뮤텍스로 억제 (사유 기록) | `SUPPRESSED` |
| `OPEN` | 같은 대상 후보 알림 재발화 | `OPEN` (규칙 · 점수 · `lastFiredAt` 갱신, AI 재호출 없음) |
| `OPEN` | 결정 생성 (AI 또는 기본 정책) | `DECIDED` |
| `OPEN` | 판단 전에 지표 공백 5분 이상 | `STALE` |
| `DECIDED` | 연결된 결정이 종결 상태가 됨 | `CLOSED` |

- `CLOSED` · `SUPPRESSED` · `STALE` 은 종결 상태입니다. 종결 후 같은 대상이 다시 발화하면 **새 이벤트** 를 엽니다.
- 같은 대상의 `OPEN` 이벤트는 하나뿐입니다 (MongoDB `{ target: 1 }` 유니크 인덱스, `partialFilterExpression: { status: "OPEN" }`).

#### 인수 조건 (Acceptance Criteria)
- **Given**: 부하테스트로 ECS WAS 의 응답 지연 p95 를 1초로 3분 이상 유지
- **When**: 후보 알림 발화 → Agent 정책 판정
- **Then (정상)**:
  - 이벤트가 `aiops_events` 에 `OPEN` 으로 기록되고 30초 이내 AI 판단 요청
  - 같은 대상에서 발화가 반복되어도 `OPEN` 이벤트가 있으면 AI 호출은 1회
  - 시간당 AI 호출이 상한에 도달하면 AI 를 호출하지 않고 결정적 기본 정책 (`1-9`) 으로 결정 (`decidedBy: DEFAULT_POLICY`)
  - Redis 메모리 규칙이 발화하면 운영자 알림만 가고 이벤트 · AI 호출은 없음
- **Then (예외)**:
  - Prometheus 지표 수집 실패 (5분 이상 공백) → 해당 대상 판단 보류 (`STALE`), 실행하지 않고 운영자 알림
  - Alertmanager webhook 의 bearer 토큰 불일치 → `401` (`ERR_UNAUTHORIZED`). 토큰은 SSM 에 두고, 보안 그룹으로 Monitoring EC2 에서 온 요청만 Agent 웹훅 포트에 허용

#### 범위 제외 (Won't Have)
- 이상 탐지 ML 모델 학습, 계절성 예측 기반 사전 스케일링

### 1-9. 핵심 기능 상세 명세: `[A03]` AI 최적화 판단 + `[A04]` 가드레일 `[Must]`

- **대상 액터**: 시스템 (AIOps Agent, Private subnet 의 EC2), 외부 LLM API
- **관련 API**: 내부 호출. AI 모델은 외부 LLM API 를 NAT 경유로 호출 (`5-1` 결정, 전송 규칙은 `NF7`, 모델 선정은 WBS `1.3`)
- **관련 화면**: `[S07]` 결정 상세 화면
- **배포 형태**: Agent 는 WAS 와 별도의 배포물 (Spring Boot) 이고, GitHub 조직 `00sUltimate` 아래 **별도 저장소** 에서 관리합니다 (`5-1`). 두 저장소는 코드를 공유하지 않고, JWT 검증은 `4-3`, 에러 응답은 `4-8` 을 공통 계약으로 따릅니다.

#### AI 출력 계약 (구조화 JSON, 이 형식이 아니면 거부)
```json
{
  "optimize": true,
  "diagnosis": "WAS_SATURATION",
  "target": "ecs:was-api",
  "action": "SCALE_OUT",
  "params": { "desiredCount": 4 },
  "reason": "대상당 요청이 처리량의 92%, CPU 81%, DB 대기 없음 → WAS 부족",
  "confidence": 0.82
}
```
- `diagnosis`: `WAS_SATURATION` · `DB_BOTTLENECK` · `CACHE_PRESSURE` · `UNDERUTILIZED` · `TRANSIENT` · `UNKNOWN`
- `action`: `SCALE_OUT` · `SCALE_IN` · `DB_LOCKDOWN` · `DB_LOCKDOWN_RELEASE` · `NO_ACTION`
- `params`: 스케일은 `{ "desiredCount": n }`, 락다운은 `{ "level": 1 | 2 | 3 }` (대상 `db:lockdown`)

#### 가드레일 (결정적 검증, AI 출력보다 우선)
| 규칙 | 내용 |
| :--- | :--- |
| 대상 제한 (Allowlist) | 조치 대상은 `ecs:was-api` (스케일), `db:lockdown` (락다운) 둘뿐. `1-8` 매핑표 밖의 감지 대상 → 조치 조합은 거부 |
| 범위 | `desiredCount` 2~6, 한 번에 ±2 이내. L1 의 PgBouncer `default_pool_size` 10~40 |
| 쿨다운 | 같은 대상 스케일 아웃 후 5분, 스케일 인 후 15분, 락다운 단계 변경 후 3분 |
| 전역 뮤텍스 | 한 번에 하나의 활성 결정 (`PENDING_APPROVAL` · `APPROVED` · `RUNNING` · `MANUAL_ACTION_REQUIRED`). 활성 결정이 있으면 새 이벤트는 `SUPPRESSED` |
| 신뢰도 | `confidence < 0.6` 이면 실행하지 않고 `NEEDS_REVIEW` |
| L3 자동 실행 금지 | `DB_LOCKDOWN` `level: 3` 은 실행 모드와 무관하게 실행하지 않고 `MANUAL_ACTION_REQUIRED` (운영자 수동 런북, `1-10`) |
| 배포 중 보류 | 스케일 실행 직전 `ecs:DescribeServices` 로 진행 중 배포를 확인. 있으면 `REJECTED` (위반 `DEPLOYMENT_IN_PROGRESS`), 다음 발화에서 다시 판단 |
| 감사 기록 우선 | 결정을 `aiops_decisions` 에 저장한 뒤에만 실행. 저장 실패 시 실행하지 않음 (fail-closed) |
| 실행 모드 | `OFF` 판단 안 함 · `DRY_RUN` 판단·기록만 · `SUPERVISED` 모든 실행에 승인 필요 · `AUTO` 가드레일 통과 시 자동 실행. 기본값 `DRY_RUN`. 모드는 `PUT /api/v1/aiops/mode` 한 곳에서만 바꿈 (정책 문서에 두지 않음) |
| 롤백 결정 | 롤백도 결정으로 기록하되 **범위 검사만** 적용 (쿨다운 · 신뢰도 · 뮤텍스 · 모드 예외) |

- **결정적 기본 정책** (AI 실패 · 시간당 상한 초과 시): `critical` 이고 WAS 대상이며 **PgBouncer 대기가 0 일 때만** `SCALE_OUT +1`. 그 외에는 `NO_ACTION` + 운영자 알림.

#### 인수 조건 (Acceptance Criteria)
- **Given**: `SC2` 상황 (WAS 포화, DB 여유), 실행 모드 `AUTO`
- **When**: AI 판단 요청
- **Then (정상)**:
  - 30초 이내 위 계약을 만족하는 JSON 수신, 가드레일 통과 시 결정 상태 `APPROVED` → `A05` 실행
  - `SC3` 상황 (WAS 여유, PgBouncer 대기 증가) 에서는 `SCALE_OUT` 이 아닌 `DB_LOCKDOWN` (`level` 1 이상) 을 선택
  - AI 입력 원문 (비밀값 제외) 과 AI 출력 원문을 결정에 저장
- **Then (예외)**:
  - AI 응답 30초 초과 · 장애 · 계약 위반 JSON → `aiError` 를 기록하고 결정적 기본 정책 적용 (`decidedBy: DEFAULT_POLICY`). 기본 정책 결과가 `NO_ACTION` 이면 결정 상태 `AI_FAILED` 로 종결
  - 가드레일 위반 → 결정 상태 `REJECTED`, 위반 규칙을 함께 기록, 실행 없음
  - 결정 저장 실패 → 실행 없음, 운영자 알림

#### 범위 제외 (Won't Have)
- AI 가 가드레일 · 정책 자체를 수정, AI 의 임의 셸 · AWS API 실행, AI 에 의한 L3 실행

### 1-10. 핵심 기능 상세 명세: `[A05]` 오토 스케일링 · `[A06]` DB 락다운 · `[A07]` 검증·롤백 `[Must]`

- **대상 액터**: 시스템, 운영자 (L3 수동 런북 · 롤백), 외부 시스템 (AWS API)
- **관련 API**: 실행은 AWS API (`ecs:DescribeServices`, `ecs:UpdateService`), PgBouncer 관리 콘솔 (L1 풀 크기, SSM Run Command 로 PgBouncer EC2 의 로컬 스크립트 호출 `[가정]`), Redis 플래그 (L2). 운영자 승인 · 롤백 · 수동 조치 완료는 `[A08]` API

#### ECS 스케일 실행 규칙
- WAS 는 ECS **Fargate** 서비스 `was-api` 입니다 (EC2 대상 아님). Application Auto Scaling 정책은 쓰지 않고, `desiredCount` 는 Agent 만 바꿉니다.
- Terraform 의 ECS 서비스 리소스에 `lifecycle { ignore_changes = [desired_count] }` 를 둬 `terraform apply` 가 Agent 의 값을 되돌리지 않게 합니다.
- 실행 직전 `ecs:DescribeServices` 로 진행 중 배포를 확인하고, 있으면 실행을 보류합니다 (`1-9` 배포 중 보류).
- 롤백은 현재 `desiredCount == after` 일 때만 `before` 로 바꿉니다 (비교 후 교체, CAS). 다르면 `ERR_DECISION_STATE`.

#### DB 락다운 정의 (`5-1` 결정, 수치는 `[가정]`)
| 단계 | 조치 | 서비스 영향 | 해제 · 안전장치 |
| :---: | :--- | :--- | :--- |
| L1 | PgBouncer `default_pool_size` 축소 (10~40 범위) | 응답 지연 소폭 증가, 오류 없음 | 지표 회복 10분 유지 시 Agent 가 원복. **Agent 와 독립된 워치독**: L1 적용 시 PgBouncer EC2 에 만료 시각 파일 (`[가정]` 30분 후) 을 기록하고, PgBouncer EC2 의 systemd timer (`[가정]` 1분 주기) 가 만료를 보면 원래 값으로 복구 |
| L2 | 앱 쓰기 모드 플래그 `app:write-mode = READ_ONLY_NON_CRITICAL` (Redis, TTL `[가정]` 30분). 리뷰 · 일정 쓰기 차단, 로그인 · 토큰 갱신 허용 | 비핵심 쓰기 `503 ERR_SERVICE_READ_ONLY` | 지표 회복 10분 유지 시 Agent 가 해제, 아니면 TTL 만료로 해제. Redis 장애 · 키 없음이면 WAS 는 `NORMAL` 로 간주 (fail-open) |
| L3 | PgBouncer `PAUSE` (신규 쿼리 보류). **Agent 는 실행하지 않음** — `MANUAL_ACTION_REQUIRED` 로 권고만 | 전체 지연 · 타임아웃 | 운영자가 아래 런북으로 수동 실행 · `RESUME` |

#### L3 · Agent 장애 시 수동 런북 (Bastion)
1. Bastion 으로 접속해 PgBouncer 관리 콘솔에 연결합니다.
2. `PAUSE` 는 진행 중인 쿼리가 끝날 때까지 반환되지 않습니다. 실행 전 장기 트랜잭션을 확인하고, `[가정]` 60초 안에 반환되지 않으면 취소하고 `RESUME` 합니다.
3. 일시정지는 `[가정]` 최대 5분 유지 후 `RESUME` 합니다.
4. `S07` 에서 `[조치 완료 표시]` 를 눌러 결정을 `MANUAL_DONE` 으로 닫습니다.
5. Agent 장애 시: L1 은 워치독이, L2 는 Redis TTL 이 해제합니다. WAS 용량은 현재 값을 유지 (Fail-Static) 하고, 필요하면 운영자가 ECS `desiredCount` 를 2~6 범위에서 직접 바꿉니다.
- `[Could]`: PostgreSQL `lock_timeout` · `statement_timeout` 강화로 L3 이전에 장기 락을 끊는 방안 (WBS `7.4`).

#### 결정 상태 (`aiops_decisions.status`)
| 상태 | 뜻 | 다음 상태 |
| :--- | :--- | :--- |
| `PENDING_APPROVAL` | `SUPERVISED` 모드에서 승인 대기 (10분) | `APPROVED` · `REJECTED` · `EXPIRED` |
| `APPROVED` | `AUTO` 통과 또는 승인됨. 실행 직전 가드레일 · 현재 상태 재검증 | `RUNNING` · `REJECTED` (현재 값 ≠ `before`, 배포 중) |
| `RUNNING` | 조치 적용 + 관찰 구간 | `SUCCEEDED` · `ROLLED_BACK` · `ROLLBACK_FAILED` · `ESCALATED` · `FAILED` |
| `MANUAL_ACTION_REQUIRED` | L3 권고, 자동 실행 없음 | `MANUAL_DONE` · `EXPIRED` (`[가정]` 30분) |
| 종결 | `SUCCEEDED` · `ROLLED_BACK` · `ROLLBACK_FAILED` · `ESCALATED` · `FAILED` · `REJECTED` · `EXPIRED` · `NEEDS_REVIEW` · `AI_FAILED` · `NO_ACTION` · `DRY_RUN` · `MANUAL_DONE` | 결정이 종결되면 연결된 이벤트는 `CLOSED` |

#### 조치별 검증 · 롤백 (관찰 구간 = 적용 후 2분 안정화 + 5분)
| 조치 | 성공 판정 지표 | 무효 (개선 없음) | 악화 |
| :--- | :--- | :--- | :--- |
| `SCALE_OUT` | 트리거 지표 (응답 p95 · 대상당 요청 · CPU) 가 임계값 아래 또는 20% 이상 개선 | 롤백하지 않음 → `ESCALATED`, 같은 대상 새 이벤트로 즉시 재진단 (DB 원인 가능, 재진단에서는 `SCALE_OUT` 제외) | 롤백하지 않음 → `ESCALATED` 재진단 |
| `SCALE_IN` (`A10`) | WAS p95 · 5xx 비율이 임계값 아래 유지 | — | 즉시 `before` 로 원복 → `ROLLED_BACK` |
| `DB_LOCKDOWN` L1 | PG 락 대기 · PG CPU · WAS p95 개선 (**PgBouncer 대기로 판정하지 않음** — L1 이 대기를 늘리는 것이 정상) | `ESCALATED`, L2 후보 제시. `AUTO` 이고 가드레일 통과 시 L2 자동 상향 | 즉시 원복 → `ROLLED_BACK` |
| `DB_LOCKDOWN` L2 | PG 락 대기 · PG CPU · WAS p95 개선 | `ESCALATED`, L3 수동 런북 권고 (`MANUAL_ACTION_REQUIRED`) | 즉시 해제 → `ROLLED_BACK` |
| `DB_LOCKDOWN_RELEASE` | 해제 후 관찰 구간에 재악화 없음 | — | 다음 이벤트에서 재판단 |

- 롤백은 새 결정 (`kind: ROLLBACK`, `rollbackOf`) 으로 기록하고 범위 검사만 적용합니다. 롤백 실패 (AWS API 실패 · CAS 불일치) → 원 결정 `ROLLBACK_FAILED` + 운영자 알림.

#### 인수 조건 (Acceptance Criteria)
- **Given**: 가드레일을 통과한 결정
- **When**: 실행기가 조치를 적용
- **Then (정상)**:
  - 스케일: ECS 서비스 `desiredCount` 가 결정 값으로 바뀌고 새 태스크가 ALB 대상 그룹에서 healthy (`DescribeTargetHealth`, Agent 의 AWS API)
  - 락다운: 단계별 조치가 적용되고, L2 중 리뷰 작성은 `503` + `Retry-After: 60`
  - 관찰 구간 후 위 표의 조치별 지표로 판정 (`SUCCEEDED` / `ESCALATED` / `ROLLED_BACK`)
  - 모든 단계는 `aiops_decisions` 에 시각과 함께 기록
- **Then (예외)**:
  - 위 표의 무효 · 악화 경로를 따르고 운영자 알림
  - AWS API 실패 → 최대 2회 재시도 후 `FAILED`, 상태 불일치 여부를 다시 조회해 기록
  - 롤백 실패 → `ROLLBACK_FAILED` + 운영자 알림
  - Agent 프로세스 장애 → 현재 용량 유지 (Fail-Static), L1 은 워치독 · L2 는 TTL 로 자동 해제되어 영구 차단 없음, 그 밖은 수동 런북

#### 범위 제외 (Won't Have)
- PostgreSQL primary 교체 · 페일오버 자동화, MongoDB · Redis 스케일 (`A11` 외), L3 자동 실행

### 1-11. 핵심 기능 상세 명세: `[A08]` AIOps 콘솔 `[Must]`

- **대상 액터**: 운영자 (`ADMIN` 권한)
- **관련 API**: `GET /api/v1/aiops/status`, `GET /api/v1/aiops/events`, `GET /api/v1/aiops/decisions`, `GET /api/v1/aiops/decisions/{decisionId}`, `GET /api/v1/aiops/decisions/{decisionId}/metrics`, `POST /api/v1/aiops/decisions/{decisionId}/approve`, `POST /api/v1/aiops/decisions/{decisionId}/reject`, `POST /api/v1/aiops/decisions/{decisionId}/rollback`, `POST /api/v1/aiops/decisions/{decisionId}/manual-complete`, `PUT /api/v1/aiops/mode`
- **관련 화면**: `[S06]` 대시보드, `[S07]` 결정 상세

#### 인수 조건 (Acceptance Criteria)
- **Given**: `ADMIN` 권한 운영자가 로그인
- **When**: 현재 상태 · 결정 목록 조회, 승인 대기 결정 승인, 완료된 결정 롤백, 수동 조치 완료 표시
- **Then (정상)**:
  - 상태 API 는 WAS 태스크 수 · 응답 p95 · 5xx 비율 · PG 커넥션 사용률 · 락다운 단계 · 실행 모드 · `STALE` 대상 · 활성 결정을 반환
  - 목록은 최신순, 상태 · 대상 필터 지원
  - 상세는 트리거 지표, AI 입력 원문, AI 출력 원문, 가드레일 판정, 실행 · 검증 타임라인, 결정 구간 지표 시계열 포함
  - 승인은 `PENDING_APPROVAL` 상태에서만 가능하며, 승인 시점에 가드레일과 현재 상태를 다시 검증한 뒤 즉시 실행
  - 롤백은 `SUCCEEDED` 결정에서 현재 값 == `after` 일 때만 가능
  - `MANUAL_ACTION_REQUIRED` 결정은 승인 버튼 없이 런북 링크와 완료 표시만 제공
- **Then (예외)**:
  - 비회원 → `401` (`ERR_UNAUTHORIZED`), `USER` 권한 → `403` (`ERR_FORBIDDEN`)
  - 없는 결정 → `404` (`ERR_DECISION_NOT_FOUND`)
  - 상태가 맞지 않는 승인 · 롤백 · 완료 표시 (예: 이미 실행됨, 만료됨), 승인 시점 현재 값 ≠ `before`, 롤백 시점 현재 값 ≠ `after` → `409` (`ERR_DECISION_STATE`). 승인 시점 불일치면 결정은 `REJECTED`
  - 승인 대기 10분 경과 → 결정 `EXPIRED`, 실행 없음

---

## 2. 유스케이스 다이어그램

```mermaid
flowchart LR
  Guest(["👤 비회원"])
  Member(["👤 회원 (여행객)"])
  Admin(["👤 운영자"])
  Scheduler(["⏱ 스케줄러"])
  Prom(["📈 Prometheus / Alertmanager"])
  TourAPI[["외부: TourAPI"]]
  LLM[["외부: LLM API"]]
  AWS[["외부: AWS API (ECS)"]]

  subgraph Service ["Endless Trip 여행 서비스"]
    F01(["F01. 회원가입 / 로그인 / 갱신 / 로그아웃"])
    F02(["F02. 관광지 탐색 · 지도"])
    F03(["F03. 관광지 상세"])
    F04(["F04. 리뷰 작성·조회·수정·삭제"])
    F05(["F05. 여행 일정 관리"])
    F06(["F06. 관광지 데이터 적재"])
  end

  subgraph AIOps ["AIOps Agent"]
    A01(["A01. 지표 수집"])
    A02(["A02. 이상 감지 · AI 트리거"])
    A03(["A03. AI 최적화 판단"])
    A04(["A04. 가드레일 검증"])
    A05(["A05. 오토 스케일링"])
    A10(["A10. 저부하 스케일 인"])
    A06(["A06. DB 락다운"])
    A07(["A07. 실행 후 검증 · 롤백"])
    A08(["A08. AIOps 콘솔 (상태 · 이력 · 승인 · 롤백)"])
    A09(["A09. 정책 편집 · 버전 되돌리기"])
  end

  Guest --> F01
  Guest --> F02
  Guest --> F03
  Member --> F01
  Member --> F02
  Member --> F03
  Member --> F04
  Member --> F05
  F04 -. "«extend»" .-> F03
  Scheduler --> F06
  F06 --> TourAPI
  Prom --> A01
  A01 --> A02
  A02 --> A03
  A03 -. "«include»" .-> A04
  A03 --> LLM
  A04 --> A05
  A04 --> A06
  A10 -. "«extend»" .-> A05
  A05 -. "«include»" .-> A07
  A06 -. "«include»" .-> A07
  A05 --> AWS
  Admin --> A08
  Admin -->|"L3 수동 런북"| A06
  A09 -. "«extend»" .-> A08
```

> **참고**: `A04` 가드레일은 처음에는 `A03` AI 판단 안의 프롬프트 지시로 설계했습니다. AI 명세 리뷰 (5장) 를 거쳐 AI 출력과 분리된 결정적 검증 단계로 보완했습니다. 외부 시스템 (TourAPI · LLM API · AWS API) 은 보조 액터로 표시했습니다.

---

## 3. 화면 설계 (와이어프레임)

### 3-0. 화면 흐름 (Screen Flow)

```mermaid
flowchart LR
  S02["S02 관광지 탐색"] --> S03["S03 관광지 상세 · 리뷰"]
  S03 -->|"일정에 추가 모달 → 일정 열기"| S04["S04 일정 편집"]
  S02 -->|"로그인 필요 기능"| S01["S01 로그인 · 회원가입"]
  S03 -->|"401"| S01
  S01 --> S02
  S05["S05 내 일정"] --> S04
  S04 -->|"저장"| S05
  S01 -->|"ADMIN 로그인"| S06["S06 AIOps 대시보드"]
  S06 --> S07["S07 결정 상세"]
  S06 --> S08["S08 정책 설정"]
```

### `[S01]` 로그인 · 회원가입 화면 (관련 기능: `F01`)

#### 4가지 상태(State)
1. **초기 상태 (Default)**: 이메일 · 비밀번호 입력, `[로그인]` · `[회원가입]` 탭
2. **로딩 상태 (Loading)**: 버튼 비활성화, 스피너
3. **정상 상태 (Success)**: 이전 화면 (없으면 `S02`) 으로 이동, `ADMIN` 은 `S06` 링크 노출
4. **에러 상태 (Error)**
   - `401 (ERR_LOGIN_FAILED)`: *"이메일 또는 비밀번호가 올바르지 않습니다."*
   - `409 (ERR_EMAIL_DUPLICATED)`: 이메일 입력창 하단 *"이미 가입된 이메일입니다."*
   - `400 (ERR_INVALID_INPUT)`: 해당 입력창 하단 형식 안내

### `[S02]` 관광지 탐색 화면 (관련 기능: `F02`)

#### 3-1. 화면 레이아웃 (와이어프레임 스케치)

```text
+-----------------------------------------------------------------------------+
|  Endless Trip                                   [내 일정] [로그인/로그아웃]  |
+-----------------------------------------------------------------------------+
|  [지역: 부산 v] [시군구: 전체 v] [유형: 관광지 v] [검색어: 해변____] [검색] |
+--------------------------------------+--------------------------------------+
|  ┌──────────────────────────────┐    |  [img] 해운대해수욕장   ★4.5 (128)   |
|  │        카카오맵               │    |        부산 해운대구 ...             |
|  │   📍해운대   📍광안리         │    |  [img] 광안리해수욕장   ★4.3 (97)    |
|  │        📍송정                 │    |        부산 수영구 ...               |
|  │                              │    |  [img] 송정해수욕장     ★4.1 (40)    |
|  └──────────────────────────────┘    |              < 1 2 3 ... >           |
+--------------------------------------+--------------------------------------+
```

#### 3-2. 화면 4가지 상태(State) 정의
1. **초기 상태 (Default)**: 기본 지역 (서울) 관광지 목록과 지도 마커 표시. 지역 · 시군구 선택지는 `GET /api/v1/areas`
2. **로딩 상태 (Loading)**: 목록 스켈레톤, 지도 마커 유지, `[검색]` 비활성화
3. **정상 상태 (Success)**: 목록과 마커 동기화. 목록 항목 hover 시 해당 마커 강조, 마커 클릭 시 요약 카드. `lat` / `lng` 가 `null` 인 항목은 목록에만 표시하고 마커 없음
4. **에러 상태 (Error)**
   - `400 (ERR_INVALID_FILTER)`: 필터 영역 하단 경고
   - 결과 없음: *"조건에 맞는 관광지가 없어요."* (빈 상태)
   - `5xx`: 상단 토스트 + `[다시 시도]`

### `[S03]` 관광지 상세 · 리뷰 화면 (관련 기능: `F03`, `F04`, `F05`)

#### 4가지 상태(State)
1. **초기 상태 (Default)**: 대표 이미지, 개요, 주소, 미니 지도 (좌표 없으면 숨김), 별점 요약, 리뷰 목록, `[일정에 추가]`
2. **작성 상태 (Edit)**: 별점 선택 · 내용 입력 폼 (회원만), 본인 리뷰에 `[수정]` `[삭제]`. `[일정에 추가]` 는 내 일정 선택 모달 (일정 · 일차 선택) → `POST /api/v1/plans/{planId}/items`, 성공 시 토스트와 `[일정 열기]` (→ `S04`). 일정이 없으면 `[새 일정 만들기]` (→ `S04`)
3. **빈 상태 (Empty)**: *"첫 리뷰를 남겨 주세요."*
4. **에러 상태 (Error)**
   - `401 (ERR_UNAUTHORIZED)`: 로그인 유도 모달 → `S01`
   - `400 (ERR_INVALID_INPUT)`: 리뷰 폼의 별점 · 내용 아래 형식 안내
   - `400 (ERR_INVALID_PLAN)`: 일정 추가 모달에 *"이 일차에는 더 추가할 수 없어요."* (일차 범위 · 20개 초과)
   - `403 (ERR_REVIEW_FORBIDDEN)` / `403 (ERR_PLAN_FORBIDDEN)`: 권한 안내 토스트, 목록 새로고침
   - `409 (ERR_REVIEW_DUPLICATED)`: *"이미 이 관광지에 리뷰를 작성했어요."* + 내 리뷰로 스크롤
   - `404 (ERR_PLACE_NOT_FOUND)`: 안내 후 `S02` 로 이동
   - `503 (ERR_SERVICE_READ_ONLY)`: *"지금은 저장할 수 없어요. 잠시 후 다시 시도해 주세요."* (작성 내용 유지)

### `[S04]` 일정 편집 화면 (관련 기능: `F05`)

#### 3-1. 화면 레이아웃 (와이어프레임 스케치)

```text
+-----------------------------------------------------------------------------+
|  일정 제목: [부산 2박 3일______]   기간: [2027-01-01] ~ [2027-01-03]  [저장] |
+-------------------------+---------------------------------------------------+
|  [Day 1] [Day 2] [Day 3]|  ┌───────────────────────────────────────────┐   |
|  1. 해운대해수욕장  ≡ ✕ |  │  카카오맵: Day 1 장소를 순서대로 선 연결    │   |
|  2. 동백섬          ≡ ✕ |  │   ①───②───③                               │   |
|  3. 광안리해수욕장  ≡ ✕ |  └───────────────────────────────────────────┘   |
|  [+ 관광지 검색해 추가] |                                                   |
+-------------------------+---------------------------------------------------+
```

#### 3-2. 화면 4가지 상태(State) 정의
1. **초기 상태 (Default)**: 새 일정은 빈 Day 1, 기존 일정은 저장된 항목
2. **편집 상태 (Edit)**: 드래그로 순서 · 일차 이동, 관광지 검색 패널에서 추가. 좌표 없는 관광지는 경로 선에서 빠짐
3. **저장 상태 (Saved)**: `S05` 상세로 이동, 성공 토스트
4. **에러 상태 (Error)**
   - `400 (ERR_INVALID_PLAN)`: 기간 · 항목 수 위반 위치, 없는 관광지 항목에 경고
   - `400 (ERR_INVALID_INPUT)`: 제목 입력창 하단 형식 안내
   - `401 (ERR_UNAUTHORIZED)`: 편집 내용을 브라우저에 임시 보관하고 `S01` 로 이동, 로그인 후 복원
   - `403 (ERR_PLAN_FORBIDDEN)` / `404 (ERR_PLAN_NOT_FOUND)`: 안내 후 `S05` 로 이동
   - `503 (ERR_SERVICE_READ_ONLY)`: 저장 불가 안내, 편집 내용은 브라우저에 임시 보관

### `[S05]` 내 일정 목록 · 상세 화면 (관련 기능: `F05`)

#### 4가지 상태(State)
1. **목록 상태 (Default)**: 일정 카드 (제목, 기간, 장소 수, 생성일) 최신순
2. **상세 상태 (Detail)**: 일차별 타임라인 + 지도, `[수정]` `[삭제]`
3. **빈 상태 (Empty)**: *"아직 만든 여행 일정이 없어요."* + `[첫 일정 만들기]`
4. **에러 상태 (Error)**: `401` → `S01`, `403` · `404` → 안내 토스트 후 목록, `503 (ERR_SERVICE_READ_ONLY)` 삭제 불가 안내

### `[S06]` AIOps 대시보드 (관련 기능: `A02`, `A08`)

#### 3-1. 화면 레이아웃 (와이어프레임 스케치)

```text
+-----------------------------------------------------------------------------+
|  Endless Trip Ops            실행 모드: [DRY_RUN v]          [정책 설정]   |
+-----------------------------------------------------------------------------+
|  WAS 태스크 4/6  | p95 420ms | 5xx 0.1% | PG 커넥션 62% | 락다운: 없음     |
+-----------------------------------------------------------------------------+
|  ⚠ 수동 조치 권고: DB_LOCKDOWN L3 (db:lockdown)        [런북] [상세]        |
+-----------------------------------------------------------------------------+
|  시각   | 대상          | 진단             | 조치          | 상태         |
|  21:10  | db:lockdown   | DB_BOTTLENECK    | LOCKDOWN L3   | MANUAL_ACTION_REQUIRED |
|  21:04  | db:lockdown   | DB_BOTTLENECK    | LOCKDOWN L2   | ESCALATED    |
|  20:31  | ecs:was-api   | WAS_SATURATION   | SCALE_OUT 2→4 | SUCCEEDED    |
|  03:10  | ecs:was-api   | UNDERUTILIZED    | SCALE_IN 4→2  | SUCCEEDED    |
+-----------------------------------------------------------------------------+
```

#### 3-2. 화면 4가지 상태(State) 정의
1. **초기 상태 (Default)**: 현재 상태 요약 바 (`GET /api/v1/aiops/status`), 최근 결정 목록, 30초 주기 갱신. 헤더의 실행 모드 선택은 `PUT /api/v1/aiops/mode`
2. **경보 상태 (Alert)**: 열린 이벤트 · 승인 대기 · 수동 조치 권고 결정을 상단 배너로 강조
3. **빈 상태 (Empty)**: *"최근 24시간 동안 감지된 이벤트가 없어요."*
4. **에러 상태 (Error)**
   - `401 (ERR_UNAUTHORIZED)`: `S01` 로 이동
   - `403 (ERR_FORBIDDEN)`: 권한 없음 안내 → `S02`
   - 지표 공백 (`STALE`): 요약 바에 *"지표 수집 지연"* 경고 (상태 API 의 `stale` 대상)

### `[S07]` 결정 상세 화면 (관련 기능: `A03`, `A04`, `A06`, `A07`, `A08`)

#### 3-1. 화면 레이아웃 (와이어프레임 스케치)

```text
+-----------------------------------------------------------------------------+
|  결정 #D-20261224-0014   상태: MANUAL_ACTION_REQUIRED   만료까지 27:41      |
+-----------------------------------------------------------------------------+
|  트리거: pg 락 대기 세션 23 (임계 10, 1분 지속) / PgBouncer cl_waiting 41   |
|  AI 진단: DB_BOTTLENECK (신뢰도 0.77)                                       |
|  AI 조치: DB_LOCKDOWN level 3   이유: "L2 이후에도 락 대기 증가 ..."       |
|  가드레일: ✔ 대상 허용  ✔ 범위  ✔ 쿨다운  ⚠ L3 자동 실행 금지 → 수동 권고  |
+-----------------------------------------------------------------------------+
|  타임라인: 21:10 감지 → 21:10 AI 요청 → 21:10 응답(11s) → 수동 조치 대기   |
|  지표: [락 대기 ▁▃▅▇] [PG CPU ▃▅▆▇] [p95 ▂▄▆▇]                            |
|                    [런북 열기]  [조치 완료 표시]  [AI 입력 원문 보기]      |
+-----------------------------------------------------------------------------+
```

#### 3-2. 화면 4가지 상태(State) 정의
1. **대기 상태 (Pending)**: `PENDING_APPROVAL` 은 만료 카운트다운과 `[승인]` `[거절]`. `MANUAL_ACTION_REQUIRED` 는 승인 버튼 없이 `[런북 열기]` `[조치 완료 표시]`
2. **진행 상태 (Running)**: 실행 · 관찰 구간 (2분 안정화 + 5분) 진행률, 지표 시계열 (`GET /api/v1/aiops/decisions/{id}/metrics`)
3. **완료 상태 (Done)**: `SUCCEEDED` / `ROLLED_BACK` / `ROLLBACK_FAILED` / `ESCALATED` (재진단 결정 링크) / `REJECTED` / `EXPIRED` / `MANUAL_DONE` 결과와 `[롤백]` (`SUCCEEDED` 인 경우)
4. **에러 상태 (Error)**: `409 (ERR_DECISION_STATE)` *"상태가 바뀌어 처리할 수 없습니다."* 후 새로고침, `404` → `S06`, `401` → `S01`

### `[S08]` 정책 설정 화면 (관련 기능: `A09`)

#### 4가지 상태(State)
1. **조회 상태 (Default)**: 활성 정책 버전의 대상별 임계값 · 가중치 · 지속 · 범위 · 쿨다운, AI 호출 상한, 버전 목록. 실행 모드는 이 화면이 아니라 `S06` 헤더에서 바꿈
2. **편집 상태 (Edit)**: 값 수정, 변경 전후 비교
3. **저장 상태 (Saved)**: 새 정책 버전 생성 후 활성화. 버전 목록에서 이전 버전 `[활성화]` 로 되돌리기 (`POST /api/v1/aiops/policies/{version}/activate`)
4. **에러 상태 (Error)**: `400 (ERR_POLICY_INVALID)` 범위 · 형식 위반 항목 강조 (후보 감지 규칙 값보다 낮은 임계값 포함), `400 (ERR_TARGET_NOT_ALLOWED)` 허용 목록 밖 대상, `401` → `S01`, `403` → `S02`

---

## 4. 기술 계약 동결 (아키텍처 & DB & API 명세)

> **명명 규칙**: DB 컬럼은 `snake_case`, API JSON 키는 `camelCase` 로 통일합니다. (Spring Boot / MyBatis 구현 시 `map-underscore-to-camel-case: true` 적용)
>
> **기술 스택**: Java 27, Spring Boot 4.0.x, MyBatis, Spring Batch, Spring Security (JWT), Micrometer (`micrometer-registry-prometheus`), PostgreSQL 16, PgBouncer, Redis, MongoDB, Prometheus · Grafana · Alertmanager, Docker · ECS (Fargate) · ECR, Terraform. FE 는 별도 프로젝트 (카카오맵 JS SDK). AIOps Agent 는 별도 Spring Boot 배포물.

### 4-0. 시스템 아키텍처

```mermaid
flowchart TB
  User(["👤 사용자 / 운영자"])
  GH["GitHub (Actions)"] --> ECR["ECR"]
  TF["Terraform state (S3 + DynamoDB 잠금)"]

  subgraph VPC ["AWS VPC"]
    IGW["Internet Gateway"]
    S3EP["S3 Gateway 엔드포인트"]
    subgraph Pub ["Public subnet"]
      ALB["ALB"]
      NAT["NAT Instance ★EC2 (자동 복구)"]
      BAS["Bastion · 부하테스트 (k6) · 수동 런북"]
    end
    subgraph AppSub ["Private subnet — App"]
      WAS["ECS Fargate 서비스 was-api (태스크 2~6)"]
      AI["AIOps Agent ★EC2 (Spring Boot)"]
      MON["Prometheus · Alertmanager · Grafana ★EC2"]
    end
    subgraph DataSub ["Private subnet — Data"]
      NGX["Nginx stream ★EC2 (DB TCP 프록시)"]
      PGB["PgBouncer ★EC2 (transaction 모드, L1 워치독)"]
      PG["PostgreSQL primary + replica ★EC2"]
      RD["Redis ★EC2"]
      MG["MongoDB replica set ★EC2"]
    end
  end
  LLM["외부 LLM API"]
  AWSAPI["AWS API (ECS · SSM)"]

  User --> IGW --> ALB
  ALB -->|"/api/v1/* (aiops 제외)"| WAS
  ALB -->|"/api/v1/aiops/* (ADMIN, JWT)"| AI
  WAS --> NGX
  NGX --> PGB --> PG
  NGX -->|"PG 직결 포트 (Flyway · Batch 메타)"| PG
  NGX --> RD
  AI -->|"L2 플래그"| NGX
  AI -->|"드라이버 직접 (replica set)"| MG
  MON -->|"scrape (Cloud Map DNS SD)"| WAS
  MON -->|"scrape"| NGX
  MON -->|"scrape"| PGB
  MON -->|"scrape"| PG
  MON -->|"scrape"| RD
  MON -->|"scrape"| MG
  MON -->|"Alertmanager webhook (bearer)"| AI
  AI -->|"PromQL 조회"| MON
  AI -->|"NAT 경유"| LLM
  AI -->|"DescribeServices · UpdateService"| AWSAPI
  AWSAPI -->|"desiredCount"| WAS
  AI -->|"L1 풀 크기 (SSM Run Command)"| PGB
  WAS -.->|"이미지 pull"| ECR
  PG -.->|"WAL 아카이브 · 백업"| S3EP
  AppSub -.-> NAT --> IGW
  BAS -.->|"SSH 터널 / 부하"| ALB
```

- `★EC2`: 비용 절감을 위해 관리형 서비스 대신 EC2 로 자체 운영하는 구성요소입니다. WAS 는 ECS Fargate 라 EC2 대상이 아닙니다.
- **Nginx (DB 계층 TCP 프록시)**: Nginx `stream` 모듈로 앱 (WAS · Agent) 의 PostgreSQL · Redis 연결을 모두 중계합니다. 경로는 WAS · Agent → Nginx → PgBouncer → PostgreSQL, WAS · Agent → Nginx → Redis 입니다 (Agent 는 Redis 만 사용). Flyway · Spring Batch 메타는 Nginx 의 PostgreSQL 직결 포트 (PgBouncer 우회) 를 씁니다. Nginx 는 AIOps 최적화 대상이 아닙니다 (allowlist 밖, 알림 전용).
- **MongoDB 는 Nginx 를 거치지 않습니다**: replica set 드라이버는 멤버 주소를 받아 각 멤버에 직접 연결하므로, 프록시 포트 하나 뒤에서는 멤버 탐색 · primary 선택이 맞지 않습니다.
- **ECS**: 초안 다이어그램의 ECS 2그룹은 표현일 뿐이고, 단일 ECS 서비스 `was-api` 입니다. 태스크는 일반 배치로 2개 AZ 에 분산합니다 (`5-1`).
- `/internal/*` 경로는 ALB 리스너 규칙에 두지 않습니다. Alertmanager 웹훅은 VPC 내부에서 Agent 로 직접 갑니다.

| 구성요소 | 대체한 관리형 서비스 | 자체 운영 시 책임 |
| :--- | :--- | :--- |
| NAT Instance | NAT Gateway | 소스/대상 확인 해제, EC2 자동 복구. 단일 장애점 → 장애 시 아래 "NAT 장애 영향" 참고 |
| PostgreSQL | RDS | EC2 auto-recovery (EBS 유지), 백업 (WAL 아카이브 → S3, 정기 base backup), 복제, 패치. ASG 로 묶지 않음 |
| Nginx (stream) | — (관리형 대응 없음, DB 앞 TCP 프록시) | EC2 auto-recovery, nginx exporter (`stub_status`) · node_exporter 모니터링, 설정은 컨테이너 이미지 (`00sUltimate/DockerSource`) 로 재생성 가능하게 관리. **단일 장애점**: 장애 시 앱의 PostgreSQL · Redis 연결이 전부 끊김 (서비스 쓰기 · 읽기 중단, Redis 플래그 · 캐시는 fail-open). 대책: auto-recovery, `critical` 알림 (알림 전용) 후 운영자 확인, 복구 목표는 `NF2` RTO 안 |
| PgBouncer | RDS Proxy | pool mode `transaction`, L1 워치독 (systemd timer), 관리 콘솔 접근 통제 |
| Redis | ElastiCache | 메모리 상한, 재생성 가능한 데이터만 (쓰기 모드 플래그 · 목록 캐시). `maxmemory-policy noeviction` — 축출 정책은 플래그도 지워 L2 를 조용히 해제하므로, 메모리가 차면 새 쓰기만 거부한다 (캐시 put 실패는 fail-open, 플래그 SET 실패는 Agent 에 오류로 드러남) |
| MongoDB | DocumentDB | replica set 구성, EC2 auto-recovery, 일 1회 백업. 드라이버 직접 연결 (Nginx 미경유). AIOps 저장소로 유지 (`5-1` 결정) |
| Prometheus · Grafana | AMP · AMG | 저장 기간 · 디스크 관리 |
| AIOps Agent | — | Agent 자체는 최적화 대상에서 제외. 장애 시 Fail-Static + 수동 런북 |

- **NAT 장애 영향**: Private subnet 의 아웃바운드가 모두 멈춥니다.
  - Agent 의 AWS API 호출 (ECS · SSM)
  - ECS 새 태스크의 ECR 이미지 pull · 로그 전송 (→ 스케일 아웃 · 재배포 실패)
  - Agent 의 LLM 호출 (→ 기본 정책), 배치의 TourAPI 호출 (→ `F06` 실패)
  - 대책: S3 Gateway 엔드포인트 (무료) 로 S3 경로 (WAL 아카이브 · 백업 · ECR 레이어 저장소) 를 NAT 에서 분리, NAT 인스턴스 EC2 자동 복구. ECR · ECS · CloudWatch 인터페이스 엔드포인트는 시간당 비용이 있어 비용 리포트 (WBS `6.3`) 에서 NAT 단일 장애 위험과 비교해 결정합니다.

- **Nginx · PgBouncer · 커넥션 예산** `[가정]`
  - pool mode 는 `transaction` 입니다. 이 모드에서는 서버 측 prepared statement 가 연결 간에 이어지지 않으므로 PgJDBC 에 `prepareThreshold=0` 을 줍니다.
  - Flyway 마이그레이션과 Spring Batch 메타데이터 (JobRepository) 는 PgBouncer 를 거치지 않고 Nginx stream 의 PostgreSQL 직결 포트를 씁니다.
  - Nginx stream 은 연결을 풀링하지 않고 1:1 로 중계합니다. 중계 연결 하나가 클라이언트 쪽 · 업스트림 쪽 연결 2개를 쓰므로 `worker_connections` 를 그만큼 잡습니다.

| 항목 | 값 `[가정]` | 조건 |
| :--- | :--- | :--- |
| WAS Hikari `maximumPoolSize` (PgBouncer 경유) | 10 | — |
| WAS 최대 태스크 | 6 | `1-9` 범위 상한 |
| WAS → (Nginx) → PgBouncer 클라이언트 연결 최대 | 10 × 6 = 60 | ≤ PgBouncer `max_client_conn` (200) |
| PgBouncer 서버 풀 (`default_pool_size` 최대 40 + `reserve_pool_size` 5) | 45 | — |
| PG 직결 포트 (Nginx 경유, PgBouncer 우회): Flyway · Batch 메타 풀 2 × 6 태스크 | 12 | — |
| postgres_exporter · 운영 접속 · `superuser_reserved_connections` | 3 + 3 | — |
| PostgreSQL 연결 합계 | 45 + 12 + 6 = 63 | < PG `max_connections` (100) |
| Redis 연결 (WAS 태스크당 1 × 6 + Agent 2) | 8 | — |
| Nginx 중계 연결 (60 + 12 + 8) × 2 | 160 | ≤ Nginx `worker_connections` (1024) |

- **AIOps 판단 루프**

```mermaid
sequenceDiagram
  participant P as Prometheus/Alertmanager
  participant A as AIOps Agent
  participant L as LLM API
  participant G as 가드레일
  participant X as 실행기 (AWS API · PgBouncer · Redis)
  participant O as 운영자
  P->>A: 후보 알림 webhook (bearer 토큰)
  A->>P: 정책 임계값으로 PromQL 평가 (최근 15분, WAS 태스크별 지표 포함)
  A->>A: 점수화 · 중복 제거 · 쿨다운 · 전역 뮤텍스 · 호출 상한 확인
  A->>L: 컨텍스트 + 허용 조치 목록 (30초 타임아웃)
  L-->>A: 구조화 JSON (진단 · 조치 · 파라미터)
  A->>G: 검증 (대상 · 범위 · 쿨다운 · 신뢰도 · 모드)
  A->>A: 결정 저장 (MongoDB, 실패 시 실행 안 함)
  alt L3 권고
    A-->>O: MANUAL_ACTION_REQUIRED (런북 링크)
    O->>O: Bastion 에서 PAUSE / RESUME 수동 실행
    O->>A: 조치 완료 표시
  else 승인 필요 (SUPERVISED)
    A-->>O: 승인 요청 (10분 만료)
    O->>A: 승인 (가드레일 · 현재 값 재검증)
    A->>X: 진행 중 배포 확인 후 조치 적용
  else AUTO
    A->>X: 진행 중 배포 확인 후 조치 적용
  end
  A->>P: 2분 안정화 + 5분 관찰 (조치별 성공 지표)
  alt SCALE_OUT 무효
    A->>A: ESCALATED, 새 이벤트로 재진단
  else SCALE_IN 악화 / 락다운 악화
    A->>X: 직전 상태로 원복 (CAS, 롤백 결정 기록)
  else 락다운 무효
    A->>A: ESCALATED, 다음 단계 후보 제시
  end
  A->>A: 결정 · 실행 · 검증 결과 기록 (MongoDB)
```

### 4-1. DB 스키마 (PostgreSQL DDL — 서비스 데이터)

```sql
CREATE TABLE member (
    member_id     BIGSERIAL    PRIMARY KEY,
    email         VARCHAR(255) NOT NULL UNIQUE,      -- 소문자 정규화
    password_hash VARCHAR(100) NOT NULL,             -- BCrypt
    nickname      VARCHAR(30)  NOT NULL,
    role          VARCHAR(20)  NOT NULL DEFAULT 'USER',  -- USER | ADMIN (ADMIN 은 환경변수 부트스트랩)
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE refresh_token (
    refresh_token_id BIGSERIAL   PRIMARY KEY,
    member_id        BIGINT      NOT NULL REFERENCES member(member_id) ON DELETE CASCADE,
    token_hash       CHAR(64)    NOT NULL UNIQUE,    -- SHA-256 hex
    expires_at       TIMESTAMPTZ NOT NULL,
    revoked_at       TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE area_code (
    area_code    INT         NOT NULL,               -- 법정동 시도 코드 (lDongRegnCd, 예: 서울 11)
    sigungu_code INT         NOT NULL DEFAULT 0,     -- 법정동 시군구 코드 (lDongSignguCd, 예: 종로구 110). 0 = 시도 자체
    name         VARCHAR(50) NOT NULL,
    PRIMARY KEY (area_code, sigungu_code)
);

CREATE TABLE place (
    place_id        BIGINT        PRIMARY KEY,       -- TourAPI contentid
    content_type_id INT           NOT NULL,          -- 12 관광지, 14 문화시설, 15 축제, 25 여행코스, 28 레포츠, 32 숙박, 38 쇼핑, 39 음식점
    title           VARCHAR(200)  NOT NULL,
    addr            VARCHAR(300),
    area_code       INT           NOT NULL,
    sigungu_code    INT,
    lat             NUMERIC(10,7),                   -- TourAPI mapy, 없으면 NULL (마커 없음)
    lng             NUMERIC(10,7),                   -- TourAPI mapx, 없으면 NULL
    thumbnail_url   VARCHAR(500),
    overview        TEXT,                            -- NULL 이면 overview step 이 채움
    is_visible      BOOLEAN       NOT NULL DEFAULT true,  -- TourAPI showflag 비공개 → false (삭제 안 함)
    review_count    INT           NOT NULL DEFAULT 0,
    rating_sum      INT           NOT NULL DEFAULT 0,
    source_modified_at TIMESTAMPTZ NOT NULL,         -- TourAPI modifiedtime
    synced_at       TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_place_area_type ON place (area_code, content_type_id, review_count DESC) WHERE is_visible;

CREATE TABLE review (
    review_id  BIGSERIAL   PRIMARY KEY,
    place_id   BIGINT      NOT NULL REFERENCES place(place_id),
    member_id  BIGINT      NOT NULL REFERENCES member(member_id) ON DELETE CASCADE,
    rating     SMALLINT    NOT NULL CHECK (rating BETWEEN 1 AND 5),
    content    VARCHAR(1000) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (member_id, place_id)
);

CREATE TABLE trip_plan (
    plan_id    BIGSERIAL    PRIMARY KEY,
    member_id  BIGINT       NOT NULL REFERENCES member(member_id) ON DELETE CASCADE,
    title      VARCHAR(100) NOT NULL,
    start_date DATE         NOT NULL,
    end_date   DATE         NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (end_date >= start_date AND end_date - start_date < 30)
);

CREATE TABLE trip_item (
    item_id    BIGSERIAL   PRIMARY KEY,
    plan_id    BIGINT      NOT NULL REFERENCES trip_plan(plan_id) ON DELETE CASCADE,
    day_no     INT         NOT NULL CHECK (day_no >= 1),
    seq        INT         NOT NULL CHECK (seq >= 1),
    place_id   BIGINT      NOT NULL REFERENCES place(place_id),
    memo       VARCHAR(200),
    UNIQUE (plan_id, day_no, seq)
);
```

- **데이터 동기화 규칙**
  - 리뷰 작성 · 수정 · 삭제 시, 같은 트랜잭션에서 `place.review_count` · `rating_sum` 을 갱신합니다. `avgRating = rating_sum / review_count`, 소수 첫째 자리까지 표시합니다.
  - 일정 수정 (`PUT`) 은 해당 `plan_id` 의 `trip_item` 을 모두 지우고 다시 넣습니다. 같은 트랜잭션 안에서 처리합니다.
  - 항목 추가 (`POST .../items`) 는 `trip_plan` 행을 `SELECT ... FOR UPDATE` 로 잠근 뒤 `seq = max + 1` 로 넣습니다.
- Spring Batch 메타데이터 테이블은 Flyway `V2` 가 관리합니다 (이미 반영). `area_code` 테이블은 Flyway `V7` 이 추가합니다 (`place.is_visible` 은 `V4` 에 이미 있음).

### 4-2. AIOps 저장소 (MongoDB 컬렉션)

```json
// aiops_events — 감지 이벤트
// 인덱스: { target: 1 } unique, partialFilterExpression { status: "OPEN" }
{
  "_id": "E-20261224-0031",
  "target": "ecs:was-api",
  "rules": [{ "name": "was_p95_high", "value": 1.04, "threshold": 0.8, "severity": "warning" }],
  "score": 1.3,
  "status": "OPEN",            // OPEN | DECIDED | CLOSED | SUPPRESSED | STALE
  "suppressReason": null,      // COOLDOWN | ACTIVE_DECISION
  "escalatedFrom": null,       // 재진단 이벤트면 원 결정 ID
  "openedAt": "2026-12-24T21:02:05+09:00",
  "lastFiredAt": "2026-12-24T21:02:05+09:00",
  "closedAt": null
}

// aiops_decisions — 판단 · 실행 · 검증 (감사 로그)
{
  "_id": "D-20261224-0012",
  "eventId": "E-20261224-0031",
  "kind": "ACTION",           // ACTION | ROLLBACK
  "rollbackOf": null,
  "policyVersion": 7,
  "mode": "AUTO",             // 결정 시점의 실행 모드 스냅샷
  "decidedBy": "AI",          // AI | DEFAULT_POLICY
  "aiInput": { "window": "15m", "series": { "cpuAvg": [0.78, 0.81], "p95": [0.98, 1.04], "pgbWaiting": [0, 0] },
               "allowedActions": ["SCALE_OUT", "DB_LOCKDOWN", "NO_ACTION"], "recentDecisions": [] },  // 원문, 비밀값 제외
  "aiOutput": { "optimize": true, "diagnosis": "WAS_SATURATION", "target": "ecs:was-api",
                "action": "SCALE_OUT", "params": { "desiredCount": 4 }, "confidence": 0.82,
                "reason": "..." },
  "aiError": null,            // TIMEOUT | ERROR | INVALID_OUTPUT
  "aiLatencyMs": 11234,
  "guardrail": { "passed": true, "violations": [] },
  "status": "SUCCEEDED",      // 1-10 결정 상태 표 참고
  "before": { "desiredCount": 2 },
  "after":  { "desiredCount": 4 },
  "timeline": [
    { "at": "2026-12-24T21:02:05+09:00", "step": "DETECTED" },
    { "at": "2026-12-24T21:02:16+09:00", "step": "AI_DECIDED" },
    { "at": "2026-12-24T21:02:17+09:00", "step": "APPLIED" },
    { "at": "2026-12-24T21:09:17+09:00", "step": "VERIFIED" }
  ],
  "approvedBy": null,
  "manualCompletedBy": null
}

// aiops_policies — 버전 관리되는 정책 (활성 버전은 aiops_settings 가 가리킴)
{
  "_id": 7,
  "aiCallsPerHourLimit": 20,
  "targets": {
    "ecs:was-api": { "minCount": 2, "maxCount": 6, "maxStep": 2,
                     "cooldownOutSec": 300, "cooldownInSec": 900,
                     "rules": { "cpu_high": { "threshold": 0.7, "forSec": 180, "weight": 1.0, "direction": "UP" } } },
    "db:lockdown": { "minPoolSize": 10, "maxPoolSize": 40, "cooldownSec": 180,
                     "l1TtlSec": 1800, "l2TtlSec": 1800 }
  },
  "createdBy": 1,
  "createdAt": "2026-12-20T10:00:00+09:00"
}

// aiops_settings — 실행 모드와 활성 정책 (문서 1개)
{ "_id": "runtime", "mode": "DRY_RUN", "activePolicyVersion": 7, "updatedBy": 1, "updatedAt": "2026-12-20T10:00:00+09:00" }
```

- **Redis 키** (앱 용도는 두 가지로 한정)
  - 쓰기 모드 플래그 `app:write-mode` (`NORMAL` | `READ_ONLY_NON_CRITICAL`, TTL 필수, 축출되지 않도록 Redis 는 `noeviction`). 각 WAS 는 이 플래그를 5초 주기로 캐시하고, Redis 장애 · 키 없음이면 `NORMAL` 로 간주 (fail-open).
  - 관광지 목록 캐시 `places:list:{질의 해시}` (`[가정]` TTL 5분). Redis 장애 시 DB 직접 조회.

### 4-3. 핵심 API 명세 (`F01`: 인증)

#### 로그인
- **Endpoint**: `POST /api/v1/auth/login`
- **Request Body**

```json
{ "email": "traveler@example.com", "password": "********" }
```

- **Response Body** (`200 OK`)

```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
  "accessTokenExpiresIn": 1800,
  "refreshToken": "2c7f1e0a9b...",
  "refreshTokenExpiresIn": 1209600
}
```

#### JWT 계약 (WAS · Agent 두 저장소 공통)
- `Authorization: Bearer {accessToken}`, claim 은 `sub` (memberId) · `role` (`USER` | `ADMIN`) · `exp`. 서명키는 SSM Parameter Store 하나를 두 배포물이 함께 읽습니다.
- WAS 와 Agent 는 코드를 공유하지 않고 이 계약대로 각자 검증합니다. 검증 실패는 `4-8` 의 `401 ERR_UNAUTHORIZED`, 권한 부족은 `403 ERR_FORBIDDEN`.

#### 기타
| Method | Endpoint | 인증 | 요청 | 응답 |
| :---: | :--- | :---: | :--- | :--- |
| `POST` | `/api/v1/members` | 없음 | `{ email, password, nickname }` | `201` `{ memberId, email, nickname }` |
| `POST` | `/api/v1/auth/refresh` | 없음 | `{ refreshToken }` | `200` 로그인과 동일 |
| `POST` | `/api/v1/auth/logout` | 필요 | `{ refreshToken }` | `204` |
| `GET` | `/api/v1/members/me` | 필요 | — | `200` `{ memberId, email, nickname, role }` |

### 4-4. 핵심 API 명세 (`F02` · `F03`: 관광지)

- **Endpoint**: `GET /api/v1/places`
- **Headers**: 인증 불필요
- **Query Parameters**

| 파라미터 | 타입 | 필수 | 기본값 | 설명 |
| :--- | :--- | :---: | :---: | :--- |
| `areaCode` | Integer | 아니오 | `11` (서울) | 법정동 시도 코드 (`lDongRegnCd`, `area_code` 테이블) |
| `sigunguCode` | Integer | 아니오 | - | 법정동 시군구 코드 (`lDongSignguCd`, `area_code` 테이블) |
| `contentTypeId` | Integer | 아니오 | - | 콘텐츠 유형 (12, 14, 15, 25, 28, 32, 38, 39) |
| `keyword` | String | 아니오 | `""` | 관광지명 부분 일치, 최대 50자 |
| `page` | Integer | 아니오 | `0` | 0부터 |
| `size` | Integer | 아니오 | `20` | 1~50 |

- **Response Body** (`200 OK`)

```json
{
  "items": [
    {
      "placeId": 126081,
      "contentTypeId": 12,
      "title": "해운대해수욕장",
      "addr": "부산광역시 해운대구 우동",
      "lat": 35.1586975,
      "lng": 129.1603842,
      "thumbnailUrl": "https://tong.visitkorea.or.kr/...",
      "avgRating": 4.5,
      "reviewCount": 128
    }
  ],
  "page": 0,
  "size": 20,
  "totalCount": 57
}
```

- **상세**: `GET /api/v1/places/{placeId}` → 목록 필드 + `overview`, `sigunguCode`, `syncedAt` (`200`), 없으면 `404 ERR_PLACE_NOT_FOUND`
- **지역 코드**: `GET /api/v1/areas` (인증 불필요) → `200` `{ items: [{ areaCode, name, sigungus: [{ sigunguCode, name }] }] }`

### 4-5. 핵심 API 명세 (`F04`: 리뷰)

| Method | Endpoint | 인증 | 요청 | 응답 |
| :---: | :--- | :---: | :--- | :--- |
| `GET` | `/api/v1/places/{placeId}/reviews?page&size` | 없음 | — | `200` `{ items: [{ reviewId, memberId, nickname, rating, content, createdAt, updatedAt }], page, size, totalCount }` |
| `POST` | `/api/v1/places/{placeId}/reviews` | 필요 | `{ rating, content }` | `201` 리뷰 1건 |
| `PATCH` | `/api/v1/reviews/{reviewId}` | 필요 (작성자) | `{ rating?, content? }` | `200` 리뷰 1건 |
| `DELETE` | `/api/v1/reviews/{reviewId}` | 필요 (작성자) | — | `204` |

### 4-6. 핵심 API 명세 (`F05`: 여행 일정)

#### 일정 생성
- **Endpoint**: `POST /api/v1/plans` (전체 수정은 `PUT /api/v1/plans/{planId}`, 같은 본문)
- **Headers**: `Authorization: Bearer {JWT_ACCESS_TOKEN}`
- **Request Body**

```json
{
  "title": "부산 2박 3일",
  "startDate": "2027-01-01",
  "endDate": "2027-01-03",
  "days": [
    { "dayNo": 1, "items": [ { "placeId": 126081, "memo": "오전" }, { "placeId": 126079 } ] },
    { "dayNo": 2, "items": [ { "placeId": 2715601 } ] }
  ]
}
```

- **Response Body** (`201 Created`)

```json
{
  "planId": 101,
  "title": "부산 2박 3일",
  "startDate": "2027-01-01",
  "endDate": "2027-01-03",
  "days": [
    {
      "dayNo": 1,
      "items": [
        { "itemId": 501, "seq": 1, "placeId": 126081, "title": "해운대해수욕장",
          "lat": 35.1586975, "lng": 129.1603842, "memo": "오전" }
      ]
    }
  ],
  "createdAt": "2026-12-20T16:07:30+09:00"
}
```

#### 기타
| Method | Endpoint | 요청 | 응답 |
| :---: | :--- | :--- | :--- |
| `GET` | `/api/v1/plans` | — | `200` `{ items: [{ planId, title, startDate, endDate, placeCount, createdAt }] }` 최신순 |
| `GET` | `/api/v1/plans/{planId}` | — | `200` 생성 응답과 동일 |
| `DELETE` | `/api/v1/plans/{planId}` | — | `204` |
| `POST` | `/api/v1/plans/{planId}/items` | `{ dayNo, placeId, memo? }` | `201` `{ itemId, dayNo, seq, placeId }` (해당 일차 맨 뒤) |

### 4-7. 핵심 API 명세 (`A08` · `A09`: AIOps 콘솔, `ADMIN` 전용)

- AIOps API 는 ALB 가 Agent 로 라우팅합니다. Agent 는 WAS 와 같은 JWT 서명키 (SSM) 로 토큰을 검증하고 `role` claim 이 `ADMIN` 인지 확인합니다.

| Method | Endpoint | 요청 | 응답 |
| :---: | :--- | :--- | :--- |
| `GET` | `/api/v1/aiops/status` | — | `200` `{ mode, wasTasks: { running, desired, min, max }, p95Ms, error5xxRate, pgConnUsage, lockdownLevel, stale: [target], activeDecisionId }` |
| `GET` | `/api/v1/aiops/events?status&target&page&size` | — | `200` 이벤트 목록 |
| `GET` | `/api/v1/aiops/decisions?status&target&page&size` | — | `200` 결정 목록 (`decisionId`, `target`, `diagnosis`, `action`, `status`, `createdAt`) |
| `GET` | `/api/v1/aiops/decisions/{decisionId}` | — | `200` `aiops_decisions` 문서 (4-2) |
| `GET` | `/api/v1/aiops/decisions/{decisionId}/metrics` | — | `200` `{ from, to, series: [{ name, points: [[epochSec, value]] }] }` (결정 전 15분 ~ 관찰 구간 끝) |
| `POST` | `/api/v1/aiops/decisions/{decisionId}/approve` | `{ comment? }` | `202` 실행 시작 (재검증 실패 시 `409`) |
| `POST` | `/api/v1/aiops/decisions/{decisionId}/reject` | `{ comment? }` | `200` `REJECTED` |
| `POST` | `/api/v1/aiops/decisions/{decisionId}/rollback` | `{ comment? }` | `202` 롤백 시작 (현재 값 ≠ `after` 면 `409`) |
| `POST` | `/api/v1/aiops/decisions/{decisionId}/manual-complete` | `{ comment? }` | `200` `MANUAL_DONE` (`MANUAL_ACTION_REQUIRED` 에서만) |
| `PUT` | `/api/v1/aiops/mode` | `{ mode }` | `200` (실행 모드를 바꾸는 유일한 경로) |
| `GET` | `/api/v1/aiops/policies?page&size` | — | `200` 정책 버전 목록 (`version`, `createdBy`, `createdAt`, `active`) |
| `GET` | `/api/v1/aiops/policies/current` | — | `200` 활성 `aiops_policies` 문서 |
| `PUT` | `/api/v1/aiops/policies` | 정책 전체 (`mode` 없음) | `201` 새 버전 생성 후 활성화 |
| `POST` | `/api/v1/aiops/policies/{version}/activate` | — | `200` 해당 버전 활성화 (되돌리기) |
| `POST` | `/internal/v1/alerts` | Alertmanager webhook 표준 본문, `Authorization: Bearer {웹훅 토큰}` | `202` (VPC 내부 전용, ALB 비노출, 토큰 불일치 `401`) |

### 4-8. 공통 에러 응답 규격

#### 에러 응답 JSON 포맷 (RFC 9457 ProblemDetail + `code`)

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "여행 기간은 1일에서 30일 사이여야 합니다.",
  "code": "ERR_INVALID_PLAN"
}
```

- 이 절은 WAS · Agent 두 저장소의 공통 계약입니다 (코드 공유 없음). 모든 에러 응답 (WAS · Agent) 에 `code` 를 넣습니다. 앱 예외뿐 아니라 아래도 `ERR_*` 코드로 매핑합니다.
  - 표준 MVC 예외: 본문 파싱 실패 · Bean Validation 위반 · 파라미터 타입 오류 (`400` → `ERR_INVALID_INPUT`), 없는 경로 (`404` → `ERR_NOT_FOUND`), 지원하지 않는 메서드 (`405` → `ERR_METHOD_NOT_ALLOWED`)
  - Spring Security: 인증 실패 (`AuthenticationEntryPoint`, `401` → `ERR_UNAUTHORIZED`), 권한 부족 (`AccessDeniedHandler`, `403` → `ERR_FORBIDDEN`)
- 5xx 응답의 `detail` 에는 내부 정보를 싣지 않습니다 (서버 로그로만 남김, 이미 구현).
- **구현 반영 필요**: 현재 골격의 `ErrorCode` 이름 `NOT_FOUND` · `INTERNAL_ERROR` 는 각각 `ERR_NOT_FOUND` · `ERR_INTERNAL` 로 맞출 예정입니다 (관련 테스트 기대값 포함).

#### 에러 코드 표

| HTTP 상태 | 에러 코드 | 발생 조건 | 화면 처리 |
| :---: | :--- | :--- | :--- |
| `400` | `ERR_INVALID_INPUT` | 요청 형식 위반 (회원 입력, 리뷰 별점 · 내용, 일정 제목, 페이지 · 크기, 본문 파싱 실패 등 Bean Validation 위반) | 입력창 하단 경고 |
| `400` | `ERR_INVALID_FILTER` | 관광지 필터 코드 (`area_code` 에 없는 지역 · 시군구, 콘텐츠 유형) · 키워드 길이 오류 | 필터 영역 경고 |
| `400` | `ERR_INVALID_PLAN` | 일정 기간 · 일차 · 항목 수 위반, 존재하지 않는 관광지 포함 | 위반 위치 경고 |
| `400` | `ERR_POLICY_INVALID` | AIOps 정책 범위 · 형식 위반 (후보 감지 규칙 값보다 낮은 임계값 포함) | 해당 항목 강조 |
| `400` | `ERR_TARGET_NOT_ALLOWED` | 허용 목록 밖 최적화 대상 | 해당 항목 강조 |
| `401` | `ERR_UNAUTHORIZED` | access 토큰 없음 · 만료 · 서명 불일치, Alertmanager 웹훅 bearer 토큰 불일치 | 로그인 페이지 이동 |
| `401` | `ERR_LOGIN_FAILED` | 이메일 · 비밀번호 불일치 | 로그인 폼 경고 |
| `401` | `ERR_INVALID_TOKEN` | refresh 토큰 만료 · 폐기 · 재사용 | 로그인 페이지 이동 |
| `403` | `ERR_FORBIDDEN` | 권한 부족 (`USER` 의 AIOps 접근 등) | 권한 안내 |
| `403` | `ERR_REVIEW_FORBIDDEN` | 다른 회원 리뷰 수정 · 삭제 | 권한 안내 토스트 |
| `403` | `ERR_PLAN_FORBIDDEN` | 다른 회원 일정 접근 · 항목 추가 | 권한 안내 토스트 |
| `404` | `ERR_NOT_FOUND` | 없는 경로 (표준 MVC) | 상단 토스트 |
| `404` | `ERR_PLACE_NOT_FOUND` | 없는 관광지 (상세 · 리뷰) | 탐색 화면 이동 |
| `404` | `ERR_REVIEW_NOT_FOUND` | 없는 리뷰 | 목록 새로고침 |
| `404` | `ERR_PLAN_NOT_FOUND` | 없는 일정 | 일정 목록 이동 |
| `404` | `ERR_DECISION_NOT_FOUND` | 없는 AIOps 결정 | 대시보드 이동 |
| `405` | `ERR_METHOD_NOT_ALLOWED` | 지원하지 않는 HTTP 메서드 | 상단 토스트 |
| `409` | `ERR_EMAIL_DUPLICATED` | 가입 이메일 중복 | 이메일 입력창 경고 |
| `409` | `ERR_REVIEW_DUPLICATED` | 같은 관광지 리뷰 중복 | 내 리뷰로 이동 |
| `409` | `ERR_DECISION_STATE` | 상태가 맞지 않는 승인 · 거절 · 롤백 · 완료 표시, 승인 시점 현재 값 ≠ `before`, 롤백 시점 현재 값 ≠ `after` | 새로고침 안내 |
| `503` | `ERR_SERVICE_READ_ONLY` | DB 락다운 L2 중 비핵심 쓰기 | 재시도 안내 (`Retry-After`) |
| `500` | `ERR_INTERNAL` | 예상하지 못한 서버 오류 | 상단 토스트 + `[다시 시도]` |

---

## 5. AI 명세 리뷰 (Spec Review) 보완 이력

구현 착수 전 AI 명세 리뷰를 통해 아래 설계 결함을 사전에 적발하고 본 문서(0~4장, 6장)에 반영했습니다. 아키텍처 초안 (`Diagrams`) 을 이미지로 렌더링해 확인한 결과도 포함합니다. 1회차 행은 기록으로 남기고, 뒤 회차에서 바뀐 내용은 뒤 회차 행이 우선합니다. 3회차는 팀 결정 (`5-1`) 반영입니다.

| 회차 | 심각도 | 해당 섹션 | AI가 적발한 명세 결함 | 팀의 결정 & `PROJECT_SPEC.md` 보완 |
| :---: | :---: | :--- | :--- | :--- |
| 1 | **상** | 아키텍처 초안 | PgBouncer 3대가 각각 PostgreSQL · Redis · MongoDB 앞에 있음. PgBouncer 는 PostgreSQL 프로토콜 전용이라 Redis · MongoDB 앞에서는 동작하지 않음 | PgBouncer 는 PostgreSQL 앞에만 둠. Redis 는 PgBouncer 를 거치지 않음 (3회차부터 Nginx `stream` 경유), MongoDB 는 드라이버 커넥션 풀로 직접 연결 (`4-0` 반영) |
| 1 | **상** | 아키텍처 초안 | PostgreSQL · Redis · MongoDB 를 Auto Scaling group 으로 묶음. 상태를 가진 DB 는 인스턴스를 늘려도 데이터 · 복제가 자동으로 따라오지 않음 | ASG 는 "같은 수 유지 (자가 복구)" 용도로만 사용. 스케일 대상은 무상태 WAS 로 한정하고, DB 확장은 `A11` (Could) 로 분리 (`1-1`, `1-9` 반영). **2회차 `D8` 로 대체** |
| 1 | **상** | `A03` AI 판단 | AI 출력을 그대로 실행하면 잘못된 대상 · 과도한 스케일 · 무한 반복 위험 | AI 출력과 분리된 결정적 가드레일 (`A04`) 추가: 허용 대상 · 범위 · 쿨다운 · 신뢰도 · 승인 · 실행 모드 (`1-9` 반영) |
| 1 | **상** | `A06` DB 락다운 | "DB 락다운" 의 동작이 정의되지 않음. 전체 차단이면 서비스 장애와 같음 | L1 (커넥션 제한) → L2 (비핵심 쓰기 차단) → L3 (일시정지, 승인 필수) 단계 정의, 각 단계에 TTL 자동 해제 (`1-10` 반영, 팀 합의 필요). **2회차 `D1` 로 보완** |
| 1 | **중** | 아키텍처 초안 | 화살표 방향이 데이터 흐름과 반대 (AI → Prometheus). AI 가 받는 입력 경로가 불명확 | Prometheus → Alertmanager webhook → AI (트리거), AI → Prometheus (PromQL 조회) 로 정리 (`4-0` 반영) |
| 1 | **중** | `A01` 수집 | ALB 는 Prometheus 형식 지표를 직접 내보내지 않음. "ALB 트래픽 라우팅 데이터" 의 수집 경로 없음 | CloudWatch ALB 지표를 cloudwatch_exporter 로 Prometheus 에 수집 (타깃 그룹별 1분 해상도) (`1-8` 반영) |
| 1 | **중** | 비용 · 가용성 | NAT · AI · 모니터링을 각 EC2 1대로 운영하면 단일 장애점. 특히 AI Agent 가 죽으면 최적화가 멈춤 | Fail-Static 원칙: Agent · 모니터링 장애 시 현재 용량 유지, 락다운은 TTL 로 자동 해제. NAT 장애 영향을 문서화 (`NF2`, `1-10`, `4-0` 반영). **2회차 `D7` 로 보완** |
| 1 | **중** | `A02` 트리거 | 임계값만으로 트리거하면 같은 장애에 AI 가 반복 호출되어 비용 증가 | 열린 이벤트 중복 제거 · 쿨다운 · 시간당 호출 상한 추가 (`1-8`, `NF6` 반영) |
| 1 | **중** | 아키텍처 초안 | WAS 앞단 Nginx 가 DB 계층 (Private subnet) 에 있어 역할이 불명확 (DB 프록시인지 API 게이트웨이인지) | 2회차까지는 제외했다가, 3회차 팀 결정으로 **DB 계층 TCP 프록시 (Nginx `stream`)** 로 재반영. ALB 는 직접 ECS 로 라우팅하고, Nginx 는 앱 → PgBouncer · Redis 연결을 중계 (MongoDB 제외) (`4-0`, `NF2` 반영) |
| 1 | **하** | 아키텍처 초안 | ECS 가 2개 그룹으로 그려져 있으나 서비스 분리인지 AZ 분산인지 불명확 | 3회차 팀 결정: 2그룹은 다이어그램 표현일 뿐, 단일 ECS 서비스 `was-api` (2개 AZ 일반 분산) (`4-0` 반영) |
| 1 | **하** | `A03` | AI 가 "최적화하지 않음" 을 낼 수 없으면 모든 이벤트가 조치로 이어짐 | `optimize: false` · `NO_ACTION` · `TRANSIENT` 진단 허용 (`1-9` 반영) |
| 2 (`D1`) | **상** | `A06` DB 락다운 | L1 원복이 Agent 생존에 의존. L3 `PAUSE` 를 Agent 가 자동 실행하면 Agent 오판이 전면 장애로 번짐. Redis 장애 시 L2 플래그 해석 미정, 롤백 실패 상태 없음 | L1 원복은 PgBouncer EC2 의 독립 워치독 (systemd timer + 만료 시각 파일) 이 보장. L3 는 Agent 가 실행하지 않고 `MANUAL_ACTION_REQUIRED` 로 권고 + Bastion 수동 런북 (`PAUSE` 타임아웃 주의). L2 는 Redis 장애 시 `NORMAL` (fail-open). `ROLLBACK_FAILED` + 운영자 알림 추가. `lock_timeout` · `statement_timeout` 강화는 Could (`1-10` 반영) |
| 2 (`D2`) | **상** | `A07` 검증 · 롤백 | 모든 조치를 같은 지표 · 같은 롤백으로 처리. L1 을 PgBouncer 대기로 판정하면 항상 악화로 보임. SCALE_OUT 이 무효일 때 롤백하면 DB 원인을 놓침 | 조치별 성공 지표 분리 (L1 은 PG 락 대기 · PG CPU · ALB p95). 비대칭 롤백: SCALE_OUT 무효 → `ESCALATED` 재진단, SCALE_IN 악화 → 즉시 원복, 락다운 무효 → 다음 단계 후보 (L1→L2 자동 상향은 가드레일 통과 시). 롤백도 결정으로 기록, 범위 검사만. `SC3` 를 같은 경로로 수정 (`0-1`, `1-10` 반영) |
| 2 (`D3`) | **상** | `A02` 감지 | 임계값이 Prometheus 규칙과 Agent 정책 두 곳에 있어 `S08` 편집이 실제 판정에 반영되지 않음. 축소 방향 · 임계값 0 규칙에 점수식이 맞지 않음 | 임계값 원본을 Agent 정책 하나로 단일화: Prometheus 는 고정 "후보 감지" 규칙만, 점수 · 임계값은 Agent 가 PromQL 로 평가. 축소 점수식 `(t−x)/t` 분리, 임계값 0 규칙은 boolean 조건 (`1-8`, `S08` 반영) |
| 2 (`D4`) | **상** | `A02` 이벤트 | 이벤트 상태 전이 · 종결 조건이 없어 중복 제거가 영구 억제로 바뀔 수 있음. 승인 시점에 상태가 바뀌었을 수 있음 | 이벤트 수명주기 전이표 (OPEN → DECIDED → CLOSED / SUPPRESSED / STALE), 결정 종결 시 이벤트 종결, 재발화는 새 이벤트. `{target}` + `status: OPEN` 부분 유니크 인덱스. 승인 시점 가드레일 · 현재 상태 재검증 (`409 ERR_DECISION_STATE`) (`1-8`, `1-11`, `4-2` 반영) |
| 2 (`D5`) | **상** | `A05` 스케일 | ECS 시작 유형 미정, Application Auto Scaling · Terraform 과 `desiredCount` 를 두고 경합, 배포 중 변경 위험 | Fargate 명시, Application Auto Scaling 미사용, Terraform `ignore_changes = [desired_count]`, 실행 전 `DescribeServices` 로 배포 확인 (있으면 보류), 롤백은 현재 값 == `after` 일 때만 (CAS) (`1-10` 반영) |
| 2 (`D6`) | **중** | `A04` 가드레일 | 감지 대상과 조치 대상이 섞여 있고 락다운 단계마다 대상이 달라 쿨다운 · 동시 실행 통제가 어긋남. 기본 정책이 DB 병목에도 스케일 아웃. Redis 용도 불명 | 감지 → 조치 매핑표, 락다운은 단일 대상 `db:lockdown` + `level`. 전역 뮤텍스 (활성 결정 하나). 기본 정책 SCALE_OUT 은 PgBouncer 대기 0 일 때만. Redis 규칙은 알림 전용, Redis 앱 용도는 쓰기 모드 플래그 + 목록 캐시 (`1-8`, `1-9`, `4-2` 반영) |
| 2 (`D7`) | **중** | `4-0` NAT | NAT 장애 영향 목록이 LLM · TourAPI · ECR 뿐이라 Agent 의 AWS API · 지표 수집 중단이 빠짐 | 영향 목록 보완 (AWS API · CloudWatch · SSM, cloudwatch_exporter, 새 태스크 ECR pull · 로그, LLM, TourAPI). S3 Gateway 엔드포인트 (무료), NAT 인스턴스 자동 복구, 인터페이스 엔드포인트는 비용 리포트에서 비교 (`4-0`, WBS `6.3` 반영) |
| 2 (`D8`) | **중** | `4-0` 데이터 계층 | DB EC2 의 ASG 자가 복구는 EBS 데이터를 잃을 수 있음. MongoDB 를 감사 저장소로만 두기엔 운영 부담. 감사 기록 실패 시 동작 미정 | DB EC2 는 ASG 대신 EC2 auto-recovery (EBS 유지) + 백업. MongoDB 는 원안대로 유지 (3회차에 확정, PG JSONB 대체안 기각). 감사 기록 실패 시 실행 금지 (fail-closed) (`NF5`, `1-9`, `4-0` 반영) |
| 2 (`D9`) | **상** | `4-0` PgBouncer | pool mode 미정. transaction 모드에서 PgJDBC 서버 prepared statement · Flyway · Batch 메타 작업이 깨질 수 있음. 커넥션 상한 계산 없음 | pool mode `transaction`, PgJDBC `prepareThreshold=0`, Flyway · Spring Batch 메타는 PgBouncer 우회 (3회차부터 Nginx 의 PG 직결 포트). 커넥션 예산표 추가 (`4-0` 반영) |
| 2 (`D10`) | **상** | `A02` · `A08` 보안 | 웹훅 "서명" 은 Alertmanager 가 지원하지 않음. `/internal/*` 노출 범위, Agent 의 JWT 검증 방법, Agent 배포 형태 미정 | 웹훅은 bearer 토큰 (SSM) + 보안 그룹으로 Monitoring EC2 만 허용. `/internal/*` ALB 비노출. Agent 는 WAS 와 같은 JWT 서명키 (SSM) 로 검증, `role` claim. Agent 는 별도 Spring Boot 배포물 (저장소는 3회차에 별도 저장소로 결정). Agent 장애 시 수동 런북 (`1-8`, `1-9`, `1-10`, `4-7` 반영) |
| 2 (`D11`) | **중** | `A01` 수집 | 5xx 비율 분모 · ELB 5xx 누락. Fargate 에는 node_exporter 가 없어 WAS CPU 출처 불명. WAS 태스크 탐색 방법 없음. 관찰 구간이 새 태스크 기동 시간을 고려하지 않음 | ALB `RequestCount` · `HTTPCode_ELB_5XX_Count` 추가, 5xx 비율 = (Target 5XX + ELB 5XX) / RequestCount. WAS CPU 는 `AWS/ECS CPUUtilization`, WAS 주 판정 지표는 Micrometer (15초), Cloud Map DNS SD. 관찰 구간 = 2분 안정화 + 5분 (`1-8`, `1-10` 반영) |
| 2 (`D12`) | **중** | `F06` 배치 | `areaBasedList2` 만으로는 삭제 · 비공개 전환을 알 수 없음. `overview` 재시작이 JobInstance 재시작에 의존. 지역 코드 원본 없음 | 증분은 `areaBasedSyncList2` (`showflag`), 비공개는 `is_visible=false`. `overview` 는 `overview IS NULL` 기준 별도 step. 일일 한도 `[가정]`, 운영계정 신청 WBS 추가. `area_code` 테이블 + `GET /api/v1/areas`. 지역 코드는 법정동 코드 (`ldongCode2`) 채택, 결정 D-008 (`1-7`, `4-1`, `4-4` 반영) |
| 2 (`D13`) | **중** | AC · API · 화면 교차 | 없는 관광지가 `400` 인데 코드는 `ERR_PLACE_NOT_FOUND`. 표준 예외 · 보안 예외에 `code` 없음. 상태 바 · 지표 시계열 · 정책 되돌리기 · 일정에 추가 API 없음. 모드가 정책과 별도 API 양쪽에 있음. 화면 에러 상태 누락 | `ERR_INVALID_PLAN` · `ERR_INVALID_INPUT` 로 통일, 모든 에러에 `code` (401 · 403 · 404 · 405 포함), `ERR_NOT_FOUND` 추가. `status` · `metrics` · `activate` · `plans/{id}/items` · `manual-complete` API 추가, 모드는 `PUT /mode` 한 곳. `aiInput` 원문 저장. 좌표 NULL 처리, ADMIN 부트스트랩, 웹훅 `401`, 화면 에러 상태 보완 (`1-3`~`1-11`, `3`, `4` 반영) |
| 2 (`D14`) | **중** | `6` WBS · 간트 | 담당자 한 명이 같은 날 두 작업을 맡음, 공휴일 미반영, 상위 작업 기간이 하위와 다름, 간트와 날짜 표 불일치, 임계값 측정이 AIOps 구현보다 늦음, 필수 작업 누락 | 공휴일 제외, 예비 부하측정 · A10 · Security · Micrometer · Alertmanager · Terraform state · 백업 리허설 · TourAPI 운영키 작업 추가, 날짜 표를 간트 계산과 일치 (`6` 반영). 기간 · 담당 배치는 3회차 결정으로 다시 짬 |
| 2 (`D15`) | **하** | `NF4` · `A03` | 승인이 필요한 결정에도 "실행 시작 60초" 가 적용됨. LLM 을 외부 API 로 쓰면 인프라 지표가 외부로 나감 | `NF4` 60초는 승인 불필요 결정에 한함. LLM 위치는 3회차에 외부 LLM API 로 결정 (`NF4`, `NF7`, `1-9` 반영) |
| 3 | — | `5-1` 결정 | LLM 위치 미정 | 외부 LLM API 확정, 전송 전 비밀값 · 식별 정보 제외 (`NF7`, `1-9`) |
| 3 | — | `5-1` 결정 | AIOps 저장소 미정 | MongoDB 유지 확정 (`4-0`, `4-2`) |
| 3 | — | `5-1` 결정 | Nginx 역할 미정 | DB 계층 TCP 프록시 (Nginx `stream`) 로 재반영, MongoDB 는 드라이버 직접, 단일 장애점 대책 · 커넥션 예산 갱신 (`NF2`, `1-8`, `4-0`) |
| 3 | — | `5-1` 결정 | ECS 2그룹 해석 미정 | 단일 ECS 서비스 `was-api` (`4-0`) |
| 3 | — | `5-1` 결정 | DB 락다운 단계 정의 미승인 | L1 · L2 자동, L3 수동 런북 확정 (`1-10`) |
| 3 | — | `5-1` 결정 | 기간 · 담당 미정, Must 만으로 일정이 꽉 참 | 고정 마감 없이 빠르게 진행, jiho · juhyun 공동 작업. Must 후 Should · Could 까지 일정에 포함 (`0`, `6`) |
| 3 | — | `5-1` 결정 | Agent 저장소 구성 미정 | `00sUltimate` 조직의 별도 저장소, `4-3` · `4-8` 공통 계약 (`1-9`, `4-3`, `4-8`, WBS `2.4`) |

### 5-1. 팀 결정 사항

#### 결정 완료

| 항목 | 결정 내용 | 결정일 | 결정자 | 반영 섹션 |
| :--- | :--- | :---: | :---: | :--- |
| LLM 위치 | 외부 LLM API (NAT 경유). 전송 전 비밀값 · 식별 정보 제외 | 2026-12-10 | 팀 | `NF7`, `1-9`, `4-0` |
| AIOps 저장소 | MongoDB 유지 (PostgreSQL `aiops` 스키마 JSONB 대체안 기각) | 2026-12-10 | 팀 | `4-0`, `4-2` |
| Nginx 역할 | DB 계층 TCP 프록시 (Nginx `stream`): 앱 → Nginx → PgBouncer → PostgreSQL, 앱 → Nginx → Redis. MongoDB 는 드라이버 직접 연결. EC2 auto-recovery, AIOps 최적화 대상 아님 | 2026-12-10 | 팀 | `NF2`, `1-8`, `4-0` |
| 지역 코드 체계 (D-008) | TourAPI 구 지역코드 대신 법정동 코드 (`ldongCode2`, 시도 `lDongRegnCd` · 시군구 `lDongSignguCd`) 채택. 테이블 · 컬럼 · 파라미터 이름은 유지하고 값만 바뀜 | 2026-12-11 | 팀 | `1-4`, `1-7`, `4-1`, `4-4` |
| ECS 2그룹 해석 | 다이어그램 표현일 뿐, 단일 ECS 서비스 `was-api` (2개 AZ 일반 분산) | 2026-12-10 | 팀 | `4-0` |
| DB 락다운 단계 정의 | L1 · L2 자동, L3 운영자 수동 런북 (TTL 등 수치는 `[가정]` 유지) | 2026-12-10 | 팀 | `1-10` |
| 프로젝트 기간 · 담당 | 고정 마감 없이 빠르게 진행 (2026-12-10 시작). jiho · juhyun 공동 작업, 역할 구분 없음 | 2026-12-10 | 팀 | `0`, `6` |
| Agent 저장소 구성 | GitHub 조직 `00sUltimate` 아래 별도 저장소. 코드 공유 없이 `4-3` (JWT) · `4-8` (에러) 를 공통 계약으로 따름 | 2026-12-10 | 팀 | `1-9`, `4-3`, `4-8`, WBS `2.4` |
| 데이터 계층 저장소 (D-022) | PostgreSQL · PgBouncer · Redis · MongoDB · Nginx `stream` 은 이 저장소가 아니라 `00sUltimate/DockerSource` 에서 컨테이너 이미지 (Dockerfile + 설정) 로 관리. 비밀값은 실행 시 주입. EC2 생성 Terraform 은 별도 관리 | 2026-12-11 | 팀 | `4-0`, WBS `2.2` |
| cloudwatch_exporter 제외 (D-024) | CloudWatch 지표 수집 (cloudwatch_exporter) 을 쓰지 않음. 이상 감지 지표는 WAS Micrometer (Cloud Map DNS SD) 로 일원화. ALB 자체 503 · 504 는 감지 지표에 포함되지 않음 | 2026-12-11 | 팀 | `1-8`, `4-0`, WBS `5.1` |

#### 남은 미결 · 확인 필요

| 항목 | 내용 | 정하는 곳 |
| :--- | :--- | :--- |
| LLM 모델 · 호출 비용 상한 | 외부 LLM API 중 어떤 모델을 쓸지, 시간당 호출 상한 (`[가정]` 20회) 확정 | WBS `1.3` |

---

## 6. WBS 및 일정 계획 (목표 일정)

- **시작**: 2026-12-10. 고정 마감 없이 빠르게 진행하며, 아래 날짜는 목표입니다. 주말과 공휴일 (2026-12-25, 2027-01-01) 은 빼고 영업일로 계산합니다.
- **담당**: jiho · juhyun 공동 작업 (역할 구분 없음). 의존 관계가 없는 작업은 병렬로 진행하되, 두 사람이므로 같은 날 진행하는 작업은 최대 2개입니다.
- **순서**: Must 작업 (`1.x`~`6.x`) 을 먼저 하고, 이어서 Should · Could 작업 (`7.x`) 을 합니다. Must 작업이 앞 작업을 기다리는 동안 한 사람이 비면, 의존이 없는 `7.x` 작업을 당겨서 합니다.
- **원본**: `6-2` 의 Mermaid 간트가 일정의 원본이고, `6-3` 날짜 표는 간트 계산과 같아야 합니다. 선행작업 열에는 "동시 2작업" 을 지키려고 넣은 순서 의존도 포함됩니다.

### 6-1. WBS (작업 분해 목록)

| WBS Code | 작업명 | 산출물 / 완료기준 | 담당 | 예상기간(일) | 선행작업 |
| :---: | :--- | :--- | :---: | :---: | :---: |
| `1.0` | **기획** | 본 문서 Spec Freeze | 공동 | 2 | - |
| `1.1` | 요구사항 · AC 정의 | `0`, `1` 장 확정 | 공동 | 1 | - |
| `1.2` | 아키텍처 · 화면 설계 | `3`, `4-0` 장 확정, 와이어프레임 | 공동 | 1 | `1.1` |
| `1.3` | AI 명세 리뷰 반영 · LLM 모델 선정 | `5` 장 반영, LLM 모델 · 호출 비용 상한 결정 | 공동 | 1 | `1.1` |
| `1.4` | TourAPI 운영계정 활용 신청 | 신청 제출 (마일스톤, 승인 대기는 일정 밖) | 공동 | 0 | `1.1` |
| `2.0` | **인프라 (IaC)** | `terraform apply` 로 전체 환경 생성, Agent 저장소 배포 경로 | 공동 | 7 | `1.2` |
| `2.1` | Terraform state 부트스트랩 · 네트워크 · Bastion · NAT Instance | state 용 S3 + DynamoDB 잠금 생성, VPC · 서브넷 · 라우팅 · S3 Gateway 엔드포인트, NAT 자동 복구, Bastion 접속 확인 | 공동 | 1 | `1.2` |
| `2.2` | 데이터 계층 EC2 · Nginx stream | PostgreSQL + PgBouncer (transaction, L1 워치독) · Redis · MongoDB · Nginx `stream` (PgBouncer · PG 직결 포트 · Redis 중계) 기동 (이미지 · 설정은 `00sUltimate/DockerSource` 저장소), EC2 auto-recovery, 백업 스크립트 (WAL 아카이브 → S3) | 공동 | 3 | `2.1` |
| `2.3` | ECS (Fargate) · ALB · ECR · CI/CD | GitHub Actions → ECR → ECS 배포 성공, `ignore_changes = [desired_count]`, `/internal/*` ALB 비노출, Cloud Map 등록 | 공동 | 2 | `2.2` |
| `2.4` | Agent 저장소 생성 · CI/CD | `00sUltimate` 조직에 Agent 저장소 생성, GitHub Actions → Agent EC2 배포 성공 | 공동 | 1 | `2.3`, `1.3` |
| `3.0` | **여행 서비스 BE** | `F01`~`F06` AC 통과 | 공동 | 7 | `1.3` |
| `3.1` | Spring Security · JWT · `F01` 회원 · Micrometer 노출 | 인증 API 통합 테스트 통과, `4-3` JWT 계약 · `4-8` 의 `ERR_*` 응답 (EntryPoint · AccessDeniedHandler), ADMIN 부트스트랩, `micrometer-registry-prometheus` 추가 · `/actuator/prometheus` 노출 | 공동 | 2 | `1.3` |
| `3.2` | `F06` TourAPI 적재 배치 | 1개 지역 전체 적재 + `areaBasedSyncList2` 증분 · `is_visible` · `overview` step 확인, `area_code` 적재 | 공동 | 2 | `3.1` |
| `3.3` | `F02` · `F03` 관광지 조회 · 지역 코드 | 필터 · 페이지 · 좌표 응답, `GET /api/v1/areas`, 목록 캐시 | 공동 | 1 | `3.2` |
| `3.4` | `F04` 리뷰 · `F05` 일정 | 소유권 · 트랜잭션 · 항목 추가 API · 락다운 503 처리 | 공동 | 2 | `3.3` |
| `4.0` | **FE** | `S01`~`S07` 4상태 구현 (`S08` 은 `7.3`) | 공동 | 6 | `3.4`, `1.2` |
| `4.1` | `S01`~`S05` 서비스 화면 | 실 API 연동, 카카오맵 마커 (좌표 없으면 목록만) · 일차별 경로, 일정에 추가 모달 | 공동 | 4 | `3.4`, `1.2` |
| `4.2` | `S06` · `S07` AIOps 콘솔 (Mock 선연동) | 상태 바 · 승인 · 롤백 · 수동 조치 완료 표시 동작 | 공동 | 2 | `4.1` |
| `5.0` | **관측 · AIOps** | `A01`~`A08` AC 통과 | 공동 | 11 | `2.4`, `3.1` |
| `5.1` | `A01` 수집 · 대시보드 | 모든 exporter (nginx 포함) · WAS Micrometer (Cloud Map DNS SD) Grafana 표시 | 공동 | 2 | `2.4`, `3.1` |
| `5.2` | Alertmanager 설정 | 후보 감지 규칙, Agent 웹훅 (bearer 토큰 · 보안 그룹), Redis · Nginx 알림 전용 라우트 | 공동 | 1 | `5.1` |
| `5.3` | 예비 부하측정 (태스크당 처리량) | Bastion k6 로 태스크당 처리량 측정 → 정책 v1 임계값 초안 | 공동 | 1 | `5.2`, `3.3` |
| `5.4` | `A02` 판정 · 점수화 · 트리거 | 이벤트 수명주기 · 부분 유니크 인덱스, 부하로 이벤트 1회 생성 · 중복 제거 확인 | 공동 | 2 | `4.1`, `5.2`, `2.4` |
| `5.5` | `A03` · `A04` AI 판단 · 가드레일 | 계약 위반 · 범위 위반 · 뮤텍스 · L3 권고 · fail-closed · LLM 전송 전 비밀값 제외 테스트 통과 | 공동 | 2 | `5.4`, `1.3` |
| `5.6` | `A05` · `A06` · `A07` 실행 · 검증 · 롤백 | DRY_RUN → AUTO 전환 후 `SC2` · `SC3` 재현, 워치독 원복 · CAS 롤백 · `ESCALATED` 확인, L3 런북 문서 | 공동 | 2 | `5.5`, `5.3` |
| `5.7` | `A08` 콘솔 API · Agent JWT 검증 | 상태 · 지표 시계열 · 승인 재검증 `409` · 만료 · 수동 조치 완료 · 실행 모드 전환, `4-3` · `4-8` 계약대로 Agent 측 JWT 검증 · `ERR_*` 응답 | 공동 | 1 | `5.6` |
| `6.0` | **통합 · 검증** | 부하테스트 리포트, 제출 문서 | 공동 | 5 | `3.4`, `4.2`, `5.7` |
| `6.1` | FE-BE 연동 · AC 통합 테스트 | 전 Must 기능 AC 체크리스트 통과 | 공동 | 2 | `3.4`, `4.2`, `5.7` |
| `6.2` | 부하테스트 (Bastion, k6) · 임계값 확정 | 태스크당 처리량 재측정 → 정책 임계값 확정, `SC2` · `SC3` 시연 | 공동 | 2 | `6.1`, `5.6` |
| `6.3` | 비용 리포트 · 제출 문서 | 관리형 대비 비용 비교 (NAT · 인터페이스 엔드포인트 포함), 제출용 README.md · 산출물 캡처 | 공동 | 1 | `6.2` |
| `7.0` | **Must 이후 단계 (Should · Could)** | Should · Could 기능 구현 | 공동 | 14 | `4.2`, `5.6` |
| `7.1` | `A10` 저부하 스케일 인 `[Should]` | 축소 점수 · 악화 시 즉시 원복 확인, `SCALE_IN` 허용 조치 편입 | 공동 | 1 | `5.6` |
| `7.2` | 백업 · 복구 리허설 `[Should]` | PostgreSQL · MongoDB 복원, Nginx EC2 복구로 `NF2` RPO · RTO `[가정]` 검증 | 공동 | 1 | `4.2`, `2.2` |
| `7.3` | `A09` 정책 편집 · 버전 되돌리기 (`S08` 포함) `[Should]` | 정책 저장 · `activate` 되돌리기 · `ERR_POLICY_INVALID` | 공동 | 3 | `5.7`, `7.1` |
| `7.4` | `lock_timeout` · `statement_timeout` 강화 `[Could]` | 장기 락 자동 종료 설정 · 부하 재검증 | 공동 | 1 | `6.2`, `7.3` |
| `7.5` | `F07` 사진 갤러리 `[Could]` | AC 작성 후 구현 | 공동 | 2 | `6.3` |
| `7.6` | `A12` 외부 알림 `[Could]` | AC 작성 후 구현 (결정 · 실행 · 롤백 통지) | 공동 | 1 | `7.4` |
| `7.7` | `A11` PostgreSQL 읽기 복제본 스케일 `[Could]` | AC 작성 후 구현 (복제 자동화 포함) | 공동 | 3 | `7.6` |

### 6-2. 간트 차트 (Mermaid)

```mermaid
gantt
    title Endless Trip 목표 일정 (2026-12-10 시작, 공동 작업)
    dateFormat YYYY-MM-DD
    excludes weekends, 2026-12-25, 2027-01-01

    section 기획
    1.1 요구사항 · AC              :active, t11, 2026-12-10, 1d
    1.2 아키텍처 · 화면 설계       :t12, after t11, 1d
    1.3 AI 명세 리뷰 · LLM 모델 선정 :t13, after t11, 1d
    1.4 TourAPI 운영계정 신청      :milestone, m14, after t11, 0d

    section 인프라 (IaC)
    2.1 TF state · 네트워크 · NAT  :t21, after t12, 1d
    2.2 데이터 계층 · Nginx stream :t22, after t21, 3d
    2.3 ECS · ALB · ECR · CI/CD    :t23, after t22, 2d
    2.4 Agent 저장소 · CI/CD       :t24, after t23 t13, 1d

    section 여행 서비스 BE
    3.1 Security · JWT · F01       :t31, after t13, 2d
    3.2 F06 TourAPI 배치           :t32, after t31, 2d
    3.3 F02 · F03 조회 · 지역 코드 :t33, after t32, 1d
    3.4 F04 리뷰 · F05 일정        :t34, after t33, 2d

    section FE
    4.1 S01~S05 서비스 화면        :t41, after t34 t12, 4d
    4.2 S06 · S07 AIOps 콘솔       :t42, after t41, 2d

    section 관측 · AIOps
    5.1 A01 수집 · 대시보드        :t51, after t24 t31, 2d
    5.2 Alertmanager 설정          :t52, after t51, 1d
    5.3 예비 부하측정              :t53, after t52 t33, 1d
    5.4 A02 판정 · 트리거          :t54, after t41 t52 t24, 2d
    5.5 A03 · A04 판단 · 가드레일  :t55, after t54 t13, 2d
    5.6 A05~A07 실행 · 롤백        :t56, after t55 t53, 2d
    5.7 A08 콘솔 API · Agent JWT   :t57, after t56, 1d

    section 통합 및 검증
    6.1 FE-BE 연동 · AC 테스트     :crit, t61, after t34 t42 t57, 2d
    6.2 부하테스트 · 임계값 확정   :crit, t62, after t61 t56, 2d
    6.3 비용 리포트 · 제출 문서    :t63, after t62, 1d

    section Must 이후 (Should · Could)
    7.1 A10 저부하 스케일 인       :t71, after t56, 1d
    7.2 백업 · 복구 리허설         :t72, after t42 t22, 1d
    7.3 A09 정책 편집 · S08        :t73, after t57 t71, 3d
    7.4 lock_timeout 강화          :t74, after t62 t73, 1d
    7.5 F07 사진 갤러리            :t75, after t63, 2d
    7.6 A12 외부 알림              :t76, after t74, 1d
    7.7 A11 읽기 복제본            :t77, after t76, 3d
```

### 6-3. 일정표 (간트 계산 기준)

| ID | 작업 내용 | 시작일 | 마감일 | 달성도 % | 선행작업 |
| :---: | :--- | :---: | :---: | :---: | :---: |
| `1.0` | 기획 | 2026-12-10 | 2026-12-11 | 30% | - |
| `1.1` | 요구사항 · AC 정의 | 2026-12-10 | 2026-12-10 | 80% | - |
| `1.2` | 아키텍처 · 화면 설계 | 2026-12-11 | 2026-12-11 | 30% | `1.1` |
| `1.3` | AI 명세 리뷰 반영 · LLM 모델 선정 | 2026-12-11 | 2026-12-11 | 50% | `1.1` |
| `1.4` | TourAPI 운영계정 활용 신청 (마일스톤) | 2026-12-11 | 2026-12-11 | 0% | `1.1` |
| `2.0` | 인프라 (IaC) | 2026-12-14 | 2026-12-22 | 0% | `1.2` |
| `2.1` | Terraform state 부트스트랩 · 네트워크 · Bastion · NAT | 2026-12-14 | 2026-12-14 | 0% | `1.2` |
| `2.2` | 데이터 계층 EC2 · Nginx stream | 2026-12-15 | 2026-12-17 | 0% | `2.1` |
| `2.3` | ECS (Fargate) · ALB · ECR · CI/CD | 2026-12-18 | 2026-12-21 | 0% | `2.2` |
| `2.4` | Agent 저장소 생성 · CI/CD | 2026-12-22 | 2026-12-22 | 0% | `2.3` `1.3` |
| `3.0` | 여행 서비스 BE | 2026-12-14 | 2026-12-22 | 5% (프로젝트 골격 완료) | `1.3` |
| `3.1` | Spring Security · JWT · `F01` · Micrometer 노출 | 2026-12-14 | 2026-12-15 | 0% | `1.3` |
| `3.2` | `F06` TourAPI 적재 배치 | 2026-12-16 | 2026-12-17 | 0% | `3.1` |
| `3.3` | `F02` · `F03` 관광지 조회 · 지역 코드 | 2026-12-18 | 2026-12-18 | 0% | `3.2` |
| `3.4` | `F04` 리뷰 · `F05` 일정 | 2026-12-21 | 2026-12-22 | 0% | `3.3` |
| `4.0` | FE | 2026-12-23 | 2026-12-31 | 0% | `3.4` `1.2` |
| `4.1` | `S01`~`S05` 서비스 화면 | 2026-12-23 | 2026-12-29 | 0% | `3.4` `1.2` |
| `4.2` | `S06` · `S07` AIOps 콘솔 | 2026-12-30 | 2026-12-31 | 0% | `4.1` |
| `5.0` | 관측 · AIOps | 2026-12-23 | 2027-01-08 | 0% | `2.4` `3.1` |
| `5.1` | `A01` 수집 · 대시보드 | 2026-12-23 | 2026-12-24 | 0% | `2.4` `3.1` |
| `5.2` | Alertmanager 설정 | 2026-12-28 | 2026-12-28 | 0% | `5.1` |
| `5.3` | 예비 부하측정 (태스크당 처리량) | 2026-12-29 | 2026-12-29 | 0% | `5.2` `3.3` |
| `5.4` | `A02` 판정 · 점수화 · 트리거 | 2026-12-30 | 2026-12-31 | 0% | `4.1` `5.2` `2.4` |
| `5.5` | `A03` · `A04` AI 판단 · 가드레일 | 2027-01-04 | 2027-01-05 | 0% | `5.4` `1.3` |
| `5.6` | `A05` · `A06` · `A07` 실행 · 검증 · 롤백 | 2027-01-06 | 2027-01-07 | 0% | `5.5` `5.3` |
| `5.7` | `A08` 콘솔 API · Agent JWT 검증 | 2027-01-08 | 2027-01-08 | 0% | `5.6` |
| `6.0` | 통합 · 검증 | 2027-01-11 | 2027-01-15 | 0% | `3.4` `4.2` `5.7` |
| `6.1` | FE-BE 연동 · AC 통합 테스트 | 2027-01-11 | 2027-01-12 | 0% | `3.4` `4.2` `5.7` |
| `6.2` | 부하테스트 · 임계값 확정 | 2027-01-13 | 2027-01-14 | 0% | `6.1` `5.6` |
| `6.3` | 비용 리포트 · 제출 문서 | 2027-01-15 | 2027-01-15 | 0% | `6.2` |
| `7.0` | Must 이후 단계 (Should · Could) | 2027-01-04 | 2027-01-21 | 0% | `4.2` `5.6` |
| `7.1` | `A10` 저부하 스케일 인 | 2027-01-08 | 2027-01-08 | 0% | `5.6` |
| `7.2` | 백업 · 복구 리허설 | 2027-01-04 | 2027-01-04 | 0% | `4.2` `2.2` |
| `7.3` | `A09` 정책 편집 · 버전 되돌리기 (`S08`) | 2027-01-11 | 2027-01-13 | 0% | `5.7` `7.1` |
| `7.4` | `lock_timeout` · `statement_timeout` 강화 | 2027-01-15 | 2027-01-15 | 0% | `6.2` `7.3` |
| `7.5` | `F07` 사진 갤러리 | 2027-01-18 | 2027-01-19 | 0% | `6.3` |
| `7.6` | `A12` 외부 알림 | 2027-01-18 | 2027-01-18 | 0% | `7.4` |
| `7.7` | `A11` 읽기 복제본 스케일 | 2027-01-19 | 2027-01-21 | 0% | `7.6` |

> 상위 작업 (`x.0`) 의 기간은 하위 작업의 가장 이른 시작일 ~ 가장 늦은 마감일이고, 예상기간은 그 사이의 영업일 수입니다.

---

## 부록. 공식 산출물 5종 매핑 및 실무 확장 가이드

| 공식 제출 산출물 | `PROJECT_SPEC.md` 원본 섹션 | 제출 형태 (추출/변환) |
| :--- | :--- | :--- |
| **① README.md (요구사항 정의서)** | `0. 프로젝트 개요`, `1-1` 기능 요구사항 · `1-2` 비기능 요구사항 표, `1. 인수 조건(AC)` | **제출용 README.md 를 별도로 작성** (저장소의 개발용 README 와 구분), 마크다운 표 / PDF 내보내기 |
| **② WBS** | `6-1. WBS` | 마크다운 표 (WBS Code · 작업명 · 산출물/완료기준 · 담당자 · 예상기간 · 선행작업) |
| **③ 간트 차트** | `6-2. 간트 차트`, `6-3. 일정표` | Mermaid 렌더링 캡처 + 표 (ID · 작업 내용 · 시작일 · 마감일 · 달성도 % · 선행작업) |
| **④ 유스케이스 다이어그램** | `2. 유스케이스 다이어그램` | Mermaid / GitLab 렌더링 캡처 |
| **⑤ 화면 설계 파일** | `3. 화면 설계 (와이어프레임)` | 와이어프레임 → Figma 시안 캡처 / PDF |
| 참고: DB · API 명세서 (아키텍처 포함) | `4. 기술 계약 동결` (DDL · 컬렉션 · API · 에러 코드) | 마크다운 원문 / ERD 변환 / draw.io 아키텍처 갱신본 |

- **실무 확장 팁**: 소규모 프로젝트는 본 파일 하나로 관리합니다. 규모가 커지면 `specs/기능명/` 폴더를 나누고, 그 안에서 `spec.md`(요구사항) · `plan.md`(설계) · `tasks.md`(작업 목록) 3단계 파일로 분리해 관리합니다. AIOps 정책 (`aiops_policies`) 의 임계값 변경 이력은 정책 버전으로 추적하고, 확정 값은 본 문서 `1-8` 표에 다시 반영합니다.
