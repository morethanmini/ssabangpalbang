---
title: 'GPS 위치정보 이용·제공 확인자료 원장 기록·열람 통제·보존 파기 (BE-032)'
type: 'feature'
created: '2026-11-04'
status: 'done'
baseline_commit: 'e4c02715f2a9e9e7877731ef8568b53c8236f37c'
jira: 'S15P31F104-127'
context: ['docs/GPS_LOCATION_DECLARATION.md', 'docs/privacy/DATA_RETENTION_INVENTORY.md', 'docs/review/spec-s15p31f104-55.md', 'docs/requirements/BE-031.md', 'docs/API.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 서버는 지금 사용자 실제 좌표를 네 곳에서 받는다. 임장 시작 근처 확인, 홈 날씨, 아파트 주변 검색 API, 챗봇 "내 위치"다. 그런데 언제, 어떤 목적으로, 어떤 결과로 위치를 썼는지 남는 기록이 없다. 남는 것은 성공한 임장 시작의 좌표 해시(`field_visit_start_request.request_fingerprint`)뿐이고, 반경 밖으로 거부된 시도는 롤백되어 흔적이 없다. 위치 동의(125)도 서버에 이력이 없다. 그래서 "필요한 동의와 실제 위치 사용이 기록으로 이어진다"는 인수 조건을 확인할 방법이 없고, 확인자료의 보존·파기·열람 권한도 정해져 있지 않다(인벤토리 Q9 `미정`).

**Approach:** 좌표를 저장하지 않는 append-only 원장 `location_usage_ledger`를 새로 만든다. 서버가 사용자 실제 좌표를 받아 처리할 때마다 회원, 시각, 목적, 처리 유형, 결과, 그 시점 동의 상태를 1행으로 남긴다. 동의·철회는 append-only `location_consent_event`에 쌓고, 원장 행에는 기록 시점의 동의 상태를 스냅샷으로 넣는다. 열람은 본인 API와 지정 관리자 API 두 경로만 둔다. 관리자 열람과 거부는 `admin_audit_log`에 남긴다. 보존 기간은 법정 기간으로 단정하지 않고 설정값으로 둔다. 파기 스케줄러는 기본으로 꺼 둔다.

## Boundaries & Constraints

**Always:**
- 원장과 동의 이력에는 위도·경도, 좌표 해시, 거리, 정확도, 주소·동 이름 등 위치를 복원하거나 좁힐 수 있는 값을 넣지 않는다. 값은 회원 ID, 시각, 목적·처리 유형·결과 코드, studyId·fieldSessionId, 동의 스냅샷만 넣는다.
- "서버가 사용자 실제 좌표를 받아 처리한 요청"마다 원장 1행을 남긴다. 기록 시점은 좌표를 실제로 처리한 지점이다(임장은 `measureDistance` 호출, 홈은 `Coordinates.parse` 성공 뒤, 검색은 `mode()==NEARBY`). 좌표를 쓰기 전에 다른 이유(권한·없는 스터디·시간·입력 형식)로 거부된 요청은 기록하지 않는다.
- 단지 중심 좌표(`apartment.latitude/longitude`), 지도 화면 범위(bounds), 관리자 지오코딩, 개발·데모 가상 좌표 생성은 "사용자 실제 위치"가 아니므로 원장 대상이 아니다. 단, 데모 모드 앱이 서버로 보낸 가상 좌표는 서버가 구분할 수 없으므로 실제 좌표와 똑같이 기록한다.
- 원장 기록은 별도 트랜잭션(`Propagation.REQUIRES_NEW`)으로 커밋한다. 바깥 요청이 롤백돼도(예: `FIELD_VISIT_OUT_OF_RANGE`) 기록은 남는다.
- 기록에 실패했을 때의 처리. 임장 시작과 주변 검색은 위치를 쓰는 결과를 만들지 않고 `503 LOCATION_LEDGER_UNAVAILABLE`로 막는다(fail-closed). 홈은 좌표를 버리고 다음 임장/기본 위치로 응답한다. 챗봇은 원래 좌표를 쓰지 않으므로 질문을 그대로 처리한다.
- 원장은 DB 트리거(행 단위 `BEFORE UPDATE OR DELETE`)로 UPDATE를 항상 막고, DELETE는 트랜잭션 안에서 `SET LOCAL ssabangpalbang.location_ledger_purge = 'on'`을 켰을 때만 허용한다. 이 플래그를 켜는 코드는 파기 작업뿐이다. TRUNCATE 트리거는 두지 않는다(2026-11-05 사용자 결정: flyway-guard·운영 CD가 INSERT/UPDATE/DELETE 트리거만 허용. 앱 코드에 원장 TRUNCATE 경로를 두지 않으며, 데모 리셋은 TRUNCATE CASCADE로 그대로 비운다). 애플리케이션 코드에 원장 UPDATE 경로를 두지 않는다(엔티티 `@Immutable`, 리포지토리는 insert·조회만).
- 원장 기록은 기능 플래그 없이 항상 켜져 있다. 끄는 설정을 만들지 않는다. 파기 스케줄러만 플래그를 두고 기본값을 false로 한다(인벤토리 6절 체크리스트).
- 보존 기간은 `ssabangpalbang.location-ledger.retention-days`로 둔다. 파기 기준은 `occurred_at <= now() - retention-days`이며 파기할 때 계산한다. 값이 바뀌면 기존 행에도 바로 적용된다.
- 본인 열람은 토큰의 memberId로만 조회하고 다른 회원 ID를 받는 파라미터를 두지 않는다. 관리자 열람은 `REVIEW` 권한에 더해 지정 관리자 ID 목록에 든 관리자만 허용한다. 허용과 거부 모두 전용 테이블 `location_ledger_view_audit`에 남긴다(2026-11-05 사용자 결정: `admin_audit_log` CHECK 교체(DROP CONSTRAINT)는 flyway-guard·운영 CD가 허용하지 않으므로 거주 증빙 V88 `residence_evidence_access_log`와 같은 별도 테이블 방식).
- core 빌드 앱에는 이번 작업으로 새 위치 요청이나 원격 활성화 경로를 만들지 않는다. 기존 core의 위치 차단(`isCoreTrack` 조기 반환, 라우트 차단, 권한 미선언)을 유지한다.
- 새 로그에는 내부 ID, 목적/결과 코드, 건수, 예외 클래스만 남긴다(인벤토리 4-1절). `infra/scripts/tests/test_log_privacy_scan.py`가 allowlist 추가 없이 통과해야 한다.
- 기존 API의 성공 응답 모양과 기존 에러 코드는 바꾸지 않는다. 임장 시작과 주변 검색에 503 코드 하나만 추가한다.

**Ask First:** (승인 전에 아래 질문의 답을 받아 이 블록에 반영한다. 구현 중에도 이 범위를 벗어나야 하면 멈추고 묻는다.)

> **2026-11-04 사용자 결정: Q1~Q8 모두 권장안.** Q1 A(180일 설정·파기 꺼짐), Q2 A(보존 기간 경과로만 파기·탈퇴 안내 한 줄), Q3 (a) A·(b) A·(c) A, Q4 A(127이 `location_consent_event`·`/members/me/location-consent` 구현, 125는 화면), Q5 A(기록만, 서버 강제 없음), Q6 A(REVIEW + 지정 관리자 ID 목록), Q7 B(API만, 화면은 125와 함께), Q8 B(세션 종료 30일 뒤 해시 삭제).

- **Q1. 확인자료 보존 기간(인벤토리 Q9).** 144(사업자 지위)가 미확정이라 법정 기간으로 단정하지 않는다.
  - A) 설정 기본값 180일. "144 결과 전 잠정값"으로 문서화하고, 파기 스케줄러는 꺼 둔 채 배포한다. 144 결과에 따라 env만 바꾼다. **(권장)** 삭제가 일어나지 않는 상태로 시작하므로 나중에 기간이 늘어도 잃는 기록이 없다.
  - B) 기본값 365일.
  - C) 기본값 없음. 값이 없으면 파기 스케줄러가 기동을 거부한다(원장 기록은 계속).
