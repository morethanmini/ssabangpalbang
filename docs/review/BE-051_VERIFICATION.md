# BE-051 검증 기록 — 2026-11-06

- 작업: S15P31F104-190 / codex/S15P31F104-190-broker-billing
- 기준 develop: 8dc6464e4f2ced5f48b591e91ab0c1df39050ba6 (!228 병합 확인).
- 시작 커밋 db613a94 원격 푸시 후 Jira In Progress 확인. 구현 완료 코드 푸시/MR/병합/배포는 아직 수행하지 않음.
- 환경: Windows, Java 17, Gradle 8.14.3, Docker 29.8.0, Testcontainers PostGIS/PostgreSQL 16. 합성 테스트 데이터만 사용. 운영 서버/원장 변경 없음.

## RED → GREEN

- 미검수 사무소 계약 서명 차단 테스트: 구현 전 예외가 없어 실패 확인.
- 사무소 정지/검수 만료/사업자 변경/재검수/손상된 검수: 구현 전 SOURCE_CHANGED 누락으로 실패 확인. 삭제는 기존 공통 자원 검사에서 이미 차단됨.
- 실제 관리자 쿠키 월정액 대조 API: 구현 전 404, 기대 200으로 실패 확인.
- 공통 원장과 신규 가드/대조 연결 후 첫 focused PostgreSQL 실행 성공. 확장 회귀/기본 전체 테스트 및 독립 리뷰는 아래 최종 증거로 갱신.

## 검증 범위

월정액 1단위·원금 보존, 부분월/다른 계약 버전 중복 차단, 문의·매물 수 무관한 금액, 사무소/사업자 검수 자격 변경 후 후속 수납 차단과 수동 감액·입금 취소 보존. 문자열/epoch 시각·정확한 만료 경계·손상 JSON 차단. 실제 관리자 쿠키/앱 JWT/권한 철회/다른 사업자/잘못된 종류/커서, KST 반개구간·보존 만료·asOf·타 사무소 제외·PII 미반환·이력 커서·조회 무변경.

## 최종 실행 증거

- `gradlew -p backend postgresTest` (명시적 5개 테스트 클래스): 76 tests / 0 failures / 0 errors / 0 skipped, BUILD SUCCESSFUL, 2026-11-06 11:50 KST.
  - BillingPostgresTest: 38
  - BrokerReconciliationHttpPostgresTest: 8
  - PresaleReconciliationHttpPostgresTest: 11
  - BillingHttpPostgresTest: 8
  - FinancialMetricsPostgresTest: 11
- `python infra/cd/migration_guard.py --repo . --base origin/develop --head HEAD`: MIGRATION_GUARD=PASS. 마이그레이션 차이 없음.
- `git diff --check`: PASS.
- 기본 `gradlew -p backend test`와 독립 리뷰 진행 중. 결과 확인 후 이 기록을 갱신한다.

## 운영 경계

실청구/실수납/세금계산서/PG/운영 배포·활성화·실광고 집행은 검증하지 않았고 변경하지 않았다. app.billing.enabled 기본 false와 TEST_ONLY 유지. 실제 단가·세율/상품 표시·이의제기·부분월/감액 기간은 팀 합의 필요. 신규 DB/Flyway/ERD 관계 없음. 앱 UI 변경 없음.
