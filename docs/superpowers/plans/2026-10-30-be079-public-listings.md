# BE-079 Public Listings Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 승인 자격을 현재 시점에 재검증하는 단지 상세용 공개 매물/사진 조회를 제공한다.
**Architecture:** 기존 scalar 조회와 검수 규칙을 새 read-only transaction에서 사용하고, 공개 DTO만 반환한다. 사진 I/O 전후 독립 조회를 비교한다.
**Tech Stack:** Java17, Spring Boot/JPA/JDBC, MockMvc, PostgreSQL Testcontainers. 새 의존성/테이블 없음.
**Spec:** `docs/superpowers/specs/2026-10-30-be079-public-listings-design.md`.

## Global Constraints

- Jira S15P31F104-273, 박재명,5SP,활성S02. 시작 f5df947 push/In Progress 확인 후 구현.
- 운영 delivery gate 기본false, 지도/찜 비노출, 관리자 DTO 재사용 금지, 개인정보/사진 원본/서명 URL 비노출.
- 기존 담당/SP/스프린트·Flyway·미정 정책 변경 없음. FE-026 자동 Done 금지.

## Review Focus

- 후보 전부 탈락해도 커서가 진행하고 타 단지 자료가 섞이지 않을 것.
- DB에서 직접 변경된 사업자/사무소/단지/승인이 JPA 캐시로 숨겨지지 않을 것.
- 사진 revision 변경·중지·시간 경과가 스토리지 읽기 중 발생하면 bytes를 내보내지 않을 것.
- managed 사진 손상 시 legacy 참조/빈 manifest로 폴백하지 않을 것.
- 기본 gate 및 non-DETAIL 요청은 새 공개 repository를 통해 원본 자료를 읽지 않을 것.

### Task 1: 공개 DTO·자격 필터·커서

**Files:** listing/dto/{ListingFeedResponse,PublicListingItem,PublicListingDetail}.java, listing/service/{ListingDeliveryProperties,ListingPublicationReader,ListingAppService}.java, listing/repository/PropertyListingRepository.java, listing/controller/ListingFeedController.java.
**Interfaces:** `ListingAppService.feed(ListingFeedQuery):ListingFeedResponse`, `detail(long):PublicListingDetail`; 기존 `ListingFeedService.disabled`, `ListingReadinessService.evaluate` 재사용.

- [x] `BmListingLiveHttpTest`에 승인 매물 DETAIL LIVE/공개 필드, gate-true non-DETAIL 비노출, 상세200/자격 변경404를 먼저 작성.
- [x] `gradlew test --tests '*BmListingLiveHttpTest'` 실행. Expected: 현재 DISABLED/404로 정상 단언 실패.
- [x] 공개 DTO/새 snapshot reader/서버 gate와 controller를 구현. `PublicListingItem` 금액은 String, private fields 없음. 후보 keyset은 마지막 scan ID 사용.
- [x] 같은 HTTP 테스트와 기존 `BmListingFeedHttpTest`, `ListingFeedQueryTest` 실행. Expected:0fail.
- [x] 해당 구현/테스트만 `feat(S15P31F104-273): 승인 매물 공개 조회 경계`로 로컬 commit.

### Task 2: 검수 사진과 실제 PostgreSQL 경계

**Files:** listing/service/ListingPublicPhotos.java, ListingAppService.java, ListingFeedController.java; test/listing/ListingPublicationPostgresTest.java.
**Interfaces:** reader의 `photo(long,UUID):PhotoTicket`, `ListingAppService.photo(long,UUID):PhotoContent`. manifest revision/asset signature를 I/O 앞뒤 비교한다.

- [x] 실제 PostgreSQL 테스트로 gate/상세·목록/빈 후보 커서/정밀 필터·타 단지, 매핑·사업자/사무소 변경, 현재 검수 사진 경로/권리 비노출, 사진 I/O 중 중지/만료/변경·변조 bytes를 작성.
- [x] `gradlew postgresTest --tests '*ListingPublicationPostgresTest'` 실행. Expected: 구현 전 사진 계약 실패(RED).
- [x] 현재 managed manifest 검증과 bytes 재검증/no-store/nosniff를 구현. 읽기에서 admin 권한/lock/원본 사본 접근 없음.
- [x] 위 PostgreSQL + 기존 `PropertyListingPostgresTest` 실행. Expected:0fail/skip.
- [x] `feat(S15P31F104-273): 검수 사진 공개와 조회 중 철회 검증` 로컬 commit.

### Task 3: 문서·전체 회귀·독립 리뷰

**Files:** docs/API.md, docs/requirements/{BE-079,FE-026,FE-021,FE-022}.md, docs/review/BE-079_VERIFICATION.md.
**Interfaces:** Task1/2 실제 공개 DTO·gate·HTTP 상태 정본. FE-021/022는 사용자 승인으로 앱 실행 인수를 생략해 Done임을 기록하고 통과로 표현하지 않는다.

- [x] API 정본/요구사항/검증 문서를 실제 코드에 맞춘다. 미정 정책·FE-026 잔여와 운영 비활성 경계 명시. 문서 Minor 1건은 검증 기록에 이관.
- [x] `gradlew test`, PostgreSQL 관련 회귀, `git diff --check` 실행. Expected:0fail/error(기존 skip 구분).
- [x] 전체 브랜치 독립 리뷰 1회. Critical/Important0, Minor2 기록·이관.
- [x] 문서·증거를 로컬 commit. 완료 코드 push/MR/병합·배포는 별도 요청 전 수행하지 않음.