- **Q2. 탈퇴 회원의 원장 처리.**
  - A) 탈퇴 파기에서 원장을 건드리지 않고 보존 기간 경과로만 파기한다. 회원 행은 익명화되고 원장 행은 회원 ID로 남는다. 웹·앱 탈퇴 안내에 한 줄 고지한다. **(권장)** 144에서 보존 의무가 있다고 나와도 기록을 잃지 않는다. 의무가 없다고 나오면 `deletePersonalData`에 DELETE 한 줄과 트리거 예외를 추가해 B로 바꾼다.
  - B) 탈퇴 파기 때 원장도 삭제한다(동의 이력과 같이).
  - C) 탈퇴 파기 때 원장의 `member_id`를 끊고 행은 남긴다. 회원 단위 확인이 불가능해져 확인자료 목적과 맞지 않는다.
- **Q3. 기록 범위 경계.**
  - (a) 챗봇 `location`: 서버가 받지만 쓰지 않는다(`validLocation()` 호출처 없음). A) `CHATBOT_LOCATION / RECEIVED_UNUSED`로 기록 **(권장, 서버 수신 = 1행 규칙 유지)** / B) 기록하지 않고 앱이 보내지 않게 하는 일을 후속으로 둔다.
  - (b) 기기 안 임장 궤적(포그라운드 서비스, 서버 미전송): A) 서버 원장에 기록하지 않고 144 결과를 기다린다 **(권장, 서버가 받지 않는 값)** / B) 앱이 "궤적 기록 시작·종료 시각"(좌표 없음)을 새 API로 보내 `FIELD_TRACK_ON_DEVICE`로 기록한다. 계약과 FE 작업이 추가된다.
  - (c) 홈 날씨에서 서버가 Open-Meteo·Kakao 로컬로 좌표를 보내는 것: A) 처리 유형은 `USE`로 기록하고 외부 전달 대상은 목적 정의(문서)에만 적는다. `PROVIDE`/`recipient` 칸은 스키마에만 두고 쓰지 않는다 **(권장, '제공' 해당 여부는 144 판단)** / B) 실제 외부 호출마다 `PROVIDE` 행을 따로 남긴다(캐시 적중 여부를 서비스 안까지 전달해야 함).
- **Q4. 동의 이력 서버 저장 주체(125 연결).** 현재 125는 권한 안내 문구만 머지됐고(`d5d99b76`) 서버 동의 이력 테이블·API가 없다.
  - A) 127이 `location_consent_event`와 `GET/PUT/DELETE /api/v1/members/me/location-consent`를 만든다. 125(FE)는 이 계약으로 고지·동의·철회 화면을 붙인다. **(권장)** 원장 연결에 필요하고 계약을 먼저 확정해야 병렬로 진행할 수 있다.
  - B) 125가 서버까지 만든다. 127의 동의 관련 Task(B2 일부·B3 스냅샷 조회·B8)는 보류하고 원장 `consent_state`는 `NONE`으로만 기록한다.
  - C) 동의 연결을 후속 일감으로 미룬다(인수 조건 1 미충족).
- **Q5. 동의가 없거나 철회된 상태의 위치 요청.**
  - A) 서버는 거부하지 않고 원장에 `consent_state`(NONE/WITHDRAWN)로 남기기만 한다. 서버 강제(403)는 125 앱이 배포되는 시점에 따로 정한다. **(권장)** 동의 화면이 없는 기존 gps 내부 APK가 바로 깨지지 않는다.
  - B) 지금 바로 `403 LOCATION_CONSENT_REQUIRED`로 거부한다.
- **Q6. 관리자 열람 권한 방식.**
  - A) 기존 `REVIEW` 권한 경로(`/api/v1/admin/review/**`)에 지정 관리자 ID 목록(`SSABANGPALBANG_LOCATION_LEDGER_VIEWER_ADMIN_IDS`, 기본 비어 있음 = 전원 거부)을 더한다. 거주 증빙(221)과 같은 방식이다. **(권장)**
  - B) 새 `AdminPermission.PRIVACY`를 추가한다(`admin_account_permission` CHECK 교체와 계정 부여 필요).
  - C) 관리자 열람 API를 만들지 않고 본인 열람만 둔다.
- **Q7. 본인 열람 앱 화면.**
  - A) 이번 일감에서 gps 빌드 설정 화면에 "위치정보 이용 내역" 읽기 전용 목록을 넣는다.
  - B) 이번에는 API와 API.md만 만들고, 화면은 125 설정 화면 작업과 같이 한다. **(권장)** 11/17 내부 QA 범위를 늘리지 않는다.
- **Q8. 기존 임장 시작 좌표 해시(`field_visit_start_request.request_fingerprint`, 인벤토리 Q4 "위치 해시는 127과 함께") 상한.**
  - A) 지금처럼 탈퇴 파기까지 유지한다.
  - B) 같은 파기 스케줄러가 세션 종료(`field_session.ended_at`) 후 30일 지난 행을 지운다. 멱등 목적은 이미 끝난 뒤다. **(권장)** 솔트 없는 좌표 해시라 위치 파생값이고 줄이는 것이 맞다.
  - C) 해시 방식을 바꾼다(HMAC 등). 멱등 불일치 판정 계약이 바뀌어 범위가 커진다.
- 구현 중: 원장 기록 실패 정책(fail-closed/fallback)을 바꾸거나, 새 목적 코드를 추가하거나, 기존 성공 응답 필드를 바꿔야 하면 멈추고 묻는다.

