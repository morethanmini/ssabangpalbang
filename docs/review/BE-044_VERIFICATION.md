# BE-044 검증 및 운영 연동 경계

기준일 2026-10-24, Jira S15P31F104-176. 승인된 범위: 분양/미분양 캠페인 내부 관리.
담당/5SP/S02 유지. 운영 인증 개방·공개 피드·과금·실배포·Jira Done은 수행하지 않는다.

## 구현

- 초안 생성/목록/상세, 소재 전체 교체, 검토 제출/보완/중지/만료, 검수 승인/보완, 논리 삭제.
- 업체 FK, 생성 멱등성, 불변 소재 버전, 현재 업체 상태 재확인, 변경+감사 원자성.
- 현재 row version과 소재 revision의 이중 검증. 소재 수정 시 과거 승인 해제.
- 서버 시계의 시작 포함/종료 제외, 계약·근거·서울 코드 검증.
- 실제 외부 노출 플래그는 항상 false. 관리자 API 응답을 일반 앱 피드에 사용하지 않는다.

## 검증 명령과 근거

Windows Java17 / Gradle / Docker Testcontainers PostgreSQL(pgvector) 환경.
테스트 데이터베이스만 생성/변경. 운영은 별도의 읽기 전용 Flyway SELECT만 수행.

| 단계 | 결과 |
|---|---|
| Task1 모델/자료 검증 | CampaignValidationTest 24 + CampaignLifecycleTest 4 통과 |
| Task2 서비스 | PresaleCampaignServiceTest 10 통과 |
| Task2 PostgreSQL | PresaleCampaignPostgresTest 6 통과 (skip 없음) |
| Task3 HTTP/실제 관리자 체인 | AdminPresaleCampaignHttpTest 6 + CampaignSessionGateTest 3 통과 |
| 전체 백엔드 | 406클래스, 2,961건 = 2,924 통과 + 기존 선택형 37 skip, 실패/오류 0 (4분32초) |
| PostgreSQL 통합 | 기존 업체 13 + 캠페인 6 = 19 통과, skip/실패/오류 0 (1분17초) |
| 변경 파일 공백/충돌 | git diff --check 통과, 충돌 파일 없음 |

```powershell
cd backend
.\gradlew.bat test --console=plain
.\gradlew.bat postgresTest --tests '*AdminBusinessPostgresTest' --tests '*PresaleCampaignPostgresTest' --console=plain
```

검증 내용:
- 최초 201/동일 요청 200, 최초 입력과 다른 업체/자료 409, 수정 후 재시도는 현재 자료 반환.
- 삭제 후 조회/변경 404, 생성 재시도 409; 캠페인/소재/감사는 보존.
- 검수 revision/version 경합, 승인 확인 항목/근거 필수, 단순 APPROVED 상태 전환 거부.
- 승인 후 소재 변경 시 새 버전/DRAFT/승인 해제.
- 비광고주·중지·유형 변경·삭제 업체 차단 및 현재 적격성 갱신.
- PostgreSQL 유일/FK/상태/버전/사유 제약, 감사 저장 실패 시 생성/소재/검수/상태/삭제 전체 롤백.
- 동시 생성 1 campaign/1 revision/1 audit, 수정과 검수 한 건만 승리, 업체 중지 커밋 후 검수 거부.
- 앱 토큰/임의 actor 헤더/다른 관리자 권한 거부. 실제 BM 관리자 세션+CSRF가 있어도 운영 actor adapter 없으면 403.
- 공개 상담처와 내부 업체 연락처 분리, 외부 노출 비활성 유지.

TDD 기록: Task1 생산 타입 부재 RED→28 GREEN, Task2 서비스/DTO 부재 RED→서비스10/PG6 GREEN,
Task3 미등록 경로 404 RED→HTTP/권한9 GREEN. 전체 회귀에서 테스트 고정 Clock 설정이 기본 앱에 유입되는 문제를 발견.
기본 앱과 광고 테스트 컨텍스트를 함께 재현한 뒤 campaign-test 전용 프로필로 격리하여 20건 GREEN 및 전체 회귀 GREEN을 확인했다.
운영 bean override 허용이나 인증 우회로 문제를 숨기지 않는다.

기존 37 skip은 RUN_LOCAL_INFRA_TESTS 조건의 소셜 가입/토큰/커뮤니티/홈/회원/FCM/리포트/스터디 및
LocalInfrastructureConnectionTest다. 이번 캠페인 47건 및 별도 PostgreSQL 19건에는 skip이 없다.

## 마이그레이션

- 최신 develop 0522482 통합. MR !35의 STT V52는 팀원 SQL 그대로 유지.
- 이전 업체 생명주기 V51을 V53으로 이동(실행 SQL 변경 없음), 캠페인 신규 V54.
- 10/24 운영 Flyway를 BEGIN READ ONLY에서 재확인: 최신 V37. 운영 DB/이력/컨테이너/설정 변경 없음.
- 별도 개발/테스트 DB에 과거 업체 V51/V52 또는 STT V51이 적용됐으면 개별 이관 검토 필요.
  자동 repair/DB 초기화/이력 수정 없음.

## 별도 통합·팀 합의 필요

1. BE-071의 독립 admin_account와 member 기반 AdminAccessService/감사 FK를 실제 운영 주체로 연결.
   같은 숫자의 ID를 동일인으로 간주하지 않음. 연결 전 모든 관리자 캠페인 동작은 차단.
2. 운영 계정으로 BM 권한·CSRF·회수/정지 및 감사 행위자 E2E 검증 후에만 관리자 API 개방.
3. FE-021 공개 광고 피드/Mapbox 서버 어댑터 및 가시성 집계 연동은 후속 범위.
4. 가격/예산 운영 기준, 검수 책임자/교차 검토, 노출 수/간격/재노출/숨김,
   중복/이의제기/보관 기간은 팀 합의 필요. 코드가 기본값을 확정하지 않음.
