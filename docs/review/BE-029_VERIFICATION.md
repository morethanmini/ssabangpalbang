# BE-029 검증 기록

- Jira: S15P31F104-117, 기존 5SP/S04/담당 유지.
- 기준 develop: `b3fd88ed` (BE-051 MR !252 병합 포함).
- 브랜치: `codex/S15P31F104-117-access-separation-matrix`.
- 착수 커밋: `b088bac7`; 원격 착수 푸시 후 Jira In Progress 확인.
- 환경: Windows, Java 17, Gradle 8.14.3, Docker/Testcontainers 격리 PostgreSQL. 운영 DB/서버 변경 없음.

## 변경

선행 업무들의 구현을 조합한 실제 API 권한 테스트와 권한표를 추가했다. 제품 코드·API 경로/응답·스키마·Flyway·기본 환경변수·UI는 변경하지 않았다. 기존 동작을 검증하는 회귀 작업이므로 제품을 일부러 깨뜨려 RED를 만들지 않았다. 새 테스트 첫 실행 9/9 통과 뒤 개인 차단 양방향 사례 2건을 추가했다.

## 실행 기록

1. 기준 단위 테스트: `AdminBmAccessServiceTest` 4, `AdminBusinessSessionGateTest` 1, `UgcRulesAgreementServiceTest` 5 → 10건, failures/errors0.
2. 첫 신규 PostgreSQL 조합 테스트 → 9건, skipped/failures/errors0, BUILD SUCCESSFUL.
3. 최종 PostgreSQL → 신규 권한 조합11 + 분양 문의 HTTP8 + 청구 HTTP8 + 중개 정산 HTTP8 + 금융 상태38 = **73건 전부 통과**, skipped/failures/errors0. BUILD SUCCESSFUL (3분57초).
4. 전체 일반 백엔드 테스트 → 536개 클래스, 총4,165건 중4,125통과·기존 제외40, failures/errors0. BUILD SUCCESSFUL (12분30초).
5. 마지막 독립 리뷰 → 대기.
6. `migration_guard.py --repo . --base origin/develop --head HEAD` → MIGRATION_GUARD=PASS (기준 `b3fd88ed`, 검증 커밋 `68e9c93f`). Flyway 파일 변경 없음.

실행 명령:

```powershell
./backend/gradlew.bat -p backend test --no-daemon --console=plain
./backend/gradlew.bat -p backend postgresTest --tests '*AccessSeparationMatrixPostgresTest' --tests '*PresaleInquiryHttpPostgresTest' --tests '*BillingHttpPostgresTest' --tests '*BrokerReconciliationHttpPostgresTest' --tests 'com.ssafy.ssabangpalbang.billing.BillingPostgresTest' --no-daemon --console=plain
```

## 구현 중 판단

- 기존 권한 로직은 재작성하지 않고 조합 회귀로 검증했다. 잘못 판단하면 권한 과대 허용/필수 경로 차단을 놓칠 수 있으므로 실제 HTTP·DB 양성/음성 사례를 추가하고 관련 회귀를 실행했다.
- 계획에 쓴 중개 월 정산 테스트 이름을 실제 `BrokerReconciliationHttpPostgresTest`로 정정했다. 잘못된 glob이 검증을 누락시킬 수 있으므로 최종 명령과 XML에 이 클래스의8건 실행을 확인했다.

## 경계

- 앱 JWT 암호 해석·Redis 전송은 기존 BM 통합 테스트 fixture로 대체하지만, 실제 필터·쿠키 로그인·세션 TTL·CSRF·DB 권한·소유권·제재/사업자 상태 판정은 실행한다.
- 통합 테스트의 노출/문의 활성 설정과 가상 동의/키는 테스트 컨텍스트에만 있다. 운영 설정에는 반영하지 않는다.
- 신규 테스트가 모든 UGC 경로/실사용자·운영 서버 검증을 했다는 뜻은 아니다. 기존 전용 회귀와 함께 권한 분리의 조합별 완료 근거로 사용한다.
- 현재 단계에서 완료 코드 푸시/MR/병합·운영 배포는 하지 않는다. 개발 범위의 테스트/문서가 준비되어도 Jira는 실제 절차에 맞춰 완료 판정한다.

## 되돌리기

테스트·문서 추가만 되돌리면 된다. DB 복원/Flyway repair/운영 플래그 변경은 필요하지 않다.