**Never:**
- 원시 좌표, 궤적, 좌표 해시, 거리(`distanceMeters`), 정확도, 주소·동 이름을 원장·동의 이력·로그·응답(본인/관리자 열람)·테스트 픽스처 기댓값에 넣지 않는다. 테스트 입력 좌표는 기존 테스트처럼 단지 근처 예시값만 쓰고 로그 단언에 넣지 않는다.
- `log.*` 호출 인자에 `latitude`·`longitude`·좌표 객체를 넘기지 않는다. 로그 스캔 allowlist에 새 항목을 추가해 통과시키지 않는다.
- 원장 기록을 끄는 설정, 실패 시 조용히 건너뛰는 경로(임장 시작·주변 검색), 원장 UPDATE API를 만들지 않는다.
- 법정 보존 기간이나 사업자 지위를 코드 주석·문서·고지 문구에 확정 사실로 쓰지 않는다. "144 결과 전 잠정값", "미정(Q9)"으로 표기한다.
- core 빌드 앱에 위치 권한, 위치 측정, 동의 화면 진입점을 추가하지 않는다. 서버 설정으로 앱 위치 기능을 켜는 경로를 만들지 않는다.
- 관리자 지정 ID 목록, 원장 내용을 응답 헤더나 일반 로그에 넣지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 임장 시작 반경 안(최초·추가 참여) | `POST /studies/{id}/field-visit/start`, 권한·시간 통과, 거리 ≤ `allowed-radius-meters` | 기존 201 그대로. 원장 1행: `FIELD_VISIT_START_CHECK / USE / WITHIN_RANGE`, studyId, fieldSessionId(새 세션 ID), 동의 스냅샷 | 이후 단계(저장·알림)가 실패해 롤백돼도 원장 행은 남는다 |
| 임장 시작 반경 밖 | 거리 > 허용 반경 | 기존 `422 FIELD_VISIT_OUT_OF_RANGE`(details의 distanceMeters·allowedRadiusMeters 그대로). 원장 1행 `OUT_OF_RANGE`. fieldSessionId는 기존 세션이 있으면 그 ID, 없으면 null | 세션·참여·멱등 이력은 롤백(현행) |
| 임장 시작 재요청·이미 참여 | 같은 clientRequestId 재전송, 또는 IN_PROGRESS 참여자 | 기존 200 already 응답. 원장 1행 `ALREADY_STARTED` | 멱등 불일치(400)는 거리 계산 전이라 0행 |
| 위치 쓰기 전 거부 | 404 STUDY_NOT_FOUND, 403 FIELD_VISIT_START_FORBIDDEN, 409 시작 시간 아님, 400 입력 오류 | 기존 응답 그대로. 원장 0행 | — |
| 임장 시작 원장 기록 실패 | 원장 INSERT 예외(DB 장애 등) | `503 LOCATION_LEDGER_UNAVAILABLE`, 메시지 "위치 이용 기록을 남기지 못해 지금은 임장을 시작할 수 없어요. 잠시 후 다시 시도해 주세요." 세션·참여 생성 없음 | 로그: `[location-ledger] 기록 실패 purpose=… memberId=… exception=클래스명`, 좌표 없음 |
| 홈 좌표 있음 | `GET /api/v1/home?latitude&longitude` 유효 | 기존 응답, 날씨 basis `CURRENT_LOCATION`. 원장 1행 `HOME_WEATHER / USE / USED` | — |
| 홈 좌표 없음·형식 오류 | 파라미터 없음 / 400 `HOME_*_INVALID` | 기존 동작. 원장 0행 | — |
| 홈 원장 기록 실패 | 원장 INSERT 예외 | 200. 좌표를 쓰지 않고 다음 임장 단지 → 기본 위치로 응답(basis ≠ `CURRENT_LOCATION`). 외부 API에 사용자 좌표를 보내지 않음 | warn 로그 1줄(좌표 없음) |
| 아파트 주변 검색 | `GET /api/v1/apartments?latitude&longitude` (현재 앱은 호출하지 않음) | 기존 응답. 원장 1행 `APARTMENT_NEARBY_SEARCH / USE / USED` | 기록 실패 시 `503 LOCATION_LEDGER_UNAVAILABLE` |
| 챗봇 위치 포함 질문 (Q3a=A) | `POST …/messages` body에 `location` 있음(유효 여부 무관) | 기존 202. 원장 1행 `CHATBOT_LOCATION / USE / RECEIVED_UNUSED` | 기록 실패해도 질문은 처리, warn 로그 |
| 동의 조회·동의·철회 (Q4=A) | `GET/PUT/DELETE /api/v1/members/me/location-consent` | GET은 최신 이벤트 기준 상태. PUT은 최신이 같은 버전 AGREED면 새 행 없이 200, 아니면 AGREED 행 추가. DELETE는 최신이 AGREED면 WITHDRAWN 행 추가, 아니면 그대로 200 | PUT 버전 형식 오류 → 400 `INVALID_INPUT_VALUE` |
| 동의 없음·철회 후 위치 요청 (Q5=A) | 동의 이벤트 없음 / 최신 WITHDRAWN | 기존 기능은 그대로 동작. 원장 `consent_state=NONE`(consent 칸 null) / `WITHDRAWN`(철회 이벤트 ID·버전) | — |
| 본인 열람 | `GET /api/v1/members/me/location-usage?page&size` | 본인 행만, `occurredAt` 내림차순. 좌표 관련 필드 없음 | page<0, size∉[1,50] → 400 `INVALID_INPUT_VALUE`. 토큰 없음 → 401 |
| 회원 토큰으로 관리자 API | 앱 JWT로 `/api/v1/admin/review/location-usage` | 관리자 체인에서 401(세션 없음) | 원장 노출 없음 |
| REVIEW 권한이 있으나 지정되지 않은 관리자 | 관리자 세션, ID가 지정 목록 밖 | `403 LOCATION_LEDGER_VIEWER_REQUIRED`. `admin_audit_log` 1행 `LOCATION_LEDGER_VIEW_DENIED`, target `MEMBER`/memberId | 거부 기록은 별도 트랜잭션으로 커밋 |
| 지정 관리자 | 지정 목록 안, `memberId=` | 200, 해당 회원 행. `admin_audit_log` 1행 `LOCATION_LEDGER_VIEWED` | 없는 회원 ID → 200 빈 목록(감사 행은 남김) |
| 원장 변조 시도 | `UPDATE`/`TRUNCATE`, 또는 플래그 없는 `DELETE` | DB 예외 SQLSTATE 23514, 행 변화 없음 | — |
| 파기 스케줄러 꺼짐(기본) | `purge.enabled=false` | 삭제 없음. `retentioncheck`가 기간 지난 행 수를 출력 | — |
| 파기 스케줄러 켜짐 | `purge.enabled=true`, 기간 지난 행 2,500건 | 매 실행 최대 1,000건씩 삭제, 기간 안의 행은 유지. (Q8=B) 종료 후 30일 지난 `field_visit_start_request`도 삭제 | 실패하면 info/warn 로그(건수·예외 클래스) 후 다음 실행에 재시도 |
| 탈퇴 파기 (Q2=A) | 14일 지난 탈퇴 회원 | 원장 행 유지, `location_consent_event` 삭제, `field_visit_start_request` 삭제(현행) | — |
| core 빌드 | core APK 사용자 | 좌표 요청이 없어 원장 0행. 동의·이용 내역 API는 NONE/빈 목록 | — |

</frozen-after-approval>

## Code Map

백엔드 신규 패키지는 `backend/src/main/java/com/ssafy/ssabangpalbang/locationledger/`(이하 `locationledger/`)다.

- `backend/src/main/resources/db/migration/V101__create_location_usage_ledger.sql` (신규) -- 원장·동의 이벤트 테이블, append-only 트리거, `admin_audit_log` action CHECK 교체. **번호 주의:** develop 최고는 V99이고 `origin/codex/S15P31F104-191-listing-lifecycle`(미머지, 2026-11-04)이 V100을 쓴다. 구현 직전에 `git fetch` 후 모든 원격 브랜치의 최고 번호를 다시 확인한다.
- `locationledger/domain/LocationUsageRecord.java` (신규) -- `@Immutable` 엔티티. enum `LocationUsagePurpose`, `LocationProcessingType`, `LocationUsageOutcome`, `LocationConsentState` (신규)
- `locationledger/domain/LocationConsentEvent.java`, `LocationConsentEventType.java` (신규, Q4=A)
- `locationledger/repository/LocationUsageRecordRepository.java`, `LocationConsentEventRepository.java` (신규) -- insert·조회만. 파기용 `LocationLedgerPurgeRepository.java` (신규, JdbcTemplate)
- `locationledger/config/LocationLedgerProperties.java` (신규) -- `retention-days`, `viewer-admin-ids`, `purge.enabled/cron/batch-size`, `start-fingerprint-retention-days`
- `locationledger/service/LocationUsageRecorder.java` (신규) -- `REQUIRES_NEW`로 기록하고, 동의 스냅샷을 조회하고, 실패하면 `LocationLedgerUnavailableException`을 던진다
- `locationledger/service/LocationConsentService.java`, `LocationUsageQueryService.java`, `LocationLedgerAuditRecorder.java`, `LocationLedgerPurgeScheduler.java` (신규)
- `locationledger/controller/LocationConsentController.java`, `LocationUsageController.java`, `AdminLocationUsageController.java` (신규), `locationledger/dto/**`, `locationledger/code/LocationLedgerResponseCode.java` (신규)
- `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/service/FieldVisitStartService.java` -- `requireWithinRadius`(:457), `measureDistance` 호출 지점(:148, :164, :248, :271)에 기록 추가. `logIdempotencyMismatch`는 그대로 둔다
- `backend/src/main/java/com/ssafy/ssabangpalbang/home/service/HomeService.java` -- `getHome`(:24~44)에서 좌표 파싱 뒤 기록하고, 실패하면 좌표를 버린다
- `backend/src/main/java/com/ssafy/ssabangpalbang/apartment/service/ApartmentService.java` -- `search`의 NEARBY 분기(:140 근처)에서 기록, 실패 시 503
- `backend/src/main/java/com/ssafy/ssabangpalbang/chatbot/controller/ChatbotMessageController.java` -- `ask`(:201~224)에서 `request.location() != null`이면 기록하고 실패는 무시 (Q3a=A)
- `backend/src/main/java/com/ssafy/ssabangpalbang/global/error/ErrorCode.java` -- `LOCATION_LEDGER_UNAVAILABLE`(503), `LOCATION_LEDGER_VIEWER_REQUIRED`(403) 추가
- `backend/src/main/java/com/ssafy/ssabangpalbang/admin/domain/AdminAuditAction.java` -- `LOCATION_LEDGER_VIEWED`, `LOCATION_LEDGER_VIEW_DENIED` 추가
- `backend/src/main/java/com/ssafy/ssabangpalbang/member/repository/MemberDataPurgeRepository.java` -- `deletePersonalData`(:32~)에 `DELETE FROM location_consent_event WHERE member_id = ?` 추가 (Q4=A). 원장은 건드리지 않음 (Q2=A)
- `backend/src/main/java/com/ssafy/ssabangpalbang/member/controller/AccountDeletionPageController.java` -- `DELETION_NOTICE`(:44~61)에 원장 유지 안내 한 줄 (Q2=A)
- `backend/src/main/resources/application.yaml` -- `ssabangpalbang.location-ledger.*` 블록 추가(`residence-evidence` :268 옆)
- `frontend/app/(app)/settings.tsx` -- 탈퇴 확인 경고 목록(:836 근처)에 gps 트랙 전용 한 줄 (Q2=A)
- `infra/cd/ops/retentioncheck.sh` -- 원장 건수·기간 경과 건수·플래그·관리자 거부 건수(:208 근처 증빙 절 다음), `infra/cd/ops/tests/stub_test.sh` 기대값
- `infra/docker-compose.prod.yml`(:258 근처 `MEMBER_PURGE` 옆), `infra/.env.prod.example` -- 새 env 전달(기본값 포함)
- `docs/API.md`, `docs/ERD.md`, `docs/privacy/DATA_RETENTION_INVENTORY.md`, `docs/GPS_LOCATION_DECLARATION.md`, `docs/requirements/BE-031.md` -- 계약·인벤토리·고지 갱신
- 테스트(신규/수정): `backend/src/test/java/com/ssafy/ssabangpalbang/locationledger/**` (신규), `fieldvisit/service/FieldVisitStartServiceTest.java`, `home/service/HomeServiceTest.java`, `apartment/service/ApartmentSearchServiceTest.java`, `chatbot/controller/ChatbotMessageControllerTest.java`, `member/service/MemberWithdrawalPostgresTest.java`

