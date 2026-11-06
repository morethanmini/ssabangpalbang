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
- 기본 `gradlew -p backend test --no-daemon --console=plain`: BUILD SUCCESSFUL (7m21s), 2026-11-06 11:58 KST. JUnit XML 535 suites / 4,111 tests = 4,071 passed + 40 skipped / 0 failures / 0 errors. PostgreSQL 전용 테스트는 위 76건 별도 실행이며 기본 스위트 성공을 전체 postgresTest 성공으로 확대하지 않는다.
- 독립 읽기 전용 리뷰: 기준 8dc6464e..6ccdbf53, Critical 0 / Important 0 / Minor 1. 리뷰어도 PostgreSQL XML 76/76과 Flyway 무변경을 직접 확인했다. 이후 기본 전체 스위트 성공을 작성자가 확인했다.

## 남긴 경미한 개선점

검수 validUntil을 아주 짧은 두 조회 사이에 지나는 경우, 기존 BillingService.invoice 내부 시각과 대조 보고서 asOf가 달라 `invoice.holdReasons=[]`와 `office.collectible=false/VERIFICATION_EXPIRED`가 함께 표시될 수 있다. 사무소 차단 사유·수동 검토 이유는 응답에 남고 실제 발행/양수 수납은 그 작업 시각에 다시 검증하므로 과금 허용 우회는 없다. 공통 원장에 동일 평가 시각 전달을 추가하는 개선은 후속으로 보류했다. 이 개발 변경을 막는 결함으로 분류하지 않았으며 알려진 경미 사항으로 인수한다.

## 리뷰 범위 판단

- 실제 판매 가격·세율·이의제기 기간은 미정 유지. 잘못 확정하면 상업 조건이 바뀌므로 합성값을 출시 정책으로 삼지 않는다.
- 실청구·실수납·세금계산서·배포는 이번 TEST_ONLY 승인 범위 밖. 이 경계를 잘못 해석하면 운영 준비를 오인하므로 별도 승인을 유지한다.
- 부분월/자동 환불·자동 감액은 미지원 유지. 이를 임의로 추가하면 계약 원금이 달라지므로 수동 증빙 조정만 사용한다.
- 과거 전체 노출·삭제된 문의 복원은 저장하지 않은 사실을 만들어낼 수 없어 제외. 잘못 전체 실적으로 해석하면 정산 근거가 왜곡되므로 currentStateOnly/retentionLimited를 표시한다.
- 신규 관리자 UI는 이번 백엔드 범위 밖. UI 완성으로 오인하지 않도록 API만 추가됐음을 기록한다.

## 구현 판단·비용

1. 사무소 검사는 기존 사업자 잠금 안에서 JDBC로 읽는다. 기존 표시 자격과 규칙이 분리되는 위험은 검수/버전/만료/지역/상태 회귀로 확인했다.
2. 사무소 검수 무효는 후속 양수 수납 차단, 매물/문의는 수동 검토만 적용했다. 추후 상업 정책이 바뀌면 명시적 재설계가 필요하다.
3. 결합된 가드/API를 같은 로컬 구현 커밋으로 정리했다. 리뷰 범위가 커지는 비용은 독립 전체 브랜치 리뷰와 76건 회귀로 보완했다.
4. 전체 기본 스위트와 마지막 읽기 전용 리뷰는 병렬로 수행했다. 실패 시 재검증이 필요하다는 조건을 유지했고 둘 다 확인하기 전 완료 판단을 하지 않았다.

## 운영 경계

실청구/실수납/세금계산서/PG/운영 배포·활성화·실광고 집행은 검증하지 않았고 변경하지 않았다. app.billing.enabled 기본 false와 TEST_ONLY 유지. 실제 단가·세율/상품 표시·이의제기·부분월/감액 기간은 팀 합의 필요. 신규 DB/Flyway/ERD 관계 없음. 앱 UI 변경 없음.
