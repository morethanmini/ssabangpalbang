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
3. 신규 11건 + 분양 문의 HTTP 8건 + 청구 HTTP 8건 → 27건, skipped/failures/errors0. 중개 정산/금융 상태 PostgreSQL 회귀를 추가 실행하여 최종 결과로 갱신 예정.
4. 전체 일반 백엔드 테스트 → 536개 클래스, 총4,165건 중4,125통과·기존 제외40, failures/errors0. BUILD SUCCESSFUL (12분30초).
5. 마지막 독립 리뷰 → 대기.

## 경계

- 앱 JWT 암호 해석·Redis 전송은 기존 BM 통합 테스트 fixture로 대체하지만, 실제 필터·쿠키 로그인·세션 TTL·CSRF·DB 권한·소유권·제재/사업자 상태 판정은 실행한다.
- 통합 테스트의 노출/문의 활성 설정과 가상 동의/키는 테스트 컨텍스트에만 있다. 운영 설정에는 반영하지 않는다.
- 신규 테스트가 모든 UGC 경로/실사용자·운영 서버 검증을 했다는 뜻은 아니다. 기존 전용 회귀와 함께 권한 분리의 조합별 완료 근거로 사용한다.
- 현재 단계에서 완료 코드 푸시/MR/병합·운영 배포는 하지 않는다. 개발 범위의 테스트/문서가 준비되어도 Jira는 실제 절차에 맞춰 완료 판정한다.

## 되돌리기

테스트·문서 추가만 되돌리면 된다. DB 복원/Flyway repair/운영 플래그 변경은 필요하지 않다.