## Contracts

### DB — `V101__create_location_usage_ledger.sql` (번호는 구현 직전 재확인)

```sql
-- BE-032(S15P31F104-127): 위치정보 이용·제공사실 확인자료 원장과 위치 동의 이력.
-- 좌표·좌표 해시·거리·주소를 저장하지 않는다. 보존 기간은 설정값(미정 Q9, 144 결과 전 잠정)이고 파기 때 계산한다.
CREATE TABLE location_consent_event (            -- Q4=A일 때만
    id             BIGSERIAL    PRIMARY KEY,
    member_id      BIGINT       NOT NULL REFERENCES member(id),
    event_type     VARCHAR(10)  NOT NULL,
    notice_version VARCHAR(40)  NOT NULL,
    occurred_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_location_consent_event_type CHECK (event_type IN ('AGREED', 'WITHDRAWN'))
);
CREATE INDEX idx_location_consent_event_member ON location_consent_event (member_id, id DESC);

CREATE TABLE location_usage_ledger (
    id               BIGSERIAL    PRIMARY KEY,
    member_id        BIGINT       NOT NULL REFERENCES member(id),
    purpose          VARCHAR(40)  NOT NULL,
    processing_type  VARCHAR(10)  NOT NULL,
    recipient        VARCHAR(40),
    outcome          VARCHAR(20)  NOT NULL,
    study_id         BIGINT,
    field_session_id BIGINT,
    consent_state    VARCHAR(10)  NOT NULL,
    consent_event_id BIGINT,
    consent_version  VARCHAR(40),
    occurred_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_location_usage_ledger_purpose CHECK (purpose IN
        ('FIELD_VISIT_START_CHECK', 'HOME_WEATHER', 'APARTMENT_NEARBY_SEARCH', 'CHATBOT_LOCATION')),
    CONSTRAINT ck_location_usage_ledger_processing CHECK (processing_type IN ('USE', 'PROVIDE')),
    CONSTRAINT ck_location_usage_ledger_recipient CHECK ((processing_type = 'PROVIDE') = (recipient IS NOT NULL)),
    CONSTRAINT ck_location_usage_ledger_outcome CHECK (outcome IN
        ('WITHIN_RANGE', 'OUT_OF_RANGE', 'ALREADY_STARTED', 'USED', 'RECEIVED_UNUSED')),
    CONSTRAINT ck_location_usage_ledger_consent_state CHECK (consent_state IN ('AGREED', 'WITHDRAWN', 'NONE')),
    CONSTRAINT ck_location_usage_ledger_consent_ref CHECK ((consent_state = 'NONE') = (consent_event_id IS NULL))
);
CREATE INDEX idx_location_usage_ledger_member ON location_usage_ledger (member_id, occurred_at DESC, id DESC);
CREATE INDEX idx_location_usage_ledger_occurred ON location_usage_ledger (occurred_at);
-- study_id·field_session_id·consent_event_id는 FK를 두지 않는다(원장이 다른 테이블 정리·탈퇴 파기와 독립적으로 남아야 함).

-- append-only: UPDATE·TRUNCATE 금지, DELETE는 파기 작업이 SET LOCAL로 켠 트랜잭션에서만.
CREATE FUNCTION location_usage_ledger_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'DELETE' AND current_setting('ssabangpalbang.location_ledger_purge', true) = 'on' THEN
    RETURN OLD;
  END IF;
  RAISE EXCEPTION 'location_usage_ledger is append-only' USING ERRCODE = '23514';
END; $$;
CREATE TRIGGER location_usage_ledger_guard BEFORE UPDATE OR DELETE ON location_usage_ledger
    FOR EACH ROW EXECUTE FUNCTION location_usage_ledger_guard();
CREATE TRIGGER location_usage_ledger_no_truncate BEFORE TRUNCATE ON location_usage_ledger
    FOR EACH STATEMENT EXECUTE FUNCTION location_usage_ledger_guard();
-- 동의 이벤트: UPDATE만 금지(탈퇴 파기 DELETE는 허용) — 같은 방식의 함수 location_consent_event_guard

ALTER TABLE admin_audit_log DROP CONSTRAINT ck_admin_audit_log_action;
ALTER TABLE admin_audit_log ADD CONSTRAINT ck_admin_audit_log_action CHECK (action IN (
    'LOGIN_SUCCEEDED', 'LOGIN_FAILED', 'LOGIN_LOCKED', 'LOGOUT', 'REPORT_TARGET_VIEWED',
    'LOCATION_LEDGER_VIEWED', 'LOCATION_LEDGER_VIEW_DENIED'));
```
- 기존 행 처리: 새 테이블이라 backfill이 없다. 과거 위치 사용 기록은 만들지 않는다(추정 기록 금지).
- CD 게이트: `infra/cd/flyway_history_gate.py`가 `$$` 함수 본문과 `DROP CONSTRAINT`를 additive가 아닌 것으로 보고하므로 배포 때 수동 검토가 필요하다. V97(청구 원장 트리거)·V82(CHECK 교체)와 같은 경로다.

### 설정 (`application.yaml`)

```yaml
ssabangpalbang:
  location-ledger:
    # 미정(Q9): 144(사업자 지위) 결과 전 잠정값. 법정 기간으로 단정하지 않는다.
    retention-days: ${SSABANGPALBANG_LOCATION_LEDGER_RETENTION_DAYS:180}     # 1~3650, 밖이면 기동 실패
    viewer-admin-ids: ${SSABANGPALBANG_LOCATION_LEDGER_VIEWER_ADMIN_IDS:}   # 비면 관리자 열람 전원 거부
    start-fingerprint-retention-days: 30                                     # Q8=B
    purge:
      enabled: ${SSABANGPALBANG_LOCATION_LEDGER_PURGE_ENABLED:false}
      cron: "0 30 * * * *"   # Asia/Seoul, 회원 파기(정각)와 겹치지 않게
      batch-size: 1000
```

### REST — 신규

모든 응답은 기존 `ApiResponse` 봉투(`success`, `code`, `message`, `data`)를 쓴다. 시각은 ISO-8601 offset 문자열이다.

1. `GET /api/v1/members/me/location-usage?page=0&size=20` (회원 JWT)
   - `data`: `{ content: LocationUsageItem[], page: int, size: int, totalElements: long, totalPages: int }`
   - `LocationUsageItem`: `recordId: long`, `occurredAt: string`, `purpose: 'FIELD_VISIT_START_CHECK'|'HOME_WEATHER'|'APARTMENT_NEARBY_SEARCH'|'CHATBOT_LOCATION'`, `processingType: 'USE'|'PROVIDE'`, `recipient: string|null`, `outcome: 'WITHIN_RANGE'|'OUT_OF_RANGE'|'ALREADY_STARTED'|'USED'|'RECEIVED_UNUSED'`, `studyId: long|null`, `consentState: 'AGREED'|'WITHDRAWN'|'NONE'`, `consentVersion: string|null`, `expiresAt: string` (= occurredAt + 현재 retention-days, "현재 설정 기준 파기 예정 시각")
   - 정렬 `occurredAt DESC, recordId DESC`. size 기본 20, 범위 1~50. page ≥ 0.
   - 성공 코드 `LOCATION_USAGE_RETRIEVED`. 에러: 400 `INVALID_INPUT_VALUE`, 401.
