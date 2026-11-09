# BE-048 검증 기록 — 2026-11-09

Jira S15P31F104-185 / branch `codex/S15P31F104-185-partner-settlement` / base develop `ef1ab47a` / kickoff `d79aece0`. 담당자·3SP·S04 유지. 실제 관리자 쿠키/CSRF와 Testcontainers PostgreSQL 합성 데이터만 사용. 운영 접속/배포·실업체 전달·실청구·결제 없음.

## 범위와 정책 추적

- PM-018 확정 유효 상담 요청당 연결비를 적용. BE-048 원문의 서비스 완료 과금 가능성은 새 상품 승인이 아니며, 완료는 증빙 정보로만 표시한다.
- 기존 청구 계약·소스·조정·입금 원장을 재사용. 기본 gate=false·TEST_ONLY·liveBillingEnabled=false 유지.
- 새로운 API는 원장/문의 상태를 변경하지 않는다. 별도 UI·DB/Flyway 없음. 미정 가격·세금 표시·기간·운영 승인 유지.

## TDD·검증 결과

- 시작 기준 BillingAmountsTest/BrokerReconciliationGateTest PASS; Docker29.8.0 확인.
- RED: 새 HTTP 11건, 누락 경로404로11건 실패. 데이터/계약/청구 생성과 마이그레이션 성공 후의 의도된 실패임을 XML로 확인.
- 첫 GREEN: 10/11 PASS. 마지막 실패는 test가 모든 fixture의 청구서 수를1로 가정한 것이 원인(실제11). 해당 사업자/청구서로 SQL 단언 범위를 수정했고 제품 코드나 DB 데이터를 삭제하지 않았다.
- 완료 증빙 누락·정책 변경·현재 자원 불일치·0건 금액의 추가 경계 및 독립 리뷰 수정 검증을 완료했다.
- 추가 경계 RED: 완료 증빙 UUID 없이 승인 완료로 집계된1건을 재현(expected0/actual1), UUID 조건을 보완했다. 다른14건은 통과했다.
- 독립 리뷰(gpt-6-astra/high): Critical0 / Important2 / Minor1. 과거 수입 원장의 q1 계약↔q2 소스 정책 불일치와 청구 자체의 resource↔계약 resource 불일치를 각각 재현(보고서2건 RED). 같은 원장의 실제 발행도 별도2건에서 expected409/actual200을 확인했다. 한 번의 fix pass로 보고서의 현재 증빙 비노출·현재 집계 제외·공통 원장의 SOURCE_CHANGED/발행·해제·양수 수납 차단을 연결했다. 원본이나 마이그레이션을 수정하지 않았다.
- Minor 후속: 1,000소스에서 기존 invoiceHistory의 중복 자격 재검증으로 약2,000개 개별 잠금 쿼리가 발생할 수 있다. 소요시간은 측정하지 않았으며 shared ledger의 인증·배치 최적화는 이번에 변경하지 않는다.

### 최종 실행

| 실행 | 결과 |
| --- | --- |
| 독립 리뷰 수정 후 PostgreSQL7 suites | **131/131 PASS**, 실패/오류/스킵0, BUILD SUCCESSFUL4m17s |
| 새 관리자 제휴 대조 HTTP | 위131건 중 **19/19 PASS** |
| 독립 리뷰 수정 후 일반 전체 test | **538 suites / 4,178 total = 4,138 PASS + 40 SKIP**, 실패/오류0, BUILD SUCCESSFUL12m56s |
| 공백·작업 migration 변경 | git diff --check PASS / migration 파일 변경 없음 |

일반40개 스킵은 기존 RUN_LOCAL_INFRA_TESTS 조건의 Redis·로컬 인프라·repository 통합 테스트17개 클래스다. 새 기능 스킵이 아니다. PostgreSQL 종료 시 Testcontainers가 끝난 연결을 Hikari가 점검하는 경고와 JVM CDS 경고는 있었으나 모든 suite의 실패/오류0을 XML에서 확인했다.

최종 로그: gitignored `.superpowers/sdd/2026-11-09-partner-settlement/review-postgres-green.log`, `review-general-green.log`. 소스 수정이 없는 상태에서 최종 전체 테스트를 재실행해 확인했으며 초기 병행 실행의 성공만으로 대체하지 않았다.

## 실행 명령

Java17, Windows, 기존 Gradle8.14.3. Gradle 캐시/Docker pipe는 샌드박스에서 접근 거절되어 동일 명령을 승인된 일반 실행 권한으로 수행했다. 로그는 gitignored plan workspace에 보관한다.

```text
./backend/gradlew.bat -p backend postgresTest --tests '*PartnerReconciliationHttpPostgresTest' --console=plain
./backend/gradlew.bat -p backend test --console=plain
python infra/cd/migration_guard.py --repo . --base origin/develop --head HEAD
git diff --check
```

마이그레이션 가드는 Git blob을 검사한다. 커밋 전에는 별도로 작업 파일의 migration 변경 유무를 확인하고, 완료 커밋 후 실제 HEAD로 다시 검사한다(새 SQL 없음).

## 검증한 경계

MOVING/INTERIOR 2건×10,000원+VAT10%=22,000원, 완료에 추가 과금 없음, 목적 종료만으로 서비스 완료 표시하지 않음, 보류/해제·계약 버전 중복 차단, UUID 재시도, 부분 수납→분쟁으로 추가 수납 차단→원래 수납 전액 취소→증빙 감액, 취소/미유효 후보 제외, 소스 소실 시 불변 스냅샷 유지, KST 경계/같은 정책 재판정, 관리자 권한/회수/타 업체/커서/캐시,100건 이력 페이지。 독립 리뷰의 중요한2건은 각각 RED→GREEN으로 해소하고 기존 금융 원장 회귀도 재확인했다.

## 운영 전 별도 조건

실제 가격/수치 정책·사업자 계약·운영 승인·배포·실청구·실제 입금 증빙은 이번 로컬 검증의 성공으로 충족되지 않는다. 테스트 예시는 실제 금액/매출이 아니다. 이 이슈는 개발/인수 검증 범위이며 외부 조건을 허위로 완료 처리하지 않는다.
