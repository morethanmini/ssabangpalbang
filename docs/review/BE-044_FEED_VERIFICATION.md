# BE-044 광고 조회 API 검증 기록

기준: 2026-10-24 / develop 859e1c6 / 작업 브랜치 codex/S15P31F104-176-ad-feed.
기존 [BE-044_VERIFICATION.md](BE-044_VERIFICATION.md)의 내부 관리·실제 관리자 연동 위에 추가한 조회 slice다.

## 구현 범위

- 앱 JWT 경로는 DISABLED/빈 목록을 반환하며 활성화 플래그·우회 파라미터 없음.
- 관리자 preview는 실제 ACTIVE/BM 세션에 한해 제한된 광고 DTO 반환. 두 성공 응답 no-store.
- 현재 승인 소재·업체 상태/유형·삭제·기간·서울 지역 코드·placement·viewport 재검사.
- ID keyset 기준 최대 size+1행의 단일 join. 필터 뒤 빈 페이지의 커서도 누락 없이 연결.
- 광고 DTO에 계약/소재 참조·사용권 근거·예산·내부 연락처·행위자/멱등성/감사 필드 없음.
- 추가 Flyway/schema/dependency 없음. 기존 운영 노출/청구/신고 API 동작 변경 없음.

## TDD·검증 증거

- 서비스 RED: 신규 Query/Service 부재로 컴파일 실패를 확인한 뒤 구현.
- PostgreSQL 조회 GREEN: CampaignFeedPostgresTest 15/15, 실패/오류/skip 0.
  기간 시작 포함/끝 제외, 지도 좌표 경계, 배치 위치, 검수·수정·중지·삭제, 업체 상태/유형 변경,
  잘못된 근거/지역, 커서 빈 페이지, 민감 필드 비노출, 비활성 앱 응답을 검증.
  5개 후보에서 SQL 3회(관리자 계정·BM 권한 확인 2회 + 후보 join 1회) 검증.
- HTTP RED: 7건 중 신규 경로 부재로 5건 실패(앱 404/preview 기존 id 바인딩 400).
- HTTP GREEN: BmCampaignFeedHttpTest 7/7, 실패/오류/skip 0. 실제 관리자 로그인 쿠키,
  앱/관리자 인증 경계, 권한 회수·정지·idle 만료, 입력 오류, no-store, 앱 활성화 우회 실패를 검증.
- Task 1 기본 전체 회귀: 2,974건 중 2,937 통과·기존 조건부 skip 37·실패/오류 0 (4분).
- 최종 결합 회귀: `./gradlew.bat test postgresTest --tests '*CampaignFeedPostgresTest' --tests '*PresaleCampaignPostgresTest' --tests '*AdminBusinessPostgresTest' --tests '*BmAdminSessionPostgresTest' --tests '*BmAdminAuthorizationPostgresTest' --tests '*BmActorMigrationPostgresTest' --console=plain`
  → BUILD SUCCESSFUL (5분 46초).
  - 기본: 410클래스, 총 2,981건 / 통과 2,944 / 기존 조건부 skip 37 / 실패·오류 0.
  - PostgreSQL: 6클래스, 총 51건 / 통과 51 / skip·실패·오류 0.
    조회 15 + 캠페인 10 + 사업자 13 + 관리자 쿠키 7 + 권한/동시성 5 + V54→V55 이관 1.
- Task 2 완료 기록에서 `test`를 다시 실행해 캐시 최신 상태 확인(BUILD SUCCESSFUL).
- `git diff --check` 통과. 기존 Flyway·설정·의존성 파일 변경 없음.
- 독립 리뷰 완료: 859e1c6..5215b51 전체 변경을 새 컨텍스트에서 읽기 전용 검토.
  Critical/Important/Minor 모두 0. XML 직접 집계와 범위 diff check를 확인했으며 테스트를 재실행하거나 파일을 수정하지 않았다.
  이 제한된 slice는 병합 가능 판정. 실제 공개 광고 활성화/운영 출시 승인은 아니다.

### 리뷰 후 판단한 검증 범위

1. 실제 Redis·운영 HTTPS/CORS·실계정 접속은 격리 테스트로 대신 판정하지 않는다.
   운영 전 별도 확인이 필요하며 이를 생략하면 로그인/접속 장애를 놓칠 수 있다.
2. 프론트 source 어댑터·광고 상세/이미지·신고/성과·상업 정책은 후속으로 유지한다.
   현재 외부 광고는 비활성이고, 이 조건을 무시해 켜면 불완전한 광고 흐름이 노출될 수 있다.
3. 운영 규모 부하·배포·공개 출시 준비는 별도 검증/승인한다.
   이번 조회 테스트를 부하·출시 증명으로 확대 해석하면 지연/출시 장애를 놓칠 수 있다.

보류한 Minor는 없다.

### 테스트 경계

PostgreSQL은 격리 Testcontainers와 실제 Flyway를 사용한다. 새 HTTP 테스트는 H2에서
실제 BE-071 로그인·해시·세션 로직·권한/CSRF 필터를 사용하되 Redis 전송 계층과 앱 JWT 파서는
기존 fixture로 대체한다. 실제 운영 Redis·실계정·HTTPS/CORS·앱 설치 검증을 했다는 의미가 아니다.

## 후속·운영 제한

앱 AdvertisingSource/Mapbox 연결(FE-021), 광고 상세(FE-022), 신고·중지 전파(BE-043),
성과 집계(BE-041), 실제 소재 이미지 공급과 정책 확정은 별도 작업이다. 관리자 미리보기를
일반 앱 피드로 사용하지 않는다. 노출 개수·간격·재노출/숨김·가격·예산 소진·이의제기 기간은 팀 합의 필요.
서버 배포·실제 광고 게시·Jira Done·MR 병합은 수행하지 않는다.