2. `GET /api/v1/admin/review/location-usage?memberId={id}&page=0&size=20` (관리자 세션, `ADMIN_REVIEW`, Q6=A)
   - `memberId` 필수, ≥ 1. 응답은 1과 같고 각 item에 `memberId: long`가 붙는다.
   - 성공 코드 `ADMIN_LOCATION_USAGE_RETRIEVED`. 에러: 400 `INVALID_INPUT_VALUE`, 401(세션 없음), 403 `FORBIDDEN`(REVIEW 권한 없음·CSRF), 403 `LOCATION_LEDGER_VIEWER_REQUIRED`(지정 밖, 감사 행 기록).
   - 감사: 허용·지정 밖 거부 모두 `admin_audit_log`(`admin_account_id`, `login_id`, `action`, `ip_address`, `target_type='MEMBER'`, `target_id=memberId`)에 `REQUIRES_NEW`로 기록한다. REVIEW 권한이 없어 Spring Security에서 막힌 요청은 기존처럼 감사 행이 없다.
3. (Q4=A) `GET /api/v1/members/me/location-consent` → `data: { state: 'AGREED'|'WITHDRAWN'|'NONE', noticeVersion: string|null, decidedAt: string|null }`, 코드 `LOCATION_CONSENT_RETRIEVED`
4. (Q4=A) `PUT /api/v1/members/me/location-consent` body `{ "noticeVersion": string }` (1~40자, `^[A-Za-z0-9._-]+$`) → 3과 같은 `data`, 코드 `LOCATION_CONSENT_AGREED`. 최신이 같은 버전 AGREED면 새 행 없이 같은 응답. 400 `INVALID_INPUT_VALUE`.
5. (Q4=A) `DELETE /api/v1/members/me/location-consent` → 3과 같은 `data`, 코드 `LOCATION_CONSENT_WITHDRAWN`. 최신이 AGREED일 때만 WITHDRAWN 행 추가(버전은 그 AGREED의 버전).

### REST — 기존 엔드포인트 변경

- `POST /api/v1/studies/{studyId}/field-visit/start`: `503 LOCATION_LEDGER_UNAVAILABLE` 추가. 요청·성공 응답·기존 에러는 그대로다.
- `GET /api/v1/apartments` (`latitude`·`longitude` 지정 시): `503 LOCATION_LEDGER_UNAVAILABLE` 추가.
- `GET /api/v1/home`, `POST …/chatbot/…/messages`: 계약 변경 없음. 내부에서 기록만 한다.

### 에러 코드 (`ErrorCode`)

- `LOCATION_LEDGER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "LOCATION_LEDGER_UNAVAILABLE", "위치 이용 기록을 남기지 못해 지금은 처리할 수 없어요. 잠시 후 다시 시도해 주세요.")`
- `LOCATION_LEDGER_VIEWER_REQUIRED(HttpStatus.FORBIDDEN, "LOCATION_LEDGER_VIEWER_REQUIRED", "지정된 관리자만 위치정보 이용 기록을 열람할 수 있습니다.")`

### 레이어별 맞출 곳

- backend-dev: 위 전부.
- frontend-dev: 앱 계약 변경 없음. 임장 시작 503은 기존 분기(`study/[id].tsx`의 `FieldVisitStartApiError` → 서버 message 표시)로 처리된다. Q2=A이면 탈퇴 안내 한 줄을 추가한다. 동의 화면(3~5 호출)은 **125(박효정)** 범위이며 이 계약을 그대로 쓴다.
- ai-dev: 없음. AI 서버는 사용자 좌표를 받지 않는다(`ai/app`에서 latitude/longitude 검색 0건).

## Tasks & Acceptance

**Execution:**
- [x] [backend] `V101__create_location_usage_ledger.sql` -- Contracts DB 그대로 만든다(Q4≠A면 동의 테이블과 그 트리거는 뺀다). 직전에 번호 충돌을 확인한다.
- [x] [backend] `locationledger/domain`, `repository`, `config` -- 엔티티(`@Immutable`), enum 4종, insert·조회 리포지토리, `LocationLedgerProperties`(검증: retention-days 1~3650, batch-size 1~5000, viewer-admin-ids는 Set<Long>, `isViewer(adminId)`).
- [x] [backend] `LocationUsageRecorder` -- `record(memberId, purpose, outcome, studyId, fieldSessionId)`. `REQUIRES_NEW`로 최신 동의 이벤트를 조회하고(없으면 NONE) 원장에 INSERT한다. 예외는 `LocationLedgerUnavailableException`(런타임)으로 감싸고 로그는 purpose·memberId·예외 클래스만 남긴다. 반환값 없음.
- [x] [backend] `FieldVisitStartService.java` -- `requireWithinRadius`에서 거리 계산 뒤, 판정 전에 `WITHIN_RANGE`/`OUT_OF_RANGE`를 기록한다. `alreadyStartedFromHistory`·`alreadyStartedExisting`의 `measureDistance` 뒤에는 `ALREADY_STARTED`를 기록한다. 기록 예외는 `BusinessException(LOCATION_LEDGER_UNAVAILABLE)`로 바꾼다. 최초 시작 WITHIN_RANGE 행의 fieldSessionId는 세션이 아직 없으므로 null이다(Design Notes D4). `ErrorCode`에 두 코드를 추가한다.
- [x] [backend] `HomeService.java` -- `Coordinates`가 있을 때만 `HOME_WEATHER/USED`를 기록한다. 기록 예외가 나면 coordinates를 null로 보고 `selectWeatherLocation`을 진행한다(warn 1줄).
- [x] [backend] `ApartmentService.java` -- NEARBY 모드일 때 `APARTMENT_NEARBY_SEARCH/USED`를 기록하고, 실패하면 503.
- [x] [backend] `ChatbotMessageController.java` (Q3a=A) -- `request.location() != null`이면 `CHATBOT_LOCATION/RECEIVED_UNUSED`를 기록하고, 실패는 warn 후 무시한다. `askService.ask` 시그니처는 바꾸지 않는다.
- [x] [backend] `LocationConsentService`·`LocationConsentController` (Q4=A) -- Contracts 3~5. 같은 회원의 동시 PUT/DELETE는 `SELECT … FROM member WHERE id=? FOR NO KEY UPDATE`로 직렬화한다.
- [x] [backend] `LocationUsageQueryService`·`LocationUsageController` -- Contracts 1. `expiresAt`은 응답을 만들 때 계산한다.
- [x] [backend] `AdminLocationUsageController`·`LocationLedgerAuditRecorder`·`AdminAuditAction` (Q6=A) -- Contracts 2. 지정 여부를 확인하고 거부 시 감사(`REQUIRES_NEW`) 후 403, 허용 시 조회 후 감사.
- [x] [backend] `LocationLedgerPurgeScheduler`·`LocationLedgerPurgeRepository` -- `@ConditionalOnProperty(prefix="ssabangpalbang.location-ledger.purge", name="enabled", havingValue="true")`. 한 트랜잭션에서 `SET LOCAL ssabangpalbang.location_ledger_purge = 'on'` 후 `DELETE … WHERE id IN (SELECT id … WHERE occurred_at <= now() - make_interval(days => ?) ORDER BY id LIMIT ?)`. (Q8=B) 같은 실행에서 `field_visit_start_request` 중 세션 `ended_at <= now() - 30일`인 행을 batch-size만큼 삭제한다. 로그는 건수만.
- [x] [backend] `MemberDataPurgeRepository.java`, `AccountDeletionPageController.java` -- (Q4=A) 동의 이벤트 삭제를 추가한다. (Q2=A) 탈퇴 안내에 "위치정보 이용 기록(시각·목적, 좌표 없음)은 정해진 보존 기간 동안 남았다가 지워져요." 한 줄을 넣는다.
- [x] [backend] `application.yaml` -- Contracts 설정 블록과 주석 "미정(Q9) 잠정값".
- [x] [backend] 테스트 -- Acceptance의 단위·HTTP·Postgres 케이스. Postgres 테스트는 `@Tag("postgres")` `LocationUsageLedgerPostgresTest`(트리거, 파기, 스키마에 좌표 컬럼 없음)이고 `MemberWithdrawalPostgresTest`에 원장 유지·동의 삭제 케이스를 추가한다.
- [x] [frontend] `frontend/app/(app)/settings.tsx` (Q2=A) -- gps 트랙(`!isCoreTrack`)에서만 탈퇴 경고 목록에 위 안내와 같은 뜻의 한 줄을 추가한다. core 문구는 바꾸지 않는다.
- [-] [frontend] **보류(Q7=A일 때만) → Q7=B로 125에 넘김** -- 설정에 "위치정보 이용 내역" 읽기 전용 화면(gps 트랙 전용)을 추가한다. Q7=B면 125 작업으로 넘긴다.
- [x] [infra] `infra/cd/ops/retentioncheck.sh`, `infra/cd/ops/tests/stub_test.sh` -- `LOCATION_LEDGER_PURGE_ENABLED`(true/false/ABSENT), `LOCATION_LEDGER_ROWS`, `LOCATION_LEDGER_PAST_RETENTION`(env의 retention-days, 없으면 180), `LOCATION_LEDGER_VIEW_DENIALS_LAST_31D`, (Q8=B) `START_FINGERPRINTS_PAST_30D`. 값 없이 `count(*)`만 출력하고, 테이블이 없으면 기존 `table_count` 처리를 따른다.
- [x] [infra] `infra/docker-compose.prod.yml`, `infra/.env.prod.example` -- `SSABANGPALBANG_LOCATION_LEDGER_RETENTION_DAYS:-180`, `…_PURGE_ENABLED:-false`, `…_VIEWER_ADMIN_IDS:-`를 전달한다. CD가 compose를 갱신하지 않으므로 운영 반영은 수동이라고 PR에 적는다.
- [x] [docs] `docs/API.md` -- 신규 5개 엔드포인트 절, 임장 시작·아파트 검색의 503 행, "회원 탈퇴" 처리 기준의 원장·동의 항목, 홈 절의 "현재 위치를 쓰면 이용 기록이 남는다" 한 줄.
- [x] [docs] `docs/ERD.md` -- 두 테이블과 `admin_audit_log` action 값.
- [x] [docs] `docs/privacy/DATA_RETENTION_INVENTORY.md` -- 2-1절 행 2개(원장·동의 이벤트, 근거 `file:line`), 2-3절 탈퇴 범위, 4-1절 관리자 접근 기록 action, 5절 "위치정보 이용·제공사실 확인자료" 행(보존 `미정(Q9)`·설정 180일 잠정, 파기 트리거·방법·주체·백업 30일), 5-2절 갱신, 7절 Q9 상태("설정값으로 구현, 기간 미확정"), Q4의 시작 위치 해시(Q8 결과), 8절 색인, 변경 이력.
- [x] [docs] `docs/GPS_LOCATION_DECLARATION.md` -- 4-3절 보관·삭제 기준을 원장으로 연결하고, 1절 표 아래에 "서버 기록" 주석(1·3·4번은 원장 기록, 2·5번은 서버 미수신)을 붙인다.
- [x] [docs] `docs/requirements/BE-031.md` -- 탈퇴 파기 표의 위치 행에 동의 이벤트 삭제와 원장 유지(Q2)를 반영한다.

