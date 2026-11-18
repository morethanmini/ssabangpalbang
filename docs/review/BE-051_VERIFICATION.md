# BE-051 검증 기록 — 2026-11-06

- 작업: S15P31F104-190 / codex/S15P31F104-190-broker-billing
- 기준 develop: 8dc6464e4f2ced5f48b591e91ab0c1df39050ba6 (!228 병합 확인).
- 시작 커밋 db613a94 원격 푸시 후 Jira In Progress 확인. 최초 검증 시점에는 구현 코드가 로컬 상태였으며, 후속 푸시 전 통합 검증 기록은 아래를 참조한다. MR 링크는 해당 Jira에도 기록한다. 병합/배포는 수행하지 않는다.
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

## 푸시 전 develop 통합 재검증 — 2026-11-06 13:10 KST

- 검증 기준 develop 06fa5d1af7ab7915e15011932129466ddb3fb349를 일반 병합한 소스 ec0040e4e382231e21d7a28b1b89a019848f8aec. 충돌 없음. BE-051 제품 코드는 독립 리뷰 대상 6ccdbf53과 동일함을 git diff로 확인.
- 최초 통합 전체 실행: 4,161건 중 4,120 PASS / 1 FAIL / 40 skipped. 실패는 기존 ChatBlockedSenderRealtimeFilterTest.java:160의 헤더 전체 문자열에 회원 번호 `20`이 없어야 한다는 검사였다. 실제 내부 차단 헤더는 없고 임의 message-id `…ef204…`의 부분 문자열을 잡은 오탐을 XML에서 확인했다. 이번 MR은 해당 채팅 코드/테스트를 변경하지 않는다.
- 코드/테스트 수정·제외 없이 같은 전체 명령 재실행: BUILD SUCCESSFUL (12m05s), 기본 536 suites / 4,161 tests = 4,121 PASS + 40 skipped / failures=0 / errors=0. 채팅 실시간 검사 6건도 모두 PASS.
- 같은 실행의 청구 PostgreSQL 5개 클래스: 76 PASS / failures=0 / errors=0 / skipped=0. 기본 테스트 성공을 전체 PostgreSQL 스위트 성공으로 확대하지 않는다.
- 실행 명령: `gradlew -p backend test postgresTest --tests com.ssafy.ssabangpalbang.billing.* --tests com.ssafy.ssabangpalbang.admin.integration.BrokerReconciliationHttpPostgresTest --tests com.ssafy.ssabangpalbang.admin.integration.PresaleReconciliationHttpPostgresTest --tests com.ssafy.ssabangpalbang.admin.integration.BillingHttpPostgresTest --tests com.ssafy.ssabangpalbang.metrics.FinancialMetricsPostgresTest --no-daemon --console=plain` (`--tests`는 뒤쪽 postgresTest 대상, 기본 test는 전체 실행).
- 검증 중 후속 develop 3c728673cc38559919e340bcc19e0fc3228e6465(소통 제한·사진 추천)이 추가됐다. 해당 커밋은 이 테스트 소스에 재병합하지 않았다. 현재 target과 merge-tree 충돌 없음·마이그레이션 동일성을 확인했으며 MR에 테스트한 기준/미통합 target을 구분해 표시한다. 로컬 테스트를 원격 필수 CI 통과로 대체하지 않는다.
- 기존 채팅 테스트의 부분 문자열 오탐은 알려진 별도 불안정성으로 기록하고 무관한 수정을 BE-051에 섞지 않는다. 최초 실패와 재실행 결과를 모두 남긴다.
