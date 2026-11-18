# BE-047 검증 기록

Jira S15P31F104-184 / branch `codex/S15P31F104-184-partner-inquiry-progress` / 기준 develop10a63f2e. 기존 담당 박재명·5SP·S04 유지. 2026-11-09 시작 커밋3c4aa65f 푸시 및 Jira In Progress 확인. 완료 코드 푸시/MR/병합/운영 변경은 아직 하지 않았다.

## 범위·환경

Java17/Gradle, 실제 Flyway 마이그레이션 PostgreSQL(Testcontainers), 앱 JWT 필터·BM 관리자 로그인 쿠키/CSRF의 MockMvc HTTP를 사용한다. Redis 네트워크/앱 토큰 파싱만 기존 합성 fixture로 대체한다. 사용자·업체·계약·연락처는 모두 테스트 합성 데이터다. 실서버/실업체 전송·실결제·새 앱 화면 검증으로 부르지 않는다.

신규 V110과 서버 계약/행동을 추가한다. 과거 문의/지표를 서비스 완료로 소급 변환하지 않는다. 기존 API DTO는 유지하고 별도 partner-progress 조회·행동 API만 추가한다. 실제 신규 UI/디자인은 없다.

## 테스트 우선 증거

- 구현 전 기존 inquiry 일반 테스트: BUILD SUCCESSFUL (1m53s).
- 최초 RED: 새 partner-progress 경로가 없어 HTTP expected200/actual404, 1 test/1 failure.
- 최초 구현 후 실제 권한/상태 HTTP 7건 GREEN (1m8s).
- 추가 보호 테스트: 테스트 전용 JDBC/JPA 트랜잭션 매니저 충돌을 실제 앱 매니저로 고친 뒤, 키 없는 취소가 InquiryCipher.key→fingerprint에서 INQUIRY_UNAVAILABLE로 실패하는 RED 확인. 신규 구조화 메타데이터의 지문만 SHA-256으로 변경해 보호 테스트 GREEN. 기존 개인정보 HMAC은 그대로 유지.
- 업체 반박 테스트: 아직 없던 행동이403으로 실패하는 RED 확인 뒤 RECORD_PARTNER_REJECT를 추가. 변경자 ADMIN_MANUAL/보고 주체 RECIPIENT를 구분하고 양측 재확인까지 과금 보류한다.

## 최종 검증

- PostgreSQL 최종: **95/95, failures0/errors0/skipped0**, BUILD SUCCESSFUL(2m3s). 새 진행 HTTP20, 기존 제휴 상담 HTTP10, 문의 원장26, 청구39. 실제 쿠키/JWT/CSRF·DB constraint·보존 cascade·동시 완료/취소 경합·키 없는 취소·최신50건 cursor 페이지를 검증했다.
- 독립 읽기 전용 리뷰: Critical0/Important5/Minor1. 후보 테스트의 이미 예약된 소스만 보는 항목은 Important로 재분류하여 미청구 유효 소스가 보류 전 포함/후 제외되는지 보강했다. 테스트는 실제 후보 쿼리와 기존 청구 ISSUE 차단을 각각 관찰한다.
- 나머지 지적은 기존 DISPUTE/INVALID와 새 완료 후보 플래그, 수신 업체 중지와 공통 후보의 일관성, 자정 이후 일정 UUID 재시도, 버전 누락/null, 미지정 JSON 필드 및 변경 재시도다. 회귀 **8/8 RED**를 확인한 뒤 한 번의 수정 패스로 GREEN을 확인했다. 재리뷰 보고로 해결됐다고 가정하지 않았다.
- 신규 V110을 포함한 현재 작업 트리의 SQL bytes에 migration_guard.check_snapshots를 실행해 `MIGRATION_GUARD_WORKTREE=PASS`; 기존 SQL 변경 없음, `git diff --check` 통과. HEAD는 착수 커밋이므로 이를 새 코드의 원격 CI 통과로 주장하지 않는다.
- 최종 전체 일반 backend `test`: **총4175, 통과4135/실패0/오류0/스킵40**, 536 suites, BUILD SUCCESSFUL(9m15s). 스킵은 기존 RUN_LOCAL_INFRA_TESTS 환경 조건의 별도 로컬 인프라/Redis/저장소 통합 테스트17개 클래스이며 새 BE-047 테스트의 스킵은 없다. 이번 관련 PostgreSQL95건은 별도 태스크로 실제 실행했다. 이보다 앞선 전체 실행은 리뷰 수정 전에 명시적으로 중단했으며 통과로 계산하지 않는다.