**Acceptance Criteria:**
- Given 스터디 7(단지 좌표 있음), 허용 반경 1000m, 동의 이벤트 없음인 회원, when 단지에서 200m 떨어진 좌표로 임장 시작을 처음 요청하면, then 201이고 `location_usage_ledger`에 `(member_id, 'FIELD_VISIT_START_CHECK', 'USE', 'WITHIN_RANGE', study_id=7, consent_state='NONE', consent_event_id IS NULL)` 행이 정확히 1개 생긴다.
- Given 같은 조건에서 거리 1500m, when 시작을 요청하면, then 422 `FIELD_VISIT_OUT_OF_RANGE`이고 `field_session`·`field_participant`·`field_visit_start_request`는 0행 증가, 원장은 `OUT_OF_RANGE` 1행 증가.
- Given 같은 clientRequestId로 이미 성공한 회원, when 같은 요청을 다시 보내면, then 기존 already 응답이고 원장에 `ALREADY_STARTED` 1행이 추가된다.
- Given 스터디원이 아닌 회원, when 시작을 요청하면, then 403 `FIELD_VISIT_START_FORBIDDEN`이고 원장은 0행 증가.
- Given 원장 INSERT가 예외를 던지도록 만든 recorder, when 반경 안에서 시작을 요청하면, then 503 `LOCATION_LEDGER_UNAVAILABLE`이고 세션·참여·멱등 이력은 0행 증가.
- Given 홈 요청 `latitude=37.5665&longitude=126.9780`, when 원장 기록이 성공하면, then 날씨 basis가 `CURRENT_LOCATION`이고 원장 `HOME_WEATHER/USED` 1행. when 기록이 실패하면, then 200이고 basis가 `NEXT_VISIT_APARTMENT` 또는 `DEFAULT_LOCATION`이며 `OpenMeteoWeatherClient.fetch`가 그 좌표로 호출되지 않는다.
- Given 좌표 없는 홈 요청, when 처리하면, then 원장 0행.
- Given `GET /api/v1/apartments?latitude=37.5&longitude=127.0`, when 처리하면, then 원장 `APARTMENT_NEARBY_SEARCH/USED` 1행이고, keyword만 있는 검색은 0행.
- Given (Q3a=A) `location`이 붙은 챗봇 질문, when 처리하면, then 202이고 원장 `CHATBOT_LOCATION/RECEIVED_UNUSED` 1행. 기록이 실패해도 202.
- Given (Q4=A) 회원이 `PUT location-consent {"noticeVersion":"gps-location-v1"}` 후 같은 PUT을 한 번 더, 그다음 DELETE를 보내면, then `location_consent_event`는 AGREED 1행, WITHDRAWN 1행 순서이고 GET은 `{state:'WITHDRAWN', noticeVersion:'gps-location-v1'}`. 그 뒤 임장 시작 원장 행은 `consent_state='WITHDRAWN'`이고 `consent_event_id`는 WITHDRAWN 행 ID다.
- Given 회원 A와 B의 원장 행이 각각 3개, when A가 `GET /members/me/location-usage`를 부르면, then A의 3행만 최신순으로 오고, 응답 JSON에 `latitude`·`longitude`·`distance`·`fingerprint` 키가 없다.
- Given 앱 회원 JWT, when `/api/v1/admin/review/location-usage?memberId=1`을 부르면, then 401이고 원장 내용이 응답에 없다.
- Given REVIEW 권한 관리자 ID 5, `viewer-admin-ids=7`, when 5가 조회하면, then 403 `LOCATION_LEDGER_VIEWER_REQUIRED`이고 `admin_audit_log`에 `(5, 'LOCATION_LEDGER_VIEW_DENIED', 'MEMBER', memberId)` 1행. 7이 조회하면 200과 `LOCATION_LEDGER_VIEWED` 1행.
- Given 원장 행 1개, when 테스트에서 `UPDATE location_usage_ledger SET outcome='USED'`, 플래그 없는 `DELETE`, `TRUNCATE`를 각각 실행하면, then 모두 SQLSTATE 23514로 실패하고 행은 그대로다.
- Given `retention-days=180`, `occurred_at`이 181일 전인 행 3개와 179일 전인 행 2개, when 파기 스케줄러 메서드를 한 번 호출하면, then 3개만 지워진다. `purge.enabled=false` 컨텍스트에는 스케줄러 빈이 없다.
- Given (Q8=B) 종료 31일 지난 세션의 시작 이력 2행과 종료 10일 된 세션의 1행, when 파기를 실행하면, then 2행만 지워진다.
- Given (Q2=A) 원장 2행과 동의 이벤트 1행이 있는 탈퇴 회원, when `MemberDataPurgeService`가 파기하면, then 원장 2행은 남고 동의 이벤트와 `field_visit_start_request`는 0행.
- Given V101 적용 DB, when `information_schema.columns`에서 두 테이블 컬럼을 조회하면, then 이름에 `lat`, `lng`, `lon`, `coord`, `distance`, `fingerprint`, `address`가 들어간 컬럼이 0개.
- Given 변경 후 소스, when `test_log_privacy_scan.py`를 실행하면, then allowlist 변경 없이 통과한다.
- Given core 트랙 빌드(`EXPO_PUBLIC_RELEASE_TRACK=core`), when 설정 탈퇴 경고를 렌더하면, then 위치 기록 문구가 없다. gps 트랙에서는 있다.

