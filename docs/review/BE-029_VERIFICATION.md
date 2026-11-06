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
5. 마지막 독립 리뷰 → **Critical/Important 없음, 승인 가능**. 리뷰어도 일반/PostgreSQL XML의 통과 수를 확인했다. 선택적 테스트 보강 제안1건은 아래에 남긴다.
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

## 독립 리뷰 후 판단과 비차단 보강 제안

- **Minor/보류:** 비활성 사업자에 `CONTACT_REACHABLE`이 거절되는 것은 직접 검증하지만, 연락 확인을 먼저 마친 문의의 `DELIVER` 거절은 신규 매트릭스에서 별도 호출하지 않았다. `InquiryWorkflowService.adminAction`에서 두 동작 모두 같은 현재 사업자/수신자 적격 가드를 거치므로 현재 결함은 아니다. 향후 전달 분기가 분리될 때를 대비한 선택적 회귀 보강으로 남긴다. 기존 소스의 전달 차단을 해제하거나 새 티켓/SP를 추가하지 않는다.
- JWT 서명·실 Redis 장애/네트워크는 대체 경계로 유지한다. 실제 외부 I/O 장애를 이 매트릭스가 검증했다는 주장을 하지 않으며, 운영 연결 검증은 별도다.
- 모든 UGC/웹 탈퇴의 전수 조합은 기존 전용 회귀 범위다. 공통 제재 검사와 필수 경로를 실제 DB/HTTP로 검증하되 개별 경로의 모든 미래 변경까지 보장하지 않는다.
- 실운영 광고·외부 전달·결제·배포/미정 정책은 승인 범위 밖으로 유지한다. 개발 검증으로 실서비스 활성화가 검증됐다고 판단하지 않는다.
- 리뷰 대기 표기는 본 결과로 교체했다. 미확인 상태를 통과로 기록하지 않는다.

## 되돌리기

테스트·문서 추가만 되돌리면 된다. DB 복원/Flyway repair/운영 플래그 변경은 필요하지 않다.