리뷰에서 별도 판정하지 않은 기준: CANCEL은 기존대로 ACTIVE 문의에만 허용한다(종료된 동의/연락처를 복구하지 않음). 완료 이후 반박은 별도 DISPUTE/REJECT 흐름으로 가능하다. V109 통합/운영 준비는 로컬 읽기 검토로 입증할 수 없어 아래 선행 조건을 유지한다. 미해결 소규모 코드 지적은 남기지 않았다.

## 2026-11-09 발행·최신 develop 통합

사용자가 커밋/푸시·MR 생성을 요청했다. 원격 develop b3f4650c에서 V109 거주 인증 반영을 확인했다. BE-047 변경17개 파일을 범위 지정 stash e7da4e21에 안전 보관하고 최신 develop을 합친 뒤 복구했다. ERD의 두 추가 섹션 충돌은 거주 인증/제휴 진행 내용을 모두 보존해 해결했다. V109 원본·파트너 코드·미정 정책은 수정하지 않았다. 최신 V109+V110 기준 회귀와 commit snapshot guard는 아래 발행 검증 결과로 구분한다. 병합/운영 배포는 이번 요청에 포함하지 않는다.

- 최신 코드/테스트 클래스 컴파일: BUILD SUCCESSFUL(1m39s).
- PostgreSQL 범위를 거주 인증·아파트 리뷰/통합·전체 스키마 제약까지 확대했다. 첫 실행140건 중139통과/1실패: 매니페스트의 CHECK 목록에서 신규 V1106개와 기존 V107의 대상 XOR 제약1개가 빠져 있었다. 기존 SQL·검사를 없애거나 테이블을 제외하지 않고 명시적 이름/정의 목록을 보강했다. V110 최신 이력 부분 인덱스도 정의/순서/조건을 검증하도록 추가했다.
- 재실행: **140/140, 실패0/오류0/스킵0**, BUILD SUCCESSFUL(4m26s). 현재 V109→V110 순서의 마이그레이션과 제휴/문의/청구·거주 인증·리뷰/아파트 통합·스키마 매니페스트를 확인했다. 스키마 기대 목록 외 제품 코드는 변경하지 않았다.
- 최신 develop b3f4650c를 합친 일반 테스트: **총4177=4137통과+40환경조건스킵, 실패0/오류0**, BUILD SUCCESSFUL(13m9s). 새 동작·권한 테스트를 임의로 스킵하지 않았다. 위 스키마 기대 목록 수정은 postgres 태그 테스트에만 해당하며 제품 코드는 이 일반 실행 이후 변경하지 않았다.
- 최종 원격 확인에서 develop578e2d53의 추가 관리자 거주 심사 UI를 확인했다. 추가 차이는 admin 디렉터리에만 있으며 backend·Flyway·BE-047 계약 변경은 없다. 발행 source에는 이 develop도 합치며 새 소스 commit snapshot guard 결과와 CI는 MR의 해당 head로 구분해 확인한다.

## 운영·통합 경계

- 기존 문의 설정·동의/보존/암호화 준비가 없는 운영 접수/긍정적 진행은 비활성이다. 실단가·중복·이의제기 기간 등 미정 정책은 팀 합의 필요 유지. 테스트 설정/정산은 운영 승인·실거래 실적이 아니다.
- 최초 구현 PG는 V108→V110 검증이었다. 발행 단계에서 V109의 develop 반영은 확인했으며, 최신 합친 코드의 검증 결과는 발행 절에 별도로 남긴다. 다른 팀원의 V109나 운영 이력은 변경하지 않는다. V110 먼저 운영 적용 후 repair/번호 변경으로 해결하지 않는다.
- 커밋/푸시/MR 생성은 사용자 요청으로 진행한다. 병합/운영 배포·새 광고 활성화는 별도 요청 범위이며 Jira Done을 수동 처리하지 않는다.