## Spec Change Log

- 2026-11-04 승인: Ask First Q1~Q8 모두 권장안.
- 2026-11-04 리뷰 B1(contract-reviewer): BEFORE TRUNCATE 트리거가 무조건 막아 `DemoSeedResetService`의 `TRUNCATE … CASCADE`가 항상 실패. 사용자 결정 (a): TRUNCATE도 purge 플래그가 켜진 트랜잭션에서만 허용하고 데모 리셋이 플래그를 켠다. Boundaries Always 개정. UPDATE는 계속 항상 차단.
- 2026-11-05 flyway-guard(S15P31F104-280) 차단 대응: MR !226이 `REVIEW_REQUIRED`, 검토 등록 후에도 `UNSUPPORTED_SQL`(① `BEFORE TRUNCATE` 트리거 ② `ALTER TABLE admin_audit_log DROP CONSTRAINT`). 사용자 결정: TRUNCATE 트리거 제거(B1의 데모 리셋 플래그도 불필요해져 제거), 관리자 열람 감사는 신규 `location_ledger_view_audit`로 이동하고 `admin_audit_log`·`AdminAuditAction`은 건드리지 않는다. D3 개정.
- 2026-11-04 완료: B1 반영(V101 가드, `DemoSeedResetService` SET LOCAL, `DemoSeedResetPostgresTest`). MINOR m1~m3과 범위 밖 항목은 `docs/deferred-work.md`로 넘김. 수동 검증(로컬 compose gps 시나리오, 관리자 웹 감사 2행, flyway_history_gate V101 보고)은 미실행.

## Design Notes

### D1. 현재 사용자 실제 위치 사용 지점 (HEAD `e4c02715` 기준)

"단지 중심"은 아파트 좌표, "사용자"는 기기에서 잰 실제 위치다. 서버 열의 "저장"은 DB·로그·캐시·외부 전달을 뜻한다.

| # | 지점 | 좌표 출처 | 단말 → 서버 | 서버 처리·저장 | 외부 전달 | 원장 대상 |
|---|---|---|---|---|---|---|
| 1 | 홈 날씨·특보 | 사용자. `useHomeLocation.ts:54`(Balanced, 1회) | 쿼리 `latitude/longitude` `getHomeSummary.ts:40-41` → `HomeController.java:65,77` | `HomeService.java:29,51-55` CURRENT_LOCATION. Caffeine 캐시 키는 소수 3자리 `HomeWeatherService.java:155-168`. DB 저장 없음. 로그는 `basis`만 `:43-46`. nginx는 `$uri`만(쿼리 제외) `infra/nginx/ssabangpalbang.conf:6-9` | **전체 정밀도**로 Open-Meteo(`HomeWeatherService.java:36-39` → `OpenMeteoWeatherClient.java:33,87-91`)와 Kakao 로컬(`SeoulWeatherAlertAreaResolver.java:58-61` → `KakaoRegionClient.java:62-68`, 이름으로 구를 못 찾을 때). 회원 식별자는 보내지 않음. 기상청은 구역 코드만 | 예 `HOME_WEATHER` |
| 2 | 임장 시작 근처 확인 | 사용자. `study/[id].tsx:517` (개발·데모 모드는 단지 좌표 100m 남쪽 가상 좌표 `:498-514`, `developerLocationStore.ts:6` `__DEV__ \|\| demoModeEnabled`) | body `startFieldVisit.ts:59-61` → `FieldVisitController.java:216` | `FieldVisitStartService.java:87` 좌표 해시(솔트 없는 SHA-256, `FieldVisitStartFingerprint.java:14-20`), 성공 시에만 `field_visit_start_request.request_fingerprint`(V11) 저장. 거리 계산 `:490-520`은 단지 중심과 비교. 반경 밖 422 details에 distanceMeters `:457-475`(저장 없음). 탈퇴 파기 시 삭제 `MemberDataPurgeRepository.java:119` | 없음 | 예 `FIELD_VISIT_START_CHECK` |
| 3 | 챗봇 "내 위치" | 사용자. `useChatbotLocation.ts:57`(버튼 누를 때) | body `location` `sendChatbotMessage.ts:31` → `ChatbotMessageCreateRequest.java:31` | 역직렬화만 한다. `ChatbotMessageController.java:213-218`은 content만 넘기고, `validLocation()`(:40)은 호출처가 없다. 저장·로그·LLM 전달 없음 | 없음(AI 서버 좌표 0건) | 예(Q3a) `CHATBOT_LOCATION` |
| 4 | 아파트 주변 검색 API | 사용자(API 정의상) | `ApartmentController.java:133-143` → NEARBY `ApartmentSearchCondition.java:70` | `ApartmentService.java:140-143` DB 반경 조회, 응답에 좌표 에코. 저장 없음. **현재 앱은 호출하지 않는다**: `map.tsx:578-582`가 `listScope='viewport'`, `nearbyOrigin=null`로 고정 | 없음 | 예 `APARTMENT_NEARBY_SEARCH` |
| 5 | 지도 탭 내 위치 | 사용자. `map.tsx:779-784`(카메라), `:1535` followUserLocation, `:1545` LocationPuck | 직접 전송 없음. 카메라가 내 위치를 따라가면 화면 bounds(`getApartmentsInBounds.ts:53`, 광고 `presaleFeed.ts:79-81`, `listingFeed.ts:63-68`)가 간접적으로 주변을 드러낸다 | bounds는 저장·로그 없음 | Mapbox SDK 텔레메트리 **확인 필요(인벤토리 Q12)** | 아니오(화면 범위, 사용자 좌표 아님) |
| 6 | 임장 궤적 | 사용자. 포그라운드 서비스 `fieldTrackRunner.ts:117,162` | **보내지 않음.** 앱 문서 디렉터리 `fieldTrackStorage.ts`, 요약 화면은 API 호출 없음 `field-summary/[sessionId].tsx:41`, 갤러리 저장은 사용자 선택 `:261`. 로그아웃 시 삭제 `authStore` → `discardFieldTrack` | — | — | 아니오(Q3b) |
| 7 | 임장 지도 내 위치 표시 | 사용자. `field/[sessionId].tsx:754-761` `Mapbox.UserLocation onUpdate` | 전송 없음(카메라·캐릭터 표시) | — | Mapbox 텔레메트리(Q12) | 아니오 |
| 8 | 임장 사진 | 사진 EXIF | `fieldPhotoUpload.ts:15-18`에서 JPEG로 다시 인코딩한 뒤 업로드. EXIF GPS는 남지 않을 것으로 보이나 실기기 확인 기록 없음 | 원본 S3, 공개 사본은 EXIF 제거 `FileDerivativeKind.java:7` | — | 아니오(Deferred 확인) |
| 9 | 홈 나침반 `NextVisitCompass.tsx:50,68` | 사용자 | 어디에서도 import하지 않음(미사용 컴포넌트, 목업 목적지) | — | — | 아니오 |
| 10 | 보행 길찾기 `getWalkingRoute.ts:29-38` | 출발지 인자 | 호출처 없음. 호출되면 앱이 Mapbox Directions로 좌표를 직접 보냄 | — | (잠재) Mapbox | 아니오(미사용) |
| — | 단지 중심 좌표 사용(참고) | 단지 | 임장 경로 `FieldVisitRouteService.java:125`, 관리자 임장 현황 `FieldVisitOverviewResponse.java:38`, 광고 위치 `CampaignDetails.java:14`, 챗봇 장소 검색 | 개인 위치 아님 | Kakao 로컬(단지 좌표) | 아니오 |

core 빌드: 홈·스터디·임장·챗봇 라우트가 막혀 있고(`releaseTrack.ts` `CORE_BLOCKED_SEGMENTS`), 아파트 상세의 챗봇은 `!isCoreTrack`일 때만 렌더하며(`apartment/[id].tsx:365`), 지도는 `if (isCoreTrack) return;`(`map.tsx` 위치 effect)로 위치를 측정하지 않는다. 위치 권한도 선언하지 않는다(GPS 선언 1절). 따라서 core 사용자의 원장은 0행이고, 이번 작업은 앱의 core 동작을 바꾸지 않는다.

