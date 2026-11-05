# BE-074 본인확인 요청·실명 수명주기 설계

## 요청과 승인

2026-11-05 사용자: 기존 BE-074의 남은 개발을 모두 진행. 기존 217 티켓/5SP/담당/스프린트 유지. 후속 답변으로 요청 10분, 성공 결과는 거주 신청 1건에 1회 사용, 미연결 실명은 만료 시 파기를 확정했다. PM-025/PM-010의 심사 중 암호화·지정 심사자·확정 후30일 파기/취소 즉시/회원 파기 연동은 유지한다.

## 의도·범위

서버 발급 UUID를 앱 JWT 회원에게 묶고, 앱은 PortOne SDK를 호출한 뒤 서버 재조회만 요청한다. 클라이언트 이름·성공 여부·회원 번호는 신뢰하지 않는다. 서버 결과의 id/채널/모드/제공자/시각과 최소 이름을 검증하고 암호화한다. TEST 결과는 LIVE 거주 신청에 소비하지 못한다. 일반 가입/리뷰에 강제하지 않으며 배지 발급은 BE-075 책임이다.

실계약·비용 지출·처리방침 게시·운영 비밀값/배포·실사용자 본인인증은 이번 자동 실행에 포함하지 않는다. 실제 채널은 TEST만 준비됐다. LIVE 구현은 있지만 배포 설정을 바꾸거나 실계약 완료를 가정하지 않는다. 코드 푸시/MR/병합은 별도 요청 대상이다.

## 접근 방식과 선택

- 기존 in-memory Attempt를 운영 상태로 사용: 재시작/다중 인스턴스에 안전하지 않아 제외.
- 기존 Spring/JdbcTemplate/PostgreSQL에 요청·사용처·암호화 이름·감사 행 저장: 기존 JDBC 기능과 일치하고 DB 잠금/제약으로 경합을 검증할 수 있어 선택(구현자 판단). 별도 인증 마이크로서비스는 현 규모에서 배포·비밀 관리가 불필요하게 늘어나 제외.
- PortOne 메타데이터 HTTP 경계를 재사용하되 최소 이름만 읽는 richer port를 추가한다. 기존 preparation interface/Attempt는 호환 유지.

## 상태·데이터

`PENDING → VERIFIED → CLAIMED`, 또는 `FAILED/CANCELLED/EXPIRED`. 서버 참조는 `f104-<UUID>`로 생성. 한 회원의 미사용 PENDING/VERIFIED 요청은 하나만 유지하고 재시작 요청은 그 행을 반환한다. 회원 행→요청 행 잠금 순서를 지킨다. 외부 HTTP는 잠금 트랜잭션 밖에서 수행하고 최종 반영 트랜잭션에서 회원/상태/모드/현재 시각을 다시 대조한다. 중복 완료는 같은 상태 반환, 중복 소비는 같은 신청에만 멱등, 다른 신청은 거부.

새 요청/감사 테이블은 V104로 추가한다(현재 원격 develop V102, 위치 원장 브랜치 V103 확인). 기존 SQL 변경/이력 repair/운영 DB 변경 없음. 회원 FK와 조회 인덱스, 열려 있는 요청의 부분 UNIQUE, application UUID UNIQUE, 이름 파기 대상 인덱스를 둔다. DB CHECK로 VERIFIED에는 이름/완료시각, CLAIMED에는 사용처가 필요하고 종료 상태에 이름이 남지 않게 한다.

이름은 AES-256-GCM, 요청 UUID/회원 ID를 AAD로 묶고 매번 무작위 nonce를 쓴다. envelope에는 키 식별자만 포함하며 키 ring은 외부 설정으로만 주입한다. 키/이름/PG 원문/CI·DI·전화번호는 로그·일반 DTO에 없음. 미사용 이름은 expiresAt, CLAIMED는 심사 확정+30일, 취소/회원 파기는 즉시 지운다. 조회 시각이 파기 시각과 같거나 이후면 접근 금지. cleanup은 `FOR UPDATE SKIP LOCKED`로 소량 처리한다. 이름을 지운 뒤 최소 상태/일치 결과는 BE-075의 정책에 따르며 원 이름 복원 경로는 없다.

## API·연결 규격