### D2. 원장 구조를 이렇게 정한 이유

- **좌표를 넣지 않는다:** 확인자료는 "이용했다는 사실"의 증빙이고 위치 자체는 필요 없다. 거리는 단지 좌표와 함께 보면 위치를 반경 수준으로 좁힐 수 있어서, 결과 코드(`WITHIN_RANGE`/`OUT_OF_RANGE`)로만 남긴다.
- **결과 행 1개 모델:** "시작/종료" 두 행이 아니라 처리가 끝난 결과를 1행으로 남긴다. append-only라 갱신할 수 없으므로, 결과를 안 뒤(거리 판정 직후) 한 번에 쓴다.
- **동의 스냅샷:** 동의 이벤트는 탈퇴 파기 때 지워지지만(Q4·Q2 권장 조합), 원장 행에 기록 당시의 상태·버전·이벤트 ID가 남아 "어떤 동의 아래에서 썼는지"를 원장만으로 확인할 수 있다.
- **보존 기간을 파기 시점에 계산:** 144 결과로 기간이 바뀌어도 기존 행에 바로 적용된다. `expires_at` 컬럼을 두면 append-only라 고칠 수 없다.
- **위변조 대응 범위:** 트리거는 앱 버그, 잘못된 운영 SQL, 다른 파기 코드의 실수를 막는다. DB 슈퍼유저의 의도적 변조(트리거 비활성화)는 막지 못한다. 해시 체인은 동시 INSERT 직렬화가 필요하고, 이 위협 모델에서 얻는 것이 적어 넣지 않았다. 일일 백업 덤프(30일)가 2차 대조 자료다. 더 강한 보장이 필요하면 Deferred 후보다.

### D3. 관리자 감사 위치

**(2026-11-05 개정)** flyway-guard(280)와 운영 CD가 CHECK 교체(DROP CONSTRAINT)를 허용하지 않아, 거주 증빙(221, V88 `residence_evidence_access_log`)과 같이 별도 테이블 `location_ledger_view_audit`(admin_account_id, login_id, action `LOCATION_LEDGER_VIEWED`/`LOCATION_LEDGER_VIEW_DENIED`, target_member_id(FK 없음), ip_address, created_at)에 남긴다. 아래는 개정 전 판단 기록이다. 거주 증빙(221)은 "CHECK를 바꾸지 않으려고" 별도 접근 기록 테이블을 만들었다. 이번에는 `admin_audit_log`의 action CHECK를 교체해 재사용한다. 이유는 셋이다. 열람 대상이 회원 단위라 기존 `target_type/target_id`로 충분하다. 1년 보관 대상(PM-010 #6)과 `retentioncheck` 점검 대상이 하나로 유지된다. CHECK 교체 마이그레이션은 허용된 관행이다(V82). 대신 V101이 CD 게이트에서 수동 검토로 분류된다.

### D4. 최초 임장 시작의 fieldSessionId

최초 시작은 반경 판정이 세션 생성보다 먼저다(`FieldVisitStartService.java:164-168`). 그래서 WITHIN_RANGE 행의 `field_session_id`는 null이고 `study_id`로 연결된다(`field_session.study_id`는 UNIQUE). 기록 순서를 세션 생성 뒤로 옮기면 "기록 실패 시 세션을 만들지 않는다"는 fail-closed가 깨지므로 순서를 유지한다.

### D5. 144 미확정에 대한 처리

이 스펙은 위치정보법 적용 여부, 사업자 지위, 법정 보존 기간을 판단하지 않는다. 판단에 따라 달라지는 값은 모두 설정 또는 Ask First로 분리했다: 기간(Q1), 탈퇴 시 처리(Q2), 외부 전달의 '제공' 해당 여부(Q3c), 기기 안 궤적 기록(Q3b), 동의 강제(Q5). 원장 스키마는 `PROVIDE`/`recipient`를 미리 받을 수 있게 해 두어, 144 결과가 바뀌어도 마이그레이션 없이 기록 방식만 바꿀 수 있다.

## Verification

**Commands:**
- `cd backend && ./gradlew test --tests "com.ssafy.ssabangpalbang.locationledger.*" --tests "*FieldVisitStartServiceTest" --tests "*HomeServiceTest" --tests "*ApartmentSearchServiceTest" --tests "*ChatbotMessageControllerTest"` -- 모두 통과
- `cd backend && ./gradlew postgresTest --tests "*LocationUsageLedgerPostgresTest" --tests "*MemberWithdrawalPostgresTest"` -- 통과(Docker 필요). 트리거 23514, 파기 경계, 좌표 컬럼 0개, 탈퇴 후 원장 유지
- `cd backend && ./gradlew test` -- 기존 테스트 회귀 없음
- `python -m unittest discover -s infra/scripts/tests -p "test_log_privacy_scan.py"` -- 통과, `log_privacy_allowlist.txt` 변경 없음
- `bash infra/cd/ops/tests/stub_test.sh` -- retentioncheck 새 키 포함 전부 PASS
- `grep -n -i -E "lat|lng|lon|coord|distance|fingerprint" backend/src/main/resources/db/migration/V101__*.sql` -- 주석 외 컬럼 정의 0건
- `git ls-tree -r --name-only origin/develop backend/src/main/resources/db/migration | sort -V | tail -1` 및 원격 브랜치 전체 검색 -- V101이 비어 있음
- `cd frontend && npm run lint && npm run test:release-track` -- settings 문구 변경 후 통과

**Manual checks (if no CLI):**
- 로컬 compose에서 gps 디버그 앱으로 홈 진입, 임장 시작(반경 안/밖), 챗봇 위치 질문을 한 뒤 `SELECT purpose, outcome, consent_state FROM location_usage_ledger ORDER BY id`로 행을 확인하고, `docker logs` 출력에 좌표 숫자 패턴(`37\.[0-9]{4}`)이 없는지 확인한다.
- 관리자 웹 세션으로 지정 밖/지정 관리자 각각 `GET /api/v1/admin/review/location-usage?memberId=…`를 호출하고 `admin_audit_log` 2행을 확인한다.
- 배포 리뷰에서 `flyway_history_gate.py`가 V101을 수동 검토 대상으로 보고하는지 확인하고, 운영 적용 전 백업 절차(INF-007)를 따른다.

## Deferred

- 홈 날씨가 Open-Meteo·Kakao 로컬에 **전체 정밀도 좌표**를 보낸다(`HomeWeatherService.java:36-39`, `KakaoRegionClient.java:66-67`). 캐시 키는 이미 소수 3자리이므로 외부로 보내는 값도 3자리로 줄이면 전달 정밀도가 낮아진다. 계약 영향은 없다.
- 챗봇은 서버가 위치를 쓰지 않는데 앱이 좌표를 보내고 "내 위치 기준 · 약 Nm" 라벨을 보여 준다(`chatbotLocation.ts:86-87`). BE-002가 실제로 쓰기 전까지 보내지 않거나 문구를 맞추는 일이다(FE-001/125).
- 임장 사진의 EXIF GPS 제거를 실기기로 확인한 기록이 없다(`fieldPhotoUpload.ts:15-18` 재인코딩 의존). 서버 저장 원본에 GPS 태그가 없는지 확인이 필요하다.
- 미사용 위치 코드 정리: `NextVisitCompass.tsx`(목업 목적지), `getWalkingRoute.ts`(앱 → Mapbox 직접 전송 경로), `map.tsx`의 고정 `nearbyOrigin`·`listScope`.
- Mapbox SDK 텔레메트리(인벤토리 Q12): gps 빌드는 위치 권한이 있어 텔레메트리에 위치가 포함될 수 있다. `setTelemetryEnabled(false)` 또는 데이터 보안 선언이 필요하다.
- 동의 강제(Q5 B안)를 125 앱 배포 시점에 서버 플래그로 켜는 일.
- 관리자 웹(`admin/`)에 위치 이용 기록 조회 화면을 만드는 일(지금은 API만).
- 원장 위변조 대응 강화(해시 체인 또는 외부 WORM 저장소로 주기 반출). D2의 위협 모델을 넘을 때만.
- `admin_audit_log`·원장 열람 기록 1년 정리 작업(인벤토리 4-1 "정리 작업 없음"과 같은 문제).