- 앱 JWT: `POST /api/v1/identity-verifications/requests` — purpose=RESIDENCY, consentAccepted=true, 설정된 consentVersion 필요. SDK용 공개 store/channel/ref/mode/expiry만 반환.
- 앱 JWT: `GET /api/v1/identity-verifications/requests/{id}`, `POST .../{id}/complete`, `POST .../{id}/cancel`. 이름/회원/성공 값 입력 없음. 다른 회원은 동일404. 응답 no-store. callback/mock-success 없음.
- 관리자 쿠키+CSRF+REVIEW+기존 residence-evidence reviewer allowlist: `POST /api/v1/admin/review/identity-verifications/{id}/verified-name`. CLAIMED인 이름만, 별도 접근 기록이 커밋돼야 반환.
- BE-075 내부 `claimForResidence(memberId, requestId, applicationId)`, `finalizeResidence(applicationId, decidedAt)`, `cancelResidence(applicationId)`: MANDATORY transaction. 호출자가 먼저 신청의 소유권/상태를 검증하고 같은 트랜잭션에서 신청을 생성/갱신해야 한다. 임의 application ID를 받는 HTTP는 만들지 않는다. 후속 BE-075는 아직 To Do이므로 실제 소비자 연결까지 완료했다고 주장하지 않는다.
- 기존 capabilities 기본 DISABLED 계약 유지. 모듈 비활성 시 새 경로는 미등록. storage-enabled(수명주기/파기)와 api-enabled(새 인증)를 분리해 신규 요청 차단 중에도 파기를 계속할 수 있게 한다. api 활성에는 storage, 동의 버전, 키/상점/채널, 계약·처리방침 승인 플래그가 모두 필요하다. TEST는 TEST_ONLY, 실제 거주 인증은 계속 미출시.

## 검증·완료 경계

단위: richer TEST/LIVE 제공자·이름 최소화·암호 변조/다른 AAD/키 회전·설정 fail-closed. HTTP: JWT/관리자 분리, CSRF, 잘못된 입력/서버 상태 위조, no-store/이름 비노출. PostgreSQL: V102→V104, 한 회원 중복 시작·서버 두 인스턴스 소비 경합·취소/만료 중 늦은 응답·같은 신청 멱등/다른 신청 거부·호출자 rollback·권한/감사 실패 시 비공개·파기/회원 삭제. 기본 전체 test/전용 postgresTest와 개인정보/마이그레이션 가드 수행.

실제 사람의 PortOne 성공 응답과 BE-075의 실제 호출은 각각 외부 참여/후속 업무가 필요하다. 구현 완료·로컬 합성 통합·운영 출시를 구분하며 이 조건을 숨겨 Done 처리하지 않는다.

## 백업 파기 경계 보완 (코드 탐색 후 추가)

DB 전체 덤프가 이름 암호문을 보존하면 행을 지워도 동일 key ring으로 복원될 수 있다. 임시 본인확인 요청 행은 복구보다 재인증을 우선하므로 **identity_verification_request의 데이터 전체를 pg_dump에서 제외**한다. 스키마·마이그레이션·이름 없는 접근 감사는 백업한다. 로컬 백업 helper, 일일 백업, 리허설 명령을 수정/실행 검증하고 실제 격리 dump/restore에서 이름/요청 행0을 확인한다. 복원한 미완료 신청은 재인증/보완이 필요하며 BE-075가 이를 실패로 처리해야 한다.

운영 CD controller의 덤프 코드는 저장소에 원본이 없고 신뢰 checksum으로 관리된다. 이번 작업에서 운영 controller를 임의 패치하지 않는다. api 활성화에 `backup-exclusion-verified=true`를 추가로 요구해 운영 담당자가 모든 덤프 경로(자동 CD 포함)와 과거 실명 덤프 없음/격리 상태를 확인하기 전에는 수집을 막는다. 이 외부 확인을 로컬 테스트로 대체하지 않는다. 비용: 재해 복구 후 기존 본인확인 요청은 되살리지 않고 다시 진행해야 한다.

공식 규격: https://developers.portone.io/api/rest-v2/identityVerification , https://developers.portone.io/opi/ko/extra/identity-verification/readme-v2 , https://developers.portone.io/api/schema/v2/openapi.json
