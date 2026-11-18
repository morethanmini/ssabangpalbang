# 데이터베이스 ERD

## MENTOR-06 스터디 모집글 (V116, 2026-11-10)

`study 1:N post`(살아 있는 글은 스터디당 하나). 스터디 모집·홍보 게시판(S15P31F104-249)은 새 테이블 없이 `post`에 `study_id`를 더했다. 모집글은 `board_type = 'FREE'` + `study_id`로 저장하고 API에서 게시판 `RECRUIT`로 보인다. `ck_post_board_type`을 넓히려면 `DROP CONSTRAINT`가 필요한데 CD 마이그레이션 가드가 추가형 DDL만 받기 때문이다. 기존 행은 바꾸지 않는다.

| 테이블 | 바뀐 칼럼 | 설명 |
| --- | --- | --- |
| `post` | `study_id` BIGINT NULL FK `study` | 모집글이 가리키는 스터디. 있으면 그 글은 모집글이다(저장 `board_type`은 `FREE`). 지역·단지·일정·모집 상태는 복사하지 않고 조회 때 `study`·`apartment`·`schedule`에서 읽는다(`apartment_id`만 등록 때 스터디의 단지로 채운다) |

- 제약: `ck_post_recruit_study CHECK (study_id IS NULL OR board_type = 'FREE')`. `ck_post_board_type`은 그대로(`INFORMATION`·`FREE`).
- 인덱스: `uq_post_recruit_study UNIQUE (study_id) WHERE deleted_at IS NULL`. 운영 숨김(`HIDDEN`) 글도 자리를 차지한다.
- 신고·숨김·탈퇴 파기는 `post` 기준 그대로다(새 신고 대상 유형 없음). 인기글 뷰 `post_hot_metric`과 관리자 게시글 검색에서는 모집글이 `FREE`로 잡힌다(앱 목록은 `study_id`로 걸러 자유게시판·전체에 섞지 않는다).

## MENTOR-02 공개 리포트 별점 (V114, 2026-11-10)

`report 1:N report_rating N:1 member`. 공개 리포트 TOP10(S15P31F104-243)의 점수 원천이다. 테이블 생성만 하고 기존 V1~V113은 바꾸지 않는다.

| 테이블 | 주요 칼럼 | 설명 |
| --- | --- | --- |
| `report_rating` | `id` 자동 PK, `report_id` FK `report`, `member_id` FK `member`, `score` SMALLINT, `created_at`, `updated_at` | 회원당 리포트 하나에 별점 하나. 공개본은 다시 공개하면 버전이 바뀌므로 `report` 기준으로 두어 철회 뒤 재공개해도 평가가 남는다. 랭킹은 살아 있는 공개본(`report_publication` PUBLISHED·숨김 아님·원본 스터디 삭제·취소 아님)만 본다 |

- 제약: `uk_report_rating UNIQUE (report_id, member_id)`(리포트별 집계도 이 인덱스를 탄다), `ck_report_rating_score CHECK (score BETWEEN 1 AND 5)`. 인덱스 `idx_report_rating_member (member_id)`는 탈퇴 파기용.
- 탈퇴 최종 파기 때 `MemberDataPurgeRepository`가 그 회원의 행을 지운다(`report_favorite`와 같음).
- 그 스터디의 스터디장·스터디원·임장 참여자는 자기 리포트를 평가할 수 없다. DB 제약이 아니라 서비스에서 막는다.

## BE-048 제휴 연결비 대조 (스키마 변경 없음, 2026-11-09)

기존 `bm_billing_contract → bm_billing_invoice → bm_billing_source`의 불변 청구 근거와 `bm_inquiry`의 현재 유효성·BE-047 진행 증빙을 대조한다. `bm_billing_source.source_id`는 개인정보 원본 소실 후에도 금융 증거를 보존하기 위해 문의 FK가 아니며, 조회는 source_id+수신 사업자+업종+프로필을 모두 맞춘 LEFT JOIN을 사용한다. 현재 문의가 없거나 대상이 다르면 스냅샷만 유지하고 현재 상태/증빙을 노출하지 않는다.

조정·수납·수납 취소·감사 이력은 기존 V97 원장을 재사용한다. 완료 실적을 새 청구 소스로 복제하거나 추가 금액을 만들지 않는다. 새로운 테이블/컬럼/인덱스/관계·Flyway 변경 없음. [BE-048 계약](requirements/BE-048.md).

## BE-075 거주 인증 신청·심사·배지 (V109, 2026-11-07)

`member 1:N residence_application`, `apartment 1:N residence_application`, `residence_application 1:N residence_application_evidence N:1 residence_evidence_file`, `residence_application 1:N residence_application_event`. 정책은 [PM-010](requirements/PM-010.md)·[PM-025](requirements/PM-025.md) #3, 본인확인 연결은 [연결 계약](contracts/identity-residence-binding.md). 테이블 생성만 하고 기존 V1~V108은 바꾸지 않는다.

| 테이블 | 주요 칼럼 | 설명 |
| --- | --- | --- |
| `residence_application` | `id` UUID PK(BE-074 `claimForResidence`가 받는 신청 ID), `member_id`·`apartment_id` FK, `document_type`(MAIL/BILL_CAPTURE), `status`, `round`(보완 재제출 회차), `identity_request_id` UUID(FK 없음), `reviewer_admin_id` FK NULL, 대조 4항목 `name_matched`·`address_matched`·`recent_issued`·`issuer_verified` NULL, `reason_code`·`reason_message`(200자), `supplement_due_at`, `submitted_at`, `decided_at`, `approved_at`, `valid_until`, `ended_at`, `end_reason`, `created_at`, `updated_at` | 신청·심사 결과·배지를 한 행에 둔다. 이름·주소 원문은 없고 일치 여부만 남긴다. 배지 기간은 `[approved_at, COALESCE(ended_at, valid_until))`이고 리뷰의 "작성 당시·지금" 표시는 저장하지 않고 이 기간으로 계산한다. `end_reason='ADMIN_REVOKED'`(심사자 회수)는 기간 전체를 없앤다 |
| `residence_application_evidence` | `evidence_file_id` PK·FK `residence_evidence_file`, `application_id` FK(CASCADE), `round` | 파일 하나는 신청 하나에만(PK). 증빙 원본 행은 파기 뒤에도 `DESTROYED`로 남는다 |
| `residence_application_event` | `id` 자동 PK, `application_id` FK(CASCADE), `action`, `admin_id` FK NULL, `reason_code`, `created_at` | 상태 변경 이력. `admin_id`가 있으면 심사자 처리 기록(`admin_audit_log` CHECK는 V88 방침대로 바꾸지 않는다) |

- `identity_request_id`는 FK가 없다. `identity_verification_request` 데이터는 DB 백업에서 빠지므로 복원 뒤 없을 수 있고, 그때 승인은 막고 새 본인확인을 받는다.
- 탈퇴 최종 파기 때 `MemberDataPurgeRepository`가 `residence_application`을 지우고 연결·이력은 CASCADE로 같이 지워진다(PM-010 "심사 결과: 탈퇴 시 파기").

### V109 제약 조건과 인덱스

| 대상 | 종류 | 이름 | 내용 |
| --- | --- | --- | --- |
| `residence_application` | CHECK | `ck_residence_application_document_type` | `MAIL`, `BILL_CAPTURE` |
| `residence_application` | CHECK | `ck_residence_application_status` | `SUBMITTED`, `IN_REVIEW`, `SUPPLEMENT_REQUESTED`, `APPROVED`, `REJECTED`, `EXPIRED`, `REVOKED`, `CANCELED` |
| `residence_application` | CHECK | `ck_residence_application_round` | `round >= 1` |
| `residence_application` | CHECK | `ck_residence_application_supplement` | `SUPPLEMENT_REQUESTED`일 때만 `supplement_due_at`이 있다 |
| `residence_application` | CHECK | `ck_residence_application_decided` | 승인·반려·만료·회수면 `decided_at` 필수 |
| `residence_application` | CHECK | `ck_residence_application_approved` | `approved_at`이 있으면 `valid_until > approved_at`이고 대조 4항목이 모두 TRUE |
| `residence_application` | CHECK | `ck_residence_application_badge` | 승인·만료·회수면 `approved_at` 필수 |
| `residence_application` | CHECK | `ck_residence_application_ended` | 만료·회수일 때만 `ended_at`·`end_reason`이 있다 |
| `residence_application` | CHECK | `ck_residence_application_end_reason` | `EXPIRED`, `MOVED_OUT`, `REPLACED`, `ADMIN_REVOKED` |
| `residence_application` | CHECK | `ck_residence_application_reason` | 보완 사유 5종 + 반려·회수 사유 8종(`OTHER` 공통) |
| `residence_application` | UNIQUE INDEX | `uq_residence_application_open_member` | `(member_id) WHERE status IN (SUBMITTED, IN_REVIEW, SUPPLEMENT_REQUESTED)`: 회원당 열린 신청 1개 |
| `residence_application` | UNIQUE INDEX | `uq_residence_application_approved_member` | `(member_id) WHERE status = 'APPROVED'`: 회원당 유효 인증 1개(PM-025 #3) |
| `residence_application` | INDEX | `idx_residence_application_apartment_member` | `(apartment_id, member_id) WHERE approved_at IS NOT NULL`: 리뷰 거주 인증 표시 |
| `residence_application` | INDEX | `idx_residence_application_status` | `(status, submitted_at)`: 심사 목록·주기 작업 |
| `residence_application` | INDEX | `idx_residence_application_member` | `(member_id, created_at)`: 내 최근 신청 |
| `residence_application_evidence` | CHECK | `ck_residence_application_evidence_round` | `round >= 1` |
| `residence_application_evidence` | INDEX | `idx_residence_application_evidence_application` | `(application_id, round)` |
| `residence_application_event` | CHECK | `ck_residence_application_event_action` | `SUBMITTED`, `RESUBMITTED`, `REVIEW_STARTED`, `SUPPLEMENT_REQUESTED`, `APPROVED`, `REJECTED`, `CANCELED`, `REVOKED`, `EXPIRED` |
| `residence_application_event` | INDEX | `idx_residence_application_event_application` | `(application_id, id)` |

## BE-047 제휴 진행·양측 확인 (V110, 2026-11-09)

기존 `bm_inquiry`(회원/수신 사업자 FK)와 `bm_inquiry_action`(문의 FK, 부모 삭제 CASCADE)을 확장한다. 별도 원장/TTL/연락처 사본은 없다. `partner_stage`(PENDING/CONSULTING/CONTRACTED/COMPLETED), `partner_member_confirmation`/`partner_recipient_confirmation`(PENDING/CONFIRMED/REJECTED), `partner_review_status`(PENDING/APPROVED/ON_HOLD/DISPUTED), `partner_hold_reason`(정형 사유), `partner_service_date`, `partner_evidence_reference`(증빙 대장 UUID), `partner_completed_at`(최종 승인 이력 시각)을 추가한다. 기존 lifecycle 종료가 조회 단계보다 우선하며 기존 COMPLETED 행도 서비스 단계는 PENDING으로 시작한다.

action에는 `partner_subject`(MEMBER/RECIPIENT/OPERATOR), `evidence_reference` UUID, `scheduled_date`를 추가한다. 실제 변경자는 기존 actor_member_id/actor_admin_id 둘 중 하나, 보고 주체와 분리한다. 문의+id DESC 부분 인덱스로 최신50건 keyset 페이지를 읽는다. 같은 문의/request UUID 고유 제약·회원→사업자→문의 잠금·기존 row_version 하나를 재사용한다.

CHECK로 한쪽 확인만 있는 서비스 완료, 승인 없는 완료, 정형 사유 없는 보류, 비제휴 종류에 진행 정보 설정을 거절한다. 연락처 원문·계약금/수수료·파일은 추가하지 않는다. 부모의 기존 보존/업체 사본 삭제 확인 후 cascade 파기를 그대로 적용한다. 트리거/함수 없음. 거주 인증의 V109 뒤에 V110을 사용한다. 2026-11-09 발행 준비에서 V109가 develop b3f4650c에 반영된 것을 확인하고 해당 develop을 작업 브랜치에 합쳤다. 배포 순서는 V109→V110이며 운영 이력 수정/repair/drop/번호 재사용 금지, 롤백 시 새 API·청구를 비활성화하고 열을 보존한다.

## FE-025 제휴 문의 선택 상세 (2026-11-06, 스키마 무변경)

기존 bm_inquiry와 partner_profile/partner_profile_region/business_account 관계를 사용한다. 선택 전용면적/요청 사항은 contact_ciphertext 내부의 확장 payload이며 별도 평문 열/인덱스/테이블이 없다. 미입력 구4필드 payload와 기존 fingerprint는 유지한다. 철회·취소·만료·목적 달성 시 기존 연락처와 함께 파기한다. 상태/목록 recipientName은 현재 공개 사업자명을 조회한 DTO이며 저장 스냅샷이 아니다. Flyway 추가·기존 파일 수정·운영 이력 변경 없음. [FE-025 계약](requirements/FE-025.md) 참조.

## BE-074 영속 본인확인 요청·실명 접근 기록 (V106, 2026-11-06)

`member 1:N identity_verification_request`, `admin_account 1:N identity_verification_access`. 기존 V1~V105는 수정하지 않는다. 위치 원장 V103·미매칭 거리 추천 V104·신고/제재 V105가 develop `5b32a8b7`에 반영되어, 이 MR의 미병합 본인확인 SQL만 V106으로 옮겼다. 기존 V105 DB에서 업그레이드할 때 이력/checksum/자료를 보존하는지 검증한다. 운영 적용 이력 확인·배포는 별도이며 이 작업은 운영 DB를 변경하지 않았다.

- request: UUID PK, member FK, mode(TEST/LIVE), 상태, 동의 버전/서버 생성·만료·검증 시각, application UUID(unique), name_ciphertext, destroy_after/decided_at/destroyed_at. 참조는 UUID에서 계산하며 원 PG 응답/CI·DI/전화/평문 이름은 열이 없다.
- 한 회원의 PENDING/VERIFIED 요청 부분 unique, 신청 UUID unique, 회원 FK 인덱스, 만료/이름 파기 부분 인덱스. CHECK로 상태/모드/검증 시각·이름/소비/파기 조합을 제한. AES-GCM AAD는 요청 UUID+회원 ID다.
- 신청(application_id)에는 FK를 두지 않는다(BE-075 `residence_application`, V109. 백업에서 이 행이 빠지기 때문). 일반 HTTP로 채우지 않고, BE-075가 소유권·상태를 검증한 같은 트랜잭션에서만 소비한다. TEST의 CLAIMED는 DB도 거부한다.
- access: 자동 PK, request UUID, admin FK, VIEWED/DENIED, 서버 시각. 이름/회원 ID/외부 참조 없음. 요청 FK는 없어 회원 파기 후에도1년 감사가 유지된다. 이름은 미소비 만료/확정30일/취소/탈퇴 정책으로 지우며, 회원 파기는 요청 행을 삭제한다.
- 기본 비활성. storage 활성과 신규 API 활성을 분리한다. 실거주 배지·리뷰 관계는 BE-075 범위다. 아래 BE-078의 DB 없음/TTL미정은 당시 준비 단계만 설명한다.

## 이전 준비 단계: 본인확인 서버 검증 (BE-078, 당시 DB 변경 없음)

S15P31F104-269는 BE-074/217의 독립 준비 Task다. 제공자 조회 포트와 회원·요청·제공자·명시 기한 바인딩은 **비영속 순수 Java 모델**이며 JPA entity/repository·본인확인 테이블·마이그레이션을 추가하지 않는다. 기존 Flyway 파일/적용 이력·회원/리뷰/거주 인증 관계를 변경하지 않는다.

앱 capability API는 항상 DISABLED/no-store이며 인증 요청/결과를 저장하지 않는다. 운영 제공자/목업 bean·실명·전화번호·CI/DI·증빙·서명값을 추가하지 않는다. 단일 모델의 중복 방지는 DB 고유 제약이나 분산 동시성 보장이 아니다.

후속 BE-074/BE-075/INF-007에서 실제 제공자 서버 검증, 회원 소유권·기한/재사용·영속 중복 방지, 검증 이름의 심사 중 암호화/지정 관리자 접근/확정 후 30일 파기를 검증해야 한다. PM-025 #2의 확정 보존 정책은 유지하지만 **이번에 구현된 저장/파기 기능이 아니다**. 제공자·본인확인 TTL/재사용 기간은 미정이며 임의 컬럼/관계를 ERD에 만들지 않는다.

상세: [IDENTITY-VERIFICATION-PREPARATION.md](requirements/IDENTITY-VERIFICATION-PREPARATION.md).

## 위치정보 이용 기록 원장·위치 동의 이력·관리자 열람 기록 (BE-032, S15P31F104-127, V103)

`V103__create_location_usage_ledger.sql`. 서버가 사용자 실제 좌표를 받아 처리할 때마다 남기는 확인자료 원장, 위치정보 이용 동의·철회 이력, 관리자 원장 열람·거부 기록이다.
**좌표·좌표 해시·거리·정확도·주소 컬럼은 없다.** 보존 기간은 컬럼이 아니라 설정값(`ssabangpalbang.location-ledger.retention-days`, 미정 Q9, 기본 180일은 144 결과 전 잠정값)이고 파기할 때 계산한다.
관리자 원장 열람·거부는 `admin_audit_log`가 아니라 전용 테이블 `location_ledger_view_audit`에 남긴다(스펙 D3 개정, 2026-11-05). CD 마이그레이션 가드가 `DROP CONSTRAINT`를 허용하지 않아 `admin_audit_log` CHECK를 바꾸지 않고, V88 `residence_evidence_access_log`와 같은 모양으로 둔다.

`member 1 ─ N location_usage_ledger`, `member 1 ─ N location_consent_event`, `admin_account 1 ─ N location_ledger_view_audit`.
`location_ledger_view_audit.target_member_id`는 FK가 없다(거부 기록은 회원 존재 확인 전에 남기므로 없는 ID일 수 있다).
`location_usage_ledger.study_id`·`field_session_id`·`consent_event_id`는 FK가 없다. 원장이 다른 테이블 정리·탈퇴 파기(동의 이력 삭제)와 독립적으로 남아야 하기 때문이다.

| 테이블 | 핵심 컬럼 | 설명 |
| --- | --- | --- |
| `location_usage_ledger` | `member_id`(FK `member`), `purpose`(FIELD_VISIT_START_CHECK/HOME_WEATHER/APARTMENT_NEARBY_SEARCH/CHATBOT_LOCATION), `processing_type`(USE/PROVIDE), `recipient` VARCHAR(40) NULL, `outcome`(WITHIN_RANGE/OUT_OF_RANGE/ALREADY_STARTED/USED/RECEIVED_UNUSED), `study_id` NULL, `field_session_id` NULL, `consent_state`(AGREED/WITHDRAWN/NONE), `consent_event_id` NULL, `consent_version` VARCHAR(40) NULL, `occurred_at` | 처리 결과 1행. 별도 트랜잭션으로 커밋해 바깥 요청이 롤백돼도 남는다. 동의 상태·버전·이벤트 ID는 기록 시점 스냅샷(동의 이력이 지워져도 원장만으로 확인 가능). 지금은 `USE`만 쓰고 `recipient`는 비어 있다(Q3c). append-only: 트리거가 UPDATE를 항상 막고, DELETE는 `SET LOCAL ssabangpalbang.location_ledger_purge = 'on'`을 켠 트랜잭션(보존 기간 파기 작업)에서만 허용한다. TRUNCATE 트리거는 없다(CD 마이그레이션 가드 허용 형태 밖). 앱 코드에 원장 TRUNCATE 경로는 없고 데모 리셋(demoseed 프로필)의 `TRUNCATE … CASCADE`는 원장도 비운다. 탈퇴 파기에서 지우지 않는다(Q2) |
| `location_ledger_view_audit` | `admin_account_id`(FK `admin_account`, NOT NULL), `login_id` VARCHAR(50), `action`(LOCATION_LEDGER_VIEWED/LOCATION_LEDGER_VIEW_DENIED), `target_member_id` BIGINT(FK 없음), `ip_address` VARCHAR(45) NULL, `created_at` | 지정 관리자의 원장 열람(`LOCATION_LEDGER_VIEWED`)과 REVIEW 보유·미지정 관리자의 거부(`LOCATION_LEDGER_VIEW_DENIED`). 각각 별도 트랜잭션으로 커밋. 원장 내용은 저장하지 않는다. 관리자 접근 기록이라 보존 1년(PM-010 #6), 정리 작업은 Deferred. 회원 탈퇴 파기 대상 아님 |
| `location_consent_event` | `member_id`(FK `member`), `event_type`(AGREED/WITHDRAWN), `notice_version` VARCHAR(40), `occurred_at` | 동의·철회 이력. 현재 상태는 회원의 가장 최근 행. 트리거가 UPDATE만 막는다. 탈퇴 파기 때 회원 단위로 삭제 |

### V103 제약 조건·인덱스·트리거

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `location_consent_event` | FK | (자동 이름) | `member_id -> member.id` |
| `location_consent_event` | CHECK | `ck_location_consent_event_type` | `event_type IN (AGREED, WITHDRAWN)` |
| `location_consent_event` | INDEX | `idx_location_consent_event_member` | `(member_id, id DESC)` — 최신 이벤트 조회 |
| `location_consent_event` | TRIGGER | `location_consent_event_guard` | `BEFORE UPDATE FOR EACH ROW` → SQLSTATE 23514 |
| `location_usage_ledger` | FK | (자동 이름) | `member_id -> member.id` |
| `location_usage_ledger` | CHECK | `ck_location_usage_ledger_purpose` | `purpose IN (FIELD_VISIT_START_CHECK, HOME_WEATHER, APARTMENT_NEARBY_SEARCH, CHATBOT_LOCATION)` |
| `location_usage_ledger` | CHECK | `ck_location_usage_ledger_processing` | `processing_type IN (USE, PROVIDE)` |
| `location_usage_ledger` | CHECK | `ck_location_usage_ledger_recipient` | `(processing_type = 'PROVIDE') = (recipient IS NOT NULL)` |
| `location_usage_ledger` | CHECK | `ck_location_usage_ledger_outcome` | `outcome IN (WITHIN_RANGE, OUT_OF_RANGE, ALREADY_STARTED, USED, RECEIVED_UNUSED)` |
| `location_usage_ledger` | CHECK | `ck_location_usage_ledger_consent_state` | `consent_state IN (AGREED, WITHDRAWN, NONE)` |
| `location_usage_ledger` | CHECK | `ck_location_usage_ledger_consent_ref` | `(consent_state = 'NONE') = (consent_event_id IS NULL)` |
| `location_usage_ledger` | INDEX | `idx_location_usage_ledger_member` | `(member_id, occurred_at DESC, id DESC)` — 본인·관리자 열람 |
| `location_usage_ledger` | INDEX | `idx_location_usage_ledger_occurred` | `(occurred_at)` — 보존 기간 파기·`retentioncheck` |
| `location_usage_ledger` | TRIGGER | `location_usage_ledger_guard` | `BEFORE UPDATE OR DELETE FOR EACH ROW`. DELETE는 `current_setting('ssabangpalbang.location_ledger_purge', true) = 'on'`일 때만 통과, UPDATE는 플래그와 관계없이 SQLSTATE 23514 |
| `location_ledger_view_audit` | FK | (자동 이름) | `admin_account_id -> admin_account.id` |
| `location_ledger_view_audit` | CHECK | `ck_location_ledger_view_audit_action` | `action IN (LOCATION_LEDGER_VIEWED, LOCATION_LEDGER_VIEW_DENIED)` |
| `location_ledger_view_audit` | INDEX | `idx_location_ledger_view_audit_member` | `(target_member_id, created_at)` — 회원별 열람 이력 |
| `location_ledger_view_audit` | INDEX | `idx_location_ledger_view_audit_admin` | `(admin_account_id, created_at)` — 관리자별 월 점검 |
| `location_ledger_view_audit` | INDEX | `idx_location_ledger_view_audit_created` | `(created_at)` — 1년 정리·최근 31일 거부 건수 |

- 기존 행 처리: 새 테이블 세 개라 기존 행이 없고 backfill도 없다(과거 위치 사용을 추정해 만들지 않는다). 기존 테이블(`admin_audit_log` 포함)은 바꾸지 않는다.
- 파기: `LocationLedgerPurgeScheduler`(기본 꺼짐, 매시 30분 Asia/Seoul, 실행당 최대 1000건)가 `occurred_at <= now() - retention-days` 행을 지운다. 같은 실행에서 세션 `ended_at`이 30일 지난 `field_visit_start_request`(솔트 없는 시작 위치 해시)도 지운다(Q8).
- 위변조 대응 범위: 트리거는 앱 버그·잘못된 운영 SQL·다른 파기 코드의 실수를 막는다. 트리거를 끌 수 있는 DB 슈퍼유저의 의도적 변조는 막지 못하며, 일일 백업 덤프(30일)가 2차 대조 자료다.
- CD 게이트: V103은 CD·MR 마이그레이션 가드(S15P31F104-280)의 허용 형태만 쓴다(CREATE TABLE/INDEX, COMMENT, `RETURNS trigger` plpgsql 함수, `BEFORE UPDATE|DELETE` 행 트리거). 함수·트리거 때문에 `REVIEW_REQUIRED`(운영 검토 해시 등록 후 통과)로 분류된다.
- 보존·파기 정본: [DATA_RETENTION_INVENTORY.md](privacy/DATA_RETENTION_INVENTORY.md) 2-1·5절. 운영 건수는 `retentioncheck` 2-2절(테이블이 없으면 `TABLE_ABSENT`).

## 거주 증빙 저장소 메타·열람 기록 (INF-007 B, S15P31F104-221, V88)

`V88__create_residence_evidence_file.sql`. 218(거주 인증 제출·심사)이 올라탈 증빙 원본의 저장소 메타데이터와 관리자 열람 기록이다.
`CREATE TABLE`·`CREATE INDEX`·`COMMENT`만 있고 기존 테이블·데이터는 바꾸지 않는다(CD 마이그레이션 게이트 ADDITIVE).
열람 기록은 `admin_audit_log`의 CHECK를 바꾸지 않으려고 별도 테이블에 둔다(221 Q6 확정).

`member 1 ─ N residence_evidence_file`, `admin_account 1 ─ N residence_evidence_access_log`.
`residence_evidence_access_log.evidence_file_id`는 FK가 없다(거부 기록은 행 존재 확인 전에 남기므로 없는 ID일 수 있다).

- 원본 바이트는 저장소(게이트웨이 purpose `RESIDENCE_EVIDENCE`, prefix `residence-evidence/`)에만 있고 DB와 DB 백업에는 키·메타데이터만 남는다(PM-010 #10). 회원 미디어(`file_meta`·`FileUsage`)와 분리해 회원이 증빙을 다시 내려받는 경로가 없다. 계약: [residence-evidence-storage-v1.md](../contracts/residence-evidence-storage-v1.md).
- 기능 스위치 `SSABANGPALBANG_RESIDENCE_EVIDENCE_ENABLED`는 기본 false이고 운영에서 켜지 않았다. 운영 DB에는 V88이 적용돼도 행이 없다.
- 218(V109) `residence_application_evidence.evidence_file_id`가 `residence_evidence_file(id)`를 참조한다.

| 테이블 | 핵심 컬럼 | 설명 |
| --- | --- | --- |
| `residence_evidence_file` | `member_id`(FK `member`), `status`(PENDING/STORED/DESTROYED, 기본 PENDING), `upload_key` VARCHAR(500) UNIQUE, `object_key` VARCHAR(500) UNIQUE NULL, `content_type`, `size_bytes`, `content_etag` NULL, `upload_expires_at`, `destroy_after` NULL, `destroy_reason` NULL, `destroyed_at` NULL, `created_at`, `updated_at` | 업로드 예약(PENDING, `destroy_after = upload_expires_at + 24h`, `UPLOAD_ABANDONED`) → 확인(STORED, 게이트웨이 verify가 준 불변 최종 키 `object_key`, `destroy_after` NULL) → 심사 확정 +30일·취소·탈퇴로 `destroy_after` 예약 → 파기 작업이 업로드 키·최종 키를 지우고 DESTROYED. `destroy_after <= now`면 아직 지우기 전이라도 열람 불가 |
| `residence_evidence_access_log` | `admin_account_id`(FK `admin_account`, NOT NULL), `login_id` VARCHAR(50), `action`(EVIDENCE_VIEWED/EVIDENCE_VIEW_DENIED), `evidence_file_id` BIGINT, `ip_address` VARCHAR(45) NULL, `created_at` | 지정 관리자의 열람 URL 발급(`EVIDENCE_VIEWED`)과 REVIEW 보유·미지정 관리자의 거부(`EVIDENCE_VIEW_DENIED`). 서명 URL·객체 키는 저장하지 않는다. 보존 1년(PM-010 #6), 정리 작업은 Deferred(2027-10 전) |

### V88 제약 조건과 인덱스

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `residence_evidence_file` | FK | (자동 이름) | `member_id -> member.id` |
| `residence_evidence_file` | UNIQUE | `uq_residence_evidence_file_upload_key` | `(upload_key)` |
| `residence_evidence_file` | UNIQUE | `uq_residence_evidence_file_object_key` | `(object_key)` (NULL 여러 개 허용) |
| `residence_evidence_file` | CHECK | `ck_residence_evidence_file_status` | `status IN (PENDING, STORED, DESTROYED)` |
| `residence_evidence_file` | CHECK | `ck_residence_evidence_file_size` | `size_bytes > 0` |
| `residence_evidence_file` | CHECK | `ck_residence_evidence_file_stored_key` | `status <> 'STORED' OR object_key IS NOT NULL` |
| `residence_evidence_file` | CHECK | `ck_residence_evidence_file_destroyed` | `(status = 'DESTROYED') = (destroyed_at IS NOT NULL)` |
| `residence_evidence_file` | CHECK | `ck_residence_evidence_file_reason` | `destroy_reason IS NULL OR destroy_reason IN (UPLOAD_ABANDONED, RETENTION_EXPIRED, CANCELED, MEMBER_PURGED)` |
| `residence_evidence_file` | INDEX | `idx_residence_evidence_file_destroy_due` | `(destroy_after) WHERE destroyed_at IS NULL` — 파기 작업 대상 조회(`FOR UPDATE SKIP LOCKED`) |
| `residence_evidence_file` | INDEX | `idx_residence_evidence_file_member` | `(member_id)` — 탈퇴 파기 예약 |
| `residence_evidence_access_log` | FK | (자동 이름) | `admin_account_id -> admin_account.id` |
| `residence_evidence_access_log` | CHECK | `ck_residence_evidence_access_log_action` | `action IN (EVIDENCE_VIEWED, EVIDENCE_VIEW_DENIED)` |
| `residence_evidence_access_log` | INDEX | `idx_residence_evidence_access_log_file` | `(evidence_file_id, created_at)` |
| `residence_evidence_access_log` | INDEX | `idx_residence_evidence_access_log_admin` | `(admin_account_id, created_at)` — 관리자별 월 점검 |
| `residence_evidence_access_log` | INDEX | `idx_residence_evidence_access_log_created` | `(created_at)` — 1년 정리·최근 31일 건수 |

- 기존 행 처리: 새 테이블 두 개라 기존 행이 없다. `admin_audit_log`와 그 CHECK는 그대로다.
- 보존·파기 정본: [DATA_RETENTION_INVENTORY.md](privacy/DATA_RETENTION_INVENTORY.md) 2-1·5-4절. 운영 건수는 `retentioncheck` 2-1절(테이블이 없으면 `TABLE_ABSENT`).
- 롤백: 새 버전으로 두 테이블을 지운다(적용된 V88은 고치지 않는다). 운영에서 기능을 켠 뒤라면 저장소 원본을 먼저 파기해야 한다.

## BM 문의 공통 기반 (BE-077, DB 변경 없음)

S15P31F104-267은 BE-040 전체 기능의 독립 선행 구현이다. 문의 종류·선택 업체·동의 버전/시각과 수동 중계 상태 규칙은 **순수 Java 모델**이며 JPA entity·repository·문의/동의 테이블·마이그레이션을 추가하지 않는다.
앱 capability 조회는 항상 DISABLED이며 DB에 접수/동의/전달 증빙을 생성하지 않는다. 기존 Flyway 파일과 적용 이력을 모두 유지한다.

후속 BE-040/BE-016에서만 원본 연락처·문의 내용과 동의/전달 증빙의 분리 저장, 소유권·관리자 권한·현재 업체 적격성, 영속 멱등성, 취소/전달 경쟁, 목적 달성/미처리 30일 파기, 계정 삭제·백업 복원 후 재삭제를 설계·검증한다.
이는 **아직 구현된 테이블이나 삭제 작업이 아니다**. 증빙의 별도 보존 항목/기간과 가격·중복·이의제기 기간은 미정이며 이번 ERD에 임의 컬럼/관계를 추가하지 않는다.
상세: [BM-INQUIRY-FOUNDATION.md](requirements/BM-INQUIRY-FOUNDATION.md).

FE-023(2026-11-02)은 캠페인 전용 동의 조회에서 기존 `presale_campaign.business_id`를 읽어 BE-040의 수신자 검증·문의 원장을 재사용한다. 새 테이블/컬럼/관계/마이그레이션 없음. 앱 입력은 화면 로컬 메모리이며 공개 상세 DTO나 DB에 별도 임시 저장하지 않는다. [앱/API 계약](requirements/FE-023.md).
테이블별 보존 기간·파기 시점의 정본은 [DATA_RETENTION_INVENTORY.md](privacy/DATA_RETENTION_INVENTORY.md)다(BE-016). 새 테이블은 그 문서 6절 체크리스트를 따른다.

## 관리자 BM 공통 사진 (FE-036 공통 모듈, V76·V77)

기존 회원 `file_meta`/회원 업로드 권한은 변경하지 않는다. V76 `add_bm_ad_photos`, V77 `add_bm_photo_cleanup_intent`는 이번 미병합 MR의 신규 migration이다. MR 준비 중 develop 6067080에 다른 작업의 V74 차단 인덱스가 병합되어, 본 작업의 미적용 신규 파일만 V74/V75에서 V76/V77로 이동했다. develop에 병합된 기존 V51/V52/V74 등의 파일과 적용 이력은 수정하지 않았다. 병합 직전 다른 MR 번호를 재확인한다.

| 테이블 | 핵심 연결·제약 | 역할 |
| --- | --- | --- |
| `bm_photo_collection` | campaign/partner/listing FK 중 정확히 1개, 유형별 UNIQUE | 한 실제 대상의 현재 photo revision 포인터·managed 모드·잠금 |
| `bm_photo_asset` | collection FK, uploader → admin_account FK, `(collection_id,id)` UNIQUE | 관리자 소유 임시 원본과 검증된 private 사본, 상태/크기/해시/24h 기한 |
| `bm_photo_revision` | `(collection_id,revision)` PK, 실제 actor FK, target_version/details_revision, 대표 asset 복합 FK | 불변 사진 적용·사유·도메인 감사 버전 연결 |
| `bm_photo_revision_item` | revision 복합 FK, 같은 collection의 asset FK, 순서 PK, revision 내 asset UNIQUE | 정렬 자산과 사용권 근거 스냅샷 |
| `bm_photo_operation` | actor+collection+kind+request UUID UNIQUE, fingerprint | 준비/완료/적용 멱등성. 서명 URL은 비공개 내부 데이터이며 로그/앱 DTO 금지 |
| `bm_photo_cleanup_intent` | asset FK, upload_key UNIQUE | 사본 PUT 전 원격 객체 예약. 취소/늦은 응답/검증 응답 유실 후 정리 재시도 |

- current_revision FK는 같은 collection의 revision으로 지연 검증한다. 과거 revision/item UPDATE·DELETE는 DB 트리거가 거부한다. 목록 제거는 과거 참조 삭제가 아니다.
- READY는 사본 키·SHA-256·형식·크기·폭/높이를 모두 요구한다. VERIFYING은 소유 token과 lease를 요구한다. 다른 대상 자산 재귀속은 복합 FK/서비스 모두 차단한다.
- 최초 비어 있지 않은 적용만 managed=true, 이후 빈 목록도 true 유지. 원격 I/O 전/후 짧은 트랜잭션으로 권한/대상/lease를 재확인한다.
- 도메인 update와 사진 snapshot/audit 버전 연결은 같은 트랜잭션. 기존 감사 JSON을 재작성하지 않고 immutable photo revision의 실제 target_version/details_revision/admin FK로 역참조한다.
- 임시 원본/미사용 사본의 24시간 정리만 자동화. 과거 적용된 사본·증빙 영구 보관/파기 기간은 팀 합의 필요. 운영 DB repair/이력 수정/초기화는 수행하지 않았다.
- 정리는 알려진 임시 키 삭제와 확정 키 복구를 분리한다. verify 장애 때 미확인 final을 삭제 완료로 표시하지 않는다. Gateway는 임시 키 삭제 후에도 기존 verify 매핑을 보존해야 하며, 404는 원본/복구 가능한 final 매핑이 모두 없다는 뜻이어야 한다. 이 계약의 실제 증명 전 활성화 금지.

## 관리자 아파트 매물 (BE-050, V60)

`business_account 1 ─ 0..1 broker_office 1 ─ N property_listing N ─ 1 apartment`.
`property_listing 1 ─ N property_listing_audit`. 실거래 테이블 `apartment_transaction`과 독립된 **호가** 자료다.

| 테이블 | 주요 컬럼·제약 | 역할 |
| --- | --- | --- |
| property_listing | office_id FK; source_reference(100); UNIQUE(office_id,source_reference) | 계약 사무소의 원본 매물번호. 둘 다 변경 불가, 대소문자 구분. 삭제 후에도 번호 재사용 불가 |
| property_listing | apartment_id FK; trade_type; content JSONB; details_revision>0 | 기존 서울 단지 ID 연결, 거래유형·호가·면적·층·입주 문구·확인일·사진/사용권·광고 정보. 미입력은 null |
| property_listing | status CHECK; approval JSONB; ACTIVE는 approval 필수; row_version≥0 | 내부 검수/중지 상태. 승인 스냅샷은 사업자·사무소 version, 상세 revision, 단지 fingerprint/이름/주소, 시점 보존 |
| property_listing (BE-052, V100) | lifecycle JSONB NOT NULL DEFAULT '{}'; ck_listing_lifecycle_object | 검수와 별개인 state/confirmationDueAt/expiresAt/lastConfirmedAt/evidenceReference/lastAction/confirmationPending. 기존 행의 기한을 추정하지 않음 |
| property_listing | created_by/updated_by/deleted_by_admin_id FK; (created_by_admin_id,client_request_id) UNIQUE; request_fingerprint | 실제 관리자, 생성 멱등성, 논리 삭제. 삭제 시각/행위자 동시 존재 CHECK |
| property_listing_audit | listing_id FK; UNIQUE(listing_id,listing_version); actor_admin_id FK; action/from_status/to_status | 변경마다 한 건. 감사 저장 실패 시 본체 변경도 롤백 |
| property_listing_audit | details_revision; snapshot JSONB; review JSONB; reason; created_at | 자료/단지/승인/당시 현재 버전과 검수 결과의 불변 스냅샷. REVIEW에만 review 필수 |

CREATE/UPDATE에 한정한 부분 UNIQUE(listing_id,details_revision)가 과거 상세 버전의 유일한 원본을 보존한다. 별도 변경/삭제 API는 없다. DB 관리자 권한의 직접 SQL까지 불변 보장하는 저장소라는 의미는 아니다.
사무소 원본 UNIQUE(office_id,source_reference)는 **실물 주택의 중복 판정이 아니다**. 호수·소유자 연락처를 수집하지 않으며, 다른 사무소의 같은 집 여부는 후속 정책이다.
인덱스는 apartment_id/id, 미삭제 status/trade_type/id, 감사 listing_id/id, 행위자 FK를 포함한다. 관리 목록은 ID 페이지 후 scalar row 일괄 조회로 컬렉션 페이징과 N+1을 피한다.
잠금은 admin→BM grant→business→office→listing 순서. 후보 가드는 JPA 관리 엔티티 대신 현재 DB scalar projection을 사용한다. 사업자 비활성·사무소 확인 해제/기한·취급지역·승인 버전/단지 식별정보 변경을 재확인한다.
매물 목록의 ID/count/scalar 상세는 하나의 REPEATABLE_READ 스냅샷으로 일치시킨다. 관리자/BM 권한 잠금을 유지하고, 낮은 격리수준의 기존 트랜잭션 합류는 거부한다. 별도 연결/중첩 트랜잭션이나 데이터 쓰기 잠금을 추가하지 않는다.
모든 외부 노출/문의 플래그는 false. 가격은 ASKING이다. 파일 원본은 내려받지 않고 비공개 소재/권리 근거 참조만 저장한다.
신규 V60만 추가하며 다른 팀 MR53의 V59(member_block), 운영 적용 V51/V52 및 기존 V57/V58은 수정하지 않는다. 배포 전 다른 MR 번호 예약·백업·스테이징 확인 필요. repair/이력 수정/운영 배포는 이 작업에서 하지 않는다.

BE-052(2026-11-04)는 V100 가산 컬럼만 추가한다. lifecycle의 UTC 기한은 정각부터 공통 readiness에서 차단하고, effectiveState는 조회 시 계산한다. 재확인은 content.confirmedOn(KST)을 갱신해 details_revision을 올리고, lastConfirmedAt은 서버 처리 시각이다. 기존 STATUS 감사/UPDATE 감사와 snapshot.lifecycle.lastAction을 사용하므로 적용된 action CHECK·부분 UNIQUE는 변경하지 않는다. 논리 삭제 복구는 동일 ID/원본번호·기존 문의를 보존하되 DRAFT·승인 해제이며 기존 기한을 연장하지 않는다. 앱 validUntil은 사무소/매물/확인 기한의 최솟값. 롤백·혼합 버전 배포 시 노출 gate를 끄는 절차가 필요하다. [API](API.md)의 BE-052 절과 [요구사항](requirements/BE-052.md) 참조.

## 이사·인테리어 제휴 관리 (BE-046, V58)

`business_account 1 ─ 0..1 partner_profile 1 ─ N partner_profile_region / partner_profile_audit`.
행위자는 전부 실제 admin_account FK. 관리 업종은 MOVING_PARTNER/INTERIOR_PARTNER만 허용한다.

| 테이블 | 주요 컬럼·제약 | 의미 |
| --- | --- | --- |
| partner_profile | business_id UNIQUE FK; service_type CHECK; content JSONB; details_revision>0; row_version≥0 | 제휴 소개·공개 연락처·사례/권리·가격 안내/계약, 무변경 저장도 버전 증가 |
| partner_profile | status CHECK; approved_business_version/approved_at 동시 존재; ACTIVE는 승인 필수 | 내부 검수 상태. 공개 게시 플래그 아님 |
| partner_profile | created_by/updated_by/deleted_by_admin_id FK; (created_by_admin_id,client_request_id) UNIQUE; fingerprint | 실제 행위자·멱등 생성·논리 삭제 |
| partner_profile_region | PK(partner_id,region_code), partner FK, 서울 코드 CHECK | 검색 가능한 취급지역. index(region_code,partner_id) |
| partner_profile_audit | partner_id FK, UNIQUE(partner_id,partner_version), actor_admin_id FK | 변경당 스냅샷·검수·사유·시각. 감사와 변경 원자 저장 |

관리 필터는 ID 페이지를 먼저 조회한 후 사업자·지역을 묶어 가져온다. 컬렉션 fetch join의 메모리 pagination/N+1을 피한다.
후보 가드는 스칼라 projection으로 공통 사업자 중지/업종 변경/삭제·승인 당시 version 차이·계약 기간을 매번 재확인한다.
외부 노출·문의는 false 고정. 참고 가격 UNKNOWN은 0원이 아니며 평균 별점은 후기 없음(null)이다. 실제 후기/가격 정산/문의 모델을 만들지 않는다.
기존 Flyway SQL/이력을 수정하지 않고 V58만 추가한다. develop의 신고 V57과 운영 적용 V51/V52를 유지한다. 운영 적용 전 번호 충돌·백업·스테이징 확인, 롤백 시 이력 보존. 공식 공개/검수·보관·가격 정책은 팀 합의 필요.

## 중개사무소 확인·관리 (BE-049, V56)

`business_account (REAL_ESTATE_BROKER) 1 ─ 0..1 broker_office 1 ─ N broker_office_audit`.
신규 행위자는 모두 실제 `admin_account` FK다. 회원 ID를 관리자 ID로 해석하지 않는다.

| 테이블 | 주요 컬럼·제약 | 역할 |
| --- | --- | --- |
| broker_office | business_id UNIQUE FK, created_by/updated_by_admin_id FK, (created_by_admin_id,client_request_id) UNIQUE | 관리 사업자당 사무소 한 개, 생성 멱등성 |
| broker_office | details JSONB, details_revision>0, status, row_version≥0 | 사무소명/주소/등록번호/대표자/담당/연락처/서울 취급지역. 같은 내용 재저장도 내부 revision 증가, 낙관적 수정 보호 |
| broker_office | verification JSONB, confirmed_business_version | 확인 근거·시점·체크/선택 유효기한. 둘은 함께 존재. VERIFIED는 둘 다 필수 |
| broker_office | deleted_at, deleted_by_admin_id FK | 동시 존재 CHECK, 논리 삭제. 이력 유지 |
| broker_office_audit | office_id FK, (office_id,office_version) UNIQUE, actor_admin_id FK | 변경당 감사 기록, 원자적 저장 |
| broker_office_audit | action/from_status/to_status, details JSONB, review JSONB, reason, created_at | 변경 후 전체 정보와 확인 결과 스냅샷. REVIEW에만 review 필수 |

관리 목록은 삭제 제외 id DESC 부분 인덱스, 감사 조회는 office/version UNIQUE 인덱스 사용. 행위자 FK 인덱스 포함.
JPA 감사 필드는 변경 불가로 매핑하며 수정/삭제 API를 제공하지 않는다(운영 DB 권한에 대한 별도 불변 저장 보장은 아님).
사업자 version이 확인 당시와 달라지거나 업체 비활성/삭제/유형 변경, 사무소 중지/만료/삭제, 확인 기한 경과 시 내부 listingReady=false.
실제 광고 공개 플래그는 DB에서 활성화하지 않는다. externalDisplayEnabled는 API false 고정. BE-050에서 매물 조건을 추가 검사해야 한다.
공식 확인 절차·재확인 주기·가격·증빙 파기는 팀 합의 필요. 기존 Flyway 이력 변경/repair/초기화 없이 V56만 추가한다.

DB 스키마의 기준은 `backend/src/main/resources/db/migration` 아래의 Flyway
마이그레이션이다. 이 문서는 기존 통합 ERD에 추가해야 하는 관리자 업체 및 STT 비동기 처리 영역,
아파트·실거래 배치 적재 영역, AI 실행 이력 영역, 관리자 웹 계정 영역을 정리한다.

## 관리자 업체 관리 (BE-039)

- V49: 업체 및 과거 셀프서비스 신청/감사 이력.
- V50: 관리자 등록 업체 프로필, admin_member, 최초 요청 fingerprint 및 row_version.
- V51: 업체 운영 상태, 논리 삭제 및 상태 변경 감사 메타데이터. 운영 적용 원본을 유지한다. MR !48에서 중복 재배치된 V53은 제거하며 재사용하지 않는다.
- develop의 BE-071 V48은 보존한다. MR !35의 STT V51→V52 변경은 최신 develop에서 통합했으며 실행 SQL 내용은 수정하지 않았다. 공유된 배치·회원·사진·AI·관리자 계정 마이그레이션의 실행 SQL은 수정하지 않는다.
- V55: 실제 admin_account 행위자 FK 확장. 과거 member/admin_member 값·FK·이력을 보존하고 새 기록만 admin ID로 작성한다. 자동 ID 매핑/계정 부여 없음.

```mermaid
erDiagram
    MEMBER ||--o| ADMIN_MEMBER : "member_id"
    MEMBER o|--o{ BUSINESS_ACCOUNT : "legacy created_by_member_id"
    MEMBER o|--o{ BUSINESS_ACCOUNT : "legacy updated_by_member_id"
    MEMBER o|--o{ BUSINESS_ACCOUNT : "deleted_by_member_id"
    BUSINESS_ACCOUNT ||--o{ BUSINESS_APPLICATION : "legacy business_id"
    BUSINESS_ACCOUNT ||--o{ BUSINESS_AUDIT_LOG : "business_id"
    MEMBER o|--o{ BUSINESS_AUDIT_LOG : "legacy actor_member_id"
    ADMIN_ACCOUNT o|--o{ BUSINESS_ACCOUNT : "created_by_admin_id"
    ADMIN_ACCOUNT o|--o{ BUSINESS_ACCOUNT : "updated_by_admin_id"
    ADMIN_ACCOUNT o|--o{ BUSINESS_ACCOUNT : "deleted_by_admin_id"
    ADMIN_ACCOUNT o|--o{ BUSINESS_AUDIT_LOG : "actor_admin_id"
    BUSINESS_APPLICATION o|--o{ BUSINESS_AUDIT_LOG : "legacy application_id"

    ADMIN_MEMBER {
        BIGINT member_id PK, FK
        TIMESTAMPTZ created_at
    }
    BUSINESS_ACCOUNT {
        BIGINT id PK
        BIGINT created_by_member_id FK
        BIGINT updated_by_member_id FK
        BIGINT created_by_admin_id FK
        BIGINT updated_by_admin_id FK
        BIGINT deleted_by_admin_id FK
        VARCHAR_30 business_type
        VARCHAR_150 business_name
        VARCHAR_10 business_registration_number
        VARCHAR_100 contact_name
        VARCHAR_30 contact_phone
        VARCHAR_254 contact_email
        UUID client_request_id
        VARCHAR_64 request_fingerprint
        BIGINT row_version
        VARCHAR_20 status
        TIMESTAMPTZ deleted_at
        BIGINT deleted_by_member_id FK
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }
    BUSINESS_APPLICATION {
        BIGINT id PK
        BIGINT business_id FK
        INTEGER version
        VARCHAR_20 status
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }
    BUSINESS_AUDIT_LOG {
        BIGINT id PK
        BIGINT business_id FK
        BIGINT application_id FK
        BIGINT actor_member_id FK
        BIGINT actor_admin_id FK
        VARCHAR_30 action
        BIGINT business_version
        VARCHAR_20 from_status
        VARCHAR_20 to_status
        VARCHAR_500 reason
        TIMESTAMPTZ created_at
    }
```

- BUSINESS_ACCOUNT 유일성: 기존 (created_by_member_id, client_request_id)와 신규 (created_by_admin_id, client_request_id)를 각각 유지. 숫자 ID가 같아도 서로 다른 멱등성 공간. 사업자번호 유일성/실존 검증은 별개.
- created actor는 admin/member 중 정확히 하나. 신규 행은 admin만, 과거 행은 member만. updated member는 전환 전 이력으로 보존하고 최신 updated admin과 공존할 수 있다.
- status: DRAFT/PENDING_REVIEW/ACTIVE/SUSPENDED/EXPIRED. V51 초기값은 기존 row 포함 DRAFT.
- deleted_at=null이면 deleted_by_admin_id/member_id 모두 null. 삭제 시에는 둘 중 정확히 하나의 행위자 FK 필수.
- BUSINESS_AUDIT_LOG actor_admin_id/member_id도 정확히 하나만 필요. 새 감사는 admin, 과거 감사는 member로 보존.
- 기본 관리 목록용 부분 인덱스: id DESC WHERE business_name IS NOT NULL AND deleted_at IS NULL.
- BUSINESS_AUDIT_LOG action: 기존 CREATE_DRAFT/CREATE_BUSINESS/UPDATE_BUSINESS +
  CHANGE_BUSINESS_STATUS/DELETE_BUSINESS. 기존 이력 컬럼 값은 소급 생성하지 않는다.
- 상태 변경/삭제에는 사유·이전 상태·business_version 필수. 변경 후 상태는 전이 시 필수,
  삭제 시 null. 삭제 전 업체 status는 BUSINESS_ACCOUNT에 그대로 보존한다.
- BUSINESS_APPLICATION은 과거 이력만 보존하며 새로 만들지 않는다.
- 논리 삭제는 FK 대상 row를 지우지 않는다. 실제 계약/문의 테이블은 각 후속 기능에서 정의한다.
- 업체 공개 노출 필요조건은 ACTIVE + deleted_at IS NULL + business_name IS NOT NULL.
  광고 자체의 승인·기간 등 추가 조건은 이 ERD가 대신하지 않는다.
- 가격·중복 문의 기간·이의제기 기간·보관 기한·승인 책임자는 팀 합의 필요이며 임의 컬럼 기본값을 넣지 않는다.

## 분양·미분양 캠페인 (BE-044, V54 + V55)

APPROVED는 검수 상태이며 실제 운영 게시를 의미하지 않는다. 게시 조회는 별도의 기본 비활성 서버 설정을 따른다. 과금 테이블은 추가하지 않는다.

2026-10-29 게시 조회 완료: schema/Flyway 변경 없음. 앱용 후보는 campaign/revision/business를 명시적 JDBC projection으로 읽고,
현재 사진은 기존 V76/V77 collection/current_revision→revision/item→asset 관계를 읽는다. 목록/상세 다중 읽기는
read-only REPEATABLE_READ snapshot으로 일치시킨다. 사진 본문 I/O 전후에 새 snapshot으로 게시 조건/버전을 재확인하므로
JPA 요청 캐시에 남은 과거 승인 엔티티를 공개 판정에 사용하지 않는다. 원본 키/서명 URL/사용권 근거는 공개 DTO에서 제외한다.
사진 적용의 기존 revision 증가/승인 해제 트랜잭션과 불변 이력은 변경하지 않는다. 변경 없는 SQL 정본은 그대로 유지한다.

2026-10-24 조회 API 추가: schema/Flyway 변경 없음. 캠페인·현재 승인 소재·ACTIVE 분양 광고주를
단일 JPQL join으로 읽고 ID 내림차순 커서로 스캔한다. 조회는 자료·감사·노출 이벤트를 생성하지 않는다.
기본 설정의 앱 API는 빈 응답이며 관리자 미리보기 DTO는 계약/소재 참조·내부 연락처·행위자 FK를 포함하지 않는다.

| 테이블 | 주요 컬럼 / 관계 |
|---|---|
| presale_campaign | id PK; business_id→business_account; created/updated/deleted_by_admin_id→admin_account; legacy created/updated/deleted_by_member_id→member; client_request_id UUID; request_fingerprint; status; current_revision; approved_revision; row_version; created/updated/deleted_at |
| presale_campaign_revision | id PK; campaign_id→presale_campaign; revision; details JSONB 불변 스냅샷; created_by_admin_id→admin_account 또는 legacy created_by_member_id→member; created_at |
| presale_campaign_audit | id PK; campaign_id→presale_campaign; (campaign_id,revision)→소재 복합 키; campaign_version; actor_admin_id→admin_account 또는 legacy actor_member_id→member; action; from/to_status; reason; review_details JSONB; created_at |

- 캠페인 1:N 소재/감사, 업체 1:N 캠페인. 삭제는 row/FK/이력을 남기는 논리 삭제다.
- 유일성: 캠페인 신규 (created_by_admin_id,client_request_id)와 기존 member 기반 키를 별개 유지, 소재 (campaign_id,revision).
- current_revision>0, row_version≥0, 승인 revision은 1~현재 revision; APPROVED이면 승인 revision=현재 revision.
- 관리 상태는 DRAFT/PENDING_REVIEW/APPROVED/SUSPENDED/EXPIRED. 삭제 actor는 업체와 같은 XOR 규칙.
- 캠페인 creator/revision creator/audit actor는 admin 또는 member 정확히 하나. updater는 최소 하나이며 legacy updater와 현재 admin updater 공존 가능.
- details는 객체 JSONB. 구조는 API.md의 CampaignDetails 계약. 객체를 갱신하지 않고 새 소재 행만 저장한다.
- 감사 사유는 공백 제외 1~500자. 검수 action에만 review_details(결정/4종 checks/근거/version/revision) 저장.
  생성·수정·상태·검수·삭제 모두 동일 트랜잭션에서 감사하며 저장 실패 시 전체 롤백.
- 부분 목록 인덱스 id DESC WHERE deleted_at IS NULL, 업체 FK 인덱스, 감사 (campaign_id,created_at,id).
- 실제 관리자 인증과 admin FK 연동 구현. 기존 member-only row는 보존하며 관리자 ID로 backfill하지 않는다. 신규 admin FK에 인덱스 추가, creator 인덱스는 복합 UNIQUE가 제공한다.
- API legacyActorHistory는 과거 member actor 존재 여부다. 과거 생성자의 admin ID는 null. 운영 배포·실계정 검증은 별도다.
- 계약/보관/과금 정책 기본값 없음. 요청 자료 참조는 운영자가 관리하는 식별값이며 비밀 URL/토큰을 넣지 않는다.

## STT 비동기 처리

- `V5__add_stt_job_tables.sql`: STT 작업과 요청 시도 이력
- `V14__add_stt_reliability_jobs.sql`: Kafka 발행 아웃박스와 음성 원본 삭제 재시도 작업

```mermaid
erDiagram
    MEMBER ||--o{ STT_JOB : "member_id"
    STUDY ||--o{ STT_JOB : "study_id"
    FIELD_SESSION ||--o{ STT_JOB : "session_id"
    FILE_META ||--o| STT_JOB : "audio_file_id"
    CHECKLIST_ITEM ||--o{ STT_JOB : "checklist_item_id"
    FIELD_RECORD o|--o| STT_JOB : "field_record_id"

    STT_JOB ||--o{ STT_JOB_ATTEMPT : "stt_job_id"
    MEMBER ||--o{ STT_JOB_ATTEMPT : "member_id"

    STT_JOB ||--o{ STT_DISPATCH_OUTBOX : "stt_job_id"
    FILE_META ||--o{ STT_DISPATCH_OUTBOX : "audio_file_id"
    FILE_META ||--o| STT_AUDIO_CLEANUP_JOB : "audio_file_id"

    STT_JOB {
        BIGINT id PK
        VARCHAR_50 stt_id UK
        BIGINT member_id FK
        BIGINT study_id FK
        BIGINT session_id FK
        BIGINT audio_file_id FK, UK
        BIGINT checklist_item_id FK
        BIGINT field_record_id FK, UK
        UUID initial_client_request_id
        VARCHAR_20 status
        VARCHAR_100 fail_code
        VARCHAR_500 fail_reason
        BOOLEAN retryable
        INT retry_count
        TIMESTAMPTZ requested_at
        TIMESTAMPTZ started_at
        TIMESTAMPTZ completed_at
        TIMESTAMPTZ last_dispatched_at
        INT dispatch_count
        BIGINT version
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    STT_JOB_ATTEMPT {
        BIGINT id PK
        BIGINT stt_job_id FK
        BIGINT member_id FK
        UUID client_request_id
        INT attempt_no
        VARCHAR_10 request_type
        VARCHAR_20 status
        VARCHAR_100 fail_code
        VARCHAR_500 fail_reason
        TIMESTAMPTZ requested_at
        TIMESTAMPTZ started_at
        TIMESTAMPTZ finished_at
    }

    STT_DISPATCH_OUTBOX {
        BIGINT id PK
        BIGINT stt_job_id FK
        VARCHAR_50 stt_id
        INT attempt_no
        BIGINT audio_file_id FK
        VARCHAR_500 object_key
        VARCHAR_100 content_type
        VARCHAR_20 language
        VARCHAR_20 status
        INT attempt_count
        TIMESTAMPTZ next_attempt_at
        VARCHAR_500 last_error
        TIMESTAMPTZ published_at
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    STT_AUDIO_CLEANUP_JOB {
        BIGINT id PK
        BIGINT audio_file_id FK, UK
        VARCHAR_500 object_key
        VARCHAR_20 status
        INT attempt_count
        TIMESTAMPTZ next_attempt_at
        VARCHAR_500 last_error
        TIMESTAMPTZ completed_at
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    MEMBER {
        BIGINT id PK
    }

    STUDY {
        BIGINT id PK
    }

    FIELD_SESSION {
        BIGINT id PK
    }

    FILE_META {
        BIGINT id PK
    }

    CHECKLIST_ITEM {
        BIGINT id PK
    }

    FIELD_RECORD {
        BIGINT id PK
    }
```

### V14 제약 조건과 인덱스

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `stt_dispatch_outbox` | FK | 자동 생성 | `stt_job_id -> stt_job.id` |
| `stt_dispatch_outbox` | FK | 자동 생성 | `audio_file_id -> file_meta.id` |
| `stt_dispatch_outbox` | UNIQUE | `uk_stt_dispatch_outbox_attempt` | `(stt_id, attempt_no)` |
| `stt_dispatch_outbox` | CHECK | `ck_stt_dispatch_outbox_attempt_no` | `attempt_no >= 1` |
| `stt_dispatch_outbox` | CHECK | `ck_stt_dispatch_outbox_attempt_count` | `attempt_count >= 0` |
| `stt_dispatch_outbox` | CHECK | `ck_stt_dispatch_outbox_status` | `status IN (PENDING, PUBLISHED, FAILED)` |
| `stt_dispatch_outbox` | INDEX | `idx_stt_dispatch_outbox_ready` | `(status, next_attempt_at, id)` |
| `stt_audio_cleanup_job` | FK | 자동 생성 | `audio_file_id -> file_meta.id` |
| `stt_audio_cleanup_job` | UNIQUE | `uk_stt_audio_cleanup_file` | `(audio_file_id)` |
| `stt_audio_cleanup_job` | CHECK | `ck_stt_audio_cleanup_attempt_count` | `attempt_count >= 0` |
| `stt_audio_cleanup_job` | CHECK | `ck_stt_audio_cleanup_status` | `status IN (PENDING, COMPLETED, FAILED)` |
| `stt_audio_cleanup_job` | INDEX | `idx_stt_audio_cleanup_ready` | `(status, next_attempt_at, id)` |

`stt_dispatch_outbox.(stt_id, attempt_no)`는
`stt_job.stt_id`와 `stt_job_attempt.attempt_no` 조합을 논리적으로 가리킨다.
두 테이블을 함께 참조하는 복합 FK는 두지 않고, 아웃박스의 UNIQUE 제약으로 같은
시도의 중복 발행 레코드를 방지한다.

### V14 적용 시 데이터 보정

- V14 적용 시 이미 `PENDING`인 STT 작업은 최신 `stt_job_attempt` 기준으로
  `stt_dispatch_outbox`에 등록한다.
- STT 작업이 `DONE`이고 `file_meta.upload_status = DELETED`인 음성 파일은
  `stt_audio_cleanup_job`에 등록해 실제 오브젝트 삭제를 재시도할 수 있게 한다.
- 두 보정 쿼리는 `ON CONFLICT DO NOTHING`을 사용하므로 동일 대상을 중복 생성하지
  않는다.
- 애플리케이션 시작 후 아웃박스는 `STT_RELIABILITY_ENABLED`와
  `STT_KAFKA_ENABLED`가, 삭제 작업은 `STT_RELIABILITY_ENABLED`와
  `MEDIA_GATEWAY_ENABLED`가 모두 활성화된 환경에서 처리된다.

### 마이그레이션 버전 변경 주의

STT 신뢰성 마이그레이션은 최초 브랜치 작업에서 `V12`로 추가됐다가 develop의
`V12`, `V13`과 합치면서 현재 `V14`로 변경됐다.

- 예전 STT용 `V12`를 적용하지 않은 환경은 현재 마이그레이션 순서대로 적용하면 된다.
- 예전 STT용 `V12`를 적용한 폐기 가능한 로컬 DB는 DB 또는 볼륨을 다시 생성한 뒤
  현재 `V1`~`V14`를 처음부터 적용한다.
- 예전 STT용 `V12`가 공유·보존 환경에 적용됐다면 애플리케이션을 바로 재기동하지
  않는다. `flyway_schema_history`와 두 신규 테이블의 존재 여부를 확인한 뒤 별도
  보정 절차를 합의해야 한다.
- `flyway repair`만 실행하면 이미 생성된 테이블과 현재 `V14`의 충돌을 해결하지
  못하므로 단독 대응으로 사용하지 않는다.

### V52 받아쓰기 구간 (AI-007, S15P31F104-43)

- `V52__add_field_record_transcript_segment.sql`: STT 현장 기록의 구간별 시작·종료 시각(녹음 시작 기준 밀리초)과 문장.
  녹음 1개 = 현장 기록 1개는 그대로이고, 구간은 그 기록에 딸린다. 상세는 `docs/STT_LONG_AUDIO.md`.
- STT 문장을 고치거나 기록을 지우면(soft delete) `FieldRecordService`가 그 기록의 구간을 지운다.

```mermaid
erDiagram
    FIELD_RECORD ||--o{ FIELD_RECORD_TRANSCRIPT_SEGMENT : "field_record_id (ON DELETE CASCADE)"

    FIELD_RECORD_TRANSCRIPT_SEGMENT {
        BIGINT id PK
        BIGINT field_record_id FK
        INT seq "UK(field_record_id, seq), 0부터"
        INT start_ms
        INT end_ms "start_ms 이상"
        VARCHAR_2000 text_content
        TIMESTAMPTZ created_at
    }
```

### V99 신고 대상에 BM 광고 3종 추가 (BE-043, S15P31F104-175)

- `V99__add_bm_content_report_targets.sql`: `ck_content_report_target_type`을 같은 이름으로 DROP 후 ADD해 `PRESALE_CAMPAIGN`·`PARTNER_PROFILE`·`PROPERTY_LISTING`을 더한다(V92와 같은 방식). `target_id`는 각각 `presale_campaign.id`·`partner_profile.id`·`property_listing.id`, `target_owner_id`는 회원이 아니라 `NULL`, `snapshot`은 신고 당시 `사업자 · 제목 (소재 N|매물 N)`과 설명이다. 테이블·열·데이터 변경 없음.
- CD 게이트: `DROP CONSTRAINT` 때문에 `REVIEW_REQUIRED`로 분류된다(V78·V82·V92와 같다). 운영 배포 검토 담당에게 병합 전에 공유한다.
- 롤백: 새 버전으로 CHECK를 V92 목록으로 되돌린다(적용된 V99는 고치지 않는다). 세 유형의 신고 행이 있으면 먼저 처리해야 한다.

### V92 신고 대상에 1:1 쪽지 추가 (BE-034, S15P31F104-147)

- `V92__add_content_report_message_target.sql`: `ck_content_report_target_type`을 같은 이름으로 DROP 후 ADD해 `MESSAGE`를 더한다(V78과 같은 방식). `MESSAGE` 신고의 `target_id`는 받은 쪽지의 `notification.id`, `target_owner_id`는 보낸 사람(`notification.actor_id`), `snapshot`은 신고 당시 `notification.body`다. 테이블·열·데이터 변경 없음.
- 번호: 스펙은 V89였지만 `origin/develop`에 `V89__add_photo_draft_analysis.sql`(S15P31F104-236)이 있고, V88 중복 해소(!163)로 챗봇 생성 추적(S15P31F104-120)이 V90을 쓰게 돼 V91로 정했다. 병합 직전 최고 번호를 다시 확인한다. 이어서 `V91__add_report_generation_trace.sql`(S15P31F104-119)이 develop에 먼저 들어와 V92가 됐다.
- CD 게이트: `flyway_history_gate.classify`가 `DROP CONSTRAINT` 때문에 `REVIEW_REQUIRED`로 분류한다(V78·V82와 같다).
- 차단 숨김(BE-034)은 조회 조건이라 스키마 변경이 없다. 내가 차단한 회원(`member_block.blocker_id = 나`)이 `actor_id`인 `MESSAGE`·`MEMBER_FOLLOWED` 알림을 목록·미읽음 수에서 뺀다.
- 롤백: 새 버전으로 CHECK를 V78 목록으로 되돌린다(적용된 V92은 고치지 않는다). `target_type='MESSAGE'` 신고 행이 있으면 먼저 처리해야 한다.

### V87 탈퇴 파기용 알림 actor 인덱스 (BE-016, S15P31F104-55)

- `V87__add_member_purge_actor_index.sql`: `CREATE INDEX idx_notification_actor_id ON notification (actor_id) WHERE actor_id IS NOT NULL`. 탈퇴 파기가 탈퇴자가 actor인 알림(`MEMBER_FOLLOWED`·`STUDY_APPLICATION_SUBMITTED`, `deleteContents=true`일 때 보낸 쪽지 `MESSAGE`)을 회원 1명당 트랜잭션 안에서 지울 때 `notification` 전체를 훑지 않게 한다. 시스템 알림은 `actor_id`가 NULL이라 인덱스에서 뺀다. 테이블·열·데이터 변경 없음.
- 원장 없는 탈퇴 회원 backfill은 V87에 없다(CD 마이그레이션 게이트가 데이터 변경 SQL을 막는다). 운영에서 사람이 SQL 1회로 처리한다([F104_CD_RECOVERY_STATUS.md](ops/F104_CD_RECOVERY_STATUS.md) 8-1-1).
- 롤백: 새 버전으로 인덱스를 지운다(적용된 V87은 고치지 않는다).

### V82 관리자 감사 기록 대상 (BE-021, S15P31F104-104)

- `V82__add_admin_audit_log_target.sql`: `admin_audit_log.target_type VARCHAR(30) NULL`, `target_id BIGINT NULL`, `ck_admin_audit_log_action`에 `REPORT_TARGET_VIEWED` 추가. 관리자가 신고 대상 상세(신고 설명·신고 당시 스냅샷)를 열면 어떤 대상을 봤는지 남긴다(PM-010 관리자 접근 기록). 기존 로그인 기록은 두 칸이 NULL.
- 롤백: 새 버전으로 CHECK를 되돌리고 열을 지운다(적용된 V82는 고치지 않는다).

### V81 체크리스트 항목 선택 이유 (AI-009, S15P31F104-46)

- `V81__add_checklist_item_selection_reason.sql`: `checklist_item.selection_reason VARCHAR(200) NULL`. 단지 특성(준공 30년 이상, 세대당 주차 1대 미만) 때문에 넣은 항목의 이유. 기존 항목·공통 기준 항목은 NULL.
- 롤백: 새 버전으로 열을 지운다(적용된 V81은 고치지 않는다).

### V66 음성 분배 반영 출처 (FE-007, S15P31F104-45)

- `V66__add_field_record_voice_source.sql`: `field_record`에 `source_record_id`(출처 STT 기록, 자기 참조 FK), `source_version`(반영 당시 STT 문장 SHA-256), `source_spans`(JSONB 배열 `[{seq, charStart, charEnd, startMs, endMs}]`)를 추가한다.
- 세 값은 모두 NULL(직접 쓴 기록)이거나, `source_type='TEXT'`에서 모두 있어야 한다(`ck_field_record_voice_source`). 원래 STT 기록은 그대로 남는다.
- 롤백: 새 열·제약·인덱스만 추가했으므로, 되돌릴 때는 새 버전 마이그레이션으로 `DROP CONSTRAINT`·`DROP INDEX`·`DROP COLUMN`을 한다(적용된 V66은 고치지 않는다).

## 아파트·실거래 배치 적재

- `V38__add_batch_ingest_schema.sql`: 실거래 컬럼 추가, 작업 원장 2개, 결손 원장, 수동 매칭 규칙
- `V39__add_spring_batch_metadata.sql`: Spring Batch 5.2.6 메타데이터(`batch_*` 6개 테이블, 시퀀스 3개)
- `V40__add_apartment_match_rule_soft_delete.sql`: 수동 매칭 규칙 소프트 삭제(`deleted_at`, 살아 있는 규칙끼리만 부분 UNIQUE, 아래 "V40 수동 매칭 규칙 소프트 삭제")
- `V69__add_apartment_manual_registration.sql`: 아파트 출처·수동 등록 기록 컬럼, K-apt 연결 결정 테이블(S15P31F104-223, 아래 "V69 아파트 수동 등록·K-apt 연결 결정")
- `V70__add_apartment_merge.sql`: 분할 단지 병합 단지코드 별칭·병합 이력 테이블(S15P31F104-238, 아래 "V70 분할 단지 병합")
- `V71__add_transaction_source_and_exclusion.sql`: 실거래 원문 보관·결손 제외 규칙, 원장 `excluded_count`, 결손 `exclusion_rule_id`(S15P31F104-207, 아래 "V71 실거래 원문·결손 제외 규칙")
- `V72__add_transaction_link_review_and_relink.sql`: 저장 거래 연결 검수 상태, 재연결 이력·항목, 원문 aptSeq 표현식 인덱스(S15P31F104-226, 아래 "V72 기존 매칭 검수·재연결")
- `V73__add_apartment_transfer_history.sql`: 수동 단지 삭제·이관 이력(S15P31F104-223 검토 반영, 2026-10-26 결정 D1, 아래 "V73 수동 단지 삭제·이관 이력")
- `V104__create_apt_seq_geocode.sql`: 미매칭 묶음 거리 추천의 aptSeq 대표 주소 카카오 좌표 캐시(spec-geo-candidate-recommend, 아래 "V104 미매칭 묶음 거리 추천 좌표 캐시")

키·단위·카운터·재적재 규칙은 [BATCH_INGEST.md](BATCH_INGEST.md)를 따른다.

```mermaid
erDiagram
    APARTMENT ||--o{ APARTMENT_TRANSACTION : "apartment_id"
    APARTMENT ||--o{ APARTMENT_MATCH_RULE : "apartment_id"
    APARTMENT |o--o{ APARTMENT_KAPT_LINK_DECISION : "apartment_id (CONVERTED만)"
    APARTMENT ||--o{ APARTMENT_KAPT_ALIAS : "apartment_id (병합 대표)"
    INGEST_EXCLUSION_RULE |o--o{ INGEST_GAP : "exclusion_rule_id (V71)"
    TRANSACTION_RELINK_HISTORY ||--o{ TRANSACTION_RELINK_ITEM : "history_id (V72)"

    APARTMENT_TRANSACTION {
        BIGINT id PK
        BIGINT apartment_id FK
        DATE deal_date
        NUMERIC_8_2 exclusive_area
        BIGINT price
        INT floor
        BOOLEAN is_canceled
        VARCHAR_200 dedup_key UK
        TIMESTAMPTZ collected_at
        VARCHAR_20 apt_seq "V38"
        VARCHAR_30 apt_dong "V38"
        DATE canceled_date "V38"
        VARCHAR_20 match_method "V38, NULL 허용"
        VARCHAR_20 matcher_version "V38"
        TIMESTAMPTZ updated_at "V38"
    }

    APARTMENT_INGEST_TASK {
        BIGINT id PK
        VARCHAR_12 run_key UK
        VARCHAR_5 lawd_code UK
        BIGINT job_execution_id "FK 없음"
        VARCHAR_10 status
        INT fetched_count
        INT inserted_count
        INT updated_count
        INT gap_count
        INT retry_count
        TIMESTAMPTZ started_at
        TIMESTAMPTZ finished_at
        VARCHAR_50 last_error_code
        VARCHAR_1000 last_error_message
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    TRANSACTION_INGEST_TASK {
        BIGINT id PK
        VARCHAR_12 run_key UK
        VARCHAR_5 lawd_code UK
        VARCHAR_6 deal_ym UK
        BIGINT job_execution_id "FK 없음"
        VARCHAR_10 status
        INT fetched_count
        INT matched_count
        INT inserted_count
        INT updated_count
        INT gap_count
        INT excluded_count "V71, fetched = matched + gap + excluded"
        INT page_count
        INT retry_count
        TIMESTAMPTZ started_at
        TIMESTAMPTZ finished_at
        VARCHAR_50 last_error_code
        VARCHAR_1000 last_error_message
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    INGEST_GAP {
        BIGINT id PK
        VARCHAR_20 data_type
        VARCHAR_30 task_type
        BIGINT task_id "다형 참조, FK 없음"
        VARCHAR_200 gap_key
        JSONB payload
        VARCHAR_50 reason_code
        VARCHAR_1000 reason_detail
        VARCHAR_20 matcher_version
        VARCHAR_10 status
        INT retry_count
        TIMESTAMPTZ created_at
        TIMESTAMPTZ last_seen_at
        TIMESTAMPTZ last_retried_at
        TIMESTAMPTZ resolved_at
        VARCHAR_30 resolved_by
        BIGINT exclusion_rule_id FK "V71, 제외 규칙으로 IGNORED"
    }

    TRANSACTION_SOURCE_RECORD {
        BIGINT id PK "V71"
        VARCHAR_64 content_hash UK "정규화 payload sha256"
        VARCHAR_200 dedup_key "NULL 허용"
        VARCHAR_200 gap_key
        VARCHAR_5 lawd_code
        VARCHAR_6 deal_ym
        JSONB payload "160 payload + jibun, buildYear"
        VARCHAR_12 first_seen_run_key
        VARCHAR_12 last_seen_run_key
        TIMESTAMPTZ first_seen_at
        TIMESTAMPTZ last_seen_at
        INT seen_count
    }

    TRANSACTION_LINK_REVIEW {
        BIGINT id PK "V72"
        VARCHAR_20 apt_seq "UK(apt_seq, apt_dong, apartment_id)"
        VARCHAR_30 apt_dong "빈 문자열이면 단지 전체 연결"
        BIGINT apartment_id "FK 없음(값 키)"
        VARCHAR_20 status "UNREVIEWED, CONFIRMED, ON_HOLD"
        VARCHAR_30 reviewed_by "ADMIN:{admin_account_id}, FK 없음"
        TIMESTAMPTZ reviewed_at
        VARCHAR_500 note
        VARCHAR_20 basis_matcher_version "확인 당시 근거"
        BIGINT basis_rule_id "확인 당시 적용 규칙"
        BIGINT basis_source_max_id "확인 당시 aptSeq 원문 최대 id"
    }

    TRANSACTION_RELINK_HISTORY {
        BIGINT id PK "V72"
        VARCHAR_30 operation "RULE_APPLY, RULE_UPDATE, RULE_RELEASE, REMATCH, NAME_PARTIAL_CONVERSION"
        VARCHAR_20 apt_seq "전환이면 NULL"
        VARCHAR_30 apt_dong
        JSONB scope
        JSONB target
        VARCHAR_500 reason
        VARCHAR_10 status "RUNNING, SUCCEEDED, PARTIAL, FAILED"
        JSONB counts
        BOOLEAN rule_changed
        BIGINT rule_id "FK 없음"
        BIGINT last_transaction_id "재시도 시작 위치"
        BOOLEAN transactions_done
        BOOLEAN recovery_done
        INT attempt_count
        VARCHAR_200 last_error
        VARCHAR_30 requested_by "ADMIN:{admin_account_id}"
        TIMESTAMPTZ started_at
        TIMESTAMPTZ finished_at
    }

    TRANSACTION_RELINK_ITEM {
        BIGINT id PK "V72"
        BIGINT history_id FK
        BIGINT transaction_id "FK 없음(삭제된 거래 추적)"
        VARCHAR_200 dedup_key
        BIGINT before_apartment_id "FK 없음"
        BIGINT after_apartment_id "DETACHED면 NULL"
        VARCHAR_20 result "RELINKED, DETACHED, UNCHANGED, SKIPPED_NO_SOURCE"
        VARCHAR_50 gap_reason_code
    }

    INGEST_EXCLUSION_RULE {
        BIGINT id PK "V71"
        VARCHAR_20 scope "TRANSACTION, COMPLEX"
        VARCHAR_200 gap_key "TRANSACTION만"
        VARCHAR_20 apt_seq "COMPLEX만"
        VARCHAR_30 apt_dong "COMPLEX만, 빈 문자열이면 단지 전체"
        VARCHAR_500 reason
        VARCHAR_30 created_by "ADMIN:{admin_account_id}, FK 없음"
        TIMESTAMPTZ created_at
        TIMESTAMPTZ deleted_at "소프트 삭제"
        VARCHAR_30 deleted_by
    }

    APARTMENT_MATCH_RULE {
        BIGINT id PK
        VARCHAR_20 apt_seq "살아 있는 규칙끼리 (apt_seq, apt_dong) 부분 UNIQUE"
        VARCHAR_30 apt_dong
        BIGINT apartment_id FK
        BIGINT created_by "admin_account.id, FK 없음, NULL 허용"
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
        TIMESTAMPTZ deleted_at "V40 소프트 삭제, NULL이면 살아 있는 규칙"
    }

    APARTMENT_KAPT_LINK_DECISION {
        VARCHAR_50 kapt_code PK "V69"
        VARCHAR_10 decision "CONVERTED, DISTINCT"
        BIGINT apartment_id FK "CONVERTED면 NOT NULL"
        BIGINT decided_by "admin_account.id, FK 없음, NULL 허용"
        TIMESTAMPTZ decided_at
        VARCHAR_500 note
    }

    APARTMENT_KAPT_ALIAS {
        VARCHAR_50 kapt_code PK "V70, MANUAL- 금지"
        BIGINT apartment_id FK "병합 대표 apartment.id"
        VARCHAR_10 role "PRIMARY(아파트당 1), ABSORBED"
        VARCHAR_200 name
        VARCHAR_300 address
        VARCHAR_20 legal_dong_code
        VARCHAR_50 dong_name
        INT household_count
        INT parking_space_count
        TIMESTAMPTZ created_at
        TIMESTAMPTZ updated_at
    }

    APARTMENT_MERGE_HISTORY {
        BIGINT id PK "V70"
        BIGINT representative_apartment_id "FK 없음"
        BIGINT_ARRAY absorbed_apartment_ids "1~5개, 지워진 id"
        JSONB absorbed_snapshot
        JSONB moved_counts
        JSONB deleted_counts
        BIGINT merged_by "admin_account.id, FK 없음, NULL 허용"
        TIMESTAMPTZ merged_at
    }

    APARTMENT_TRANSFER_HISTORY {
        BIGINT id PK "V73"
        BIGINT manual_apartment_id "지운 수동 단지, FK 없음"
        BIGINT target_apartment_id "FK 없음, manual과 다름"
        JSONB manual_snapshot
        JSONB rule_relinks
        BIGINT_ARRAY relink_history_ids "transaction_relink_history.id"
        JSONB moved_counts
        JSONB deleted_counts
        VARCHAR_500 reason
        BIGINT transferred_by "admin_account.id, FK 없음, NULL 허용"
        TIMESTAMPTZ transferred_at
    }

    APT_SEQ_GEOCODE {
        VARCHAR_20 apt_seq PK "V104, aptSeq"
        VARCHAR_25 status "GEOCODED NOT_FOUND NO_ADDRESS SKIPPED_NO_APARTMENT FAILED"
        VARCHAR_10 address_kind "JIBUN ROAD, GEOCODED일 때만"
        VARCHAR_10 legal_dong_code "대표 법정동, apartment FK 없음"
        VARCHAR_300 jibun_address
        VARCHAR_300 road_address
        DOUBLE longitude "GEOCODED일 때만"
        DOUBLE latitude "GEOCODED일 때만"
        VARCHAR_200 building_name "카카오 참고값"
        BIGINT source_max_id "transaction_source_record.id 최댓값, FK 없음"
        VARCHAR_50 error_code "FAILED일 때만"
        INT attempt_count
        TIMESTAMPTZ geocoded_at
    }

    APARTMENT {
        BIGINT id PK
        VARCHAR_50 complex_code UK "kaptCode 또는 MANUAL-{UUID v4}"
        VARCHAR_10 source "V69, KAPT(기본) 또는 MANUAL"
        VARCHAR_500 source_note "V69, NULL 허용"
        BIGINT created_by "V69, admin_account.id, FK 없음"
        BIGINT updated_by "V69, admin_account.id, FK 없음"
    }
```

`transaction_ingest_task.job_execution_id`·`apartment_ingest_task.job_execution_id`는
`batch_job_execution.job_execution_id`를 논리적으로 가리키지만 FK를 두지 않는다. Batch 메타는
보존 기간 후 정리할 수 있고 업무 원장은 계속 남아야 하기 때문이다.

`apartment_match_rule.created_by`는 규칙을 만든 관리자 `member.id`를 담지만 FK를 두지 않는다.
데모 리셋(`TRUNCATE member CASCADE`)에 규칙이 함께 지워지지 않도록 하기 위해서이며,
`ingest_gap.resolved_by`(`ADMIN:{member_id}` 문자열)와 같은 방식이다. 데모 리셋은 `member`를
`RESTART IDENTITY`로 비우므로, 리셋 후 보존된 `created_by`와 `resolved_by`의 `ADMIN:n`은 재시딩된
다른 회원을 가리킬 수 있다(데모 환경 한정, 이 값을 신뢰하지 않는다). 데모 리셋
(`DemoSeedResetService`)은 `apartment_ingest_task`, `transaction_ingest_task`, `ingest_gap`,
`apartment_match_rule`, `apartment_kapt_link_decision`(V69), `apartment_kapt_alias`·`apartment_merge_history`(V70),
`transaction_source_record`·`ingest_exclusion_rule`(V71), `transaction_link_review`·`transaction_relink_history`·`transaction_relink_item`(V72),
`apartment_transfer_history`(V73), `apt_seq_geocode`(V104)를 보존한다. `batch_*` 메타는 비워져도 시퀀스가 초기화되지 않아 보존하지 않는다.
`apartment.created_by`·`updated_by`, `apartment_kapt_link_decision.decided_by`(V69), `apartment_merge_history.merged_by`(V70),
`transaction_link_review.reviewed_by`·`transaction_relink_history.requested_by`(V72), `apartment_transfer_history.transferred_by`(V73)도
같은 이유로 member FK가 없다
(FK가 있으면 `TRUNCATE member CASCADE`가 `apartment`까지 비운다).

관리자 행위자 컬럼(2026-10-26 develop 병합 시 BE-071 반영): 관리자 아파트·실거래 API(`/api/v1/admin/apartment/**`)가 남기는
`apartment.created_by`·`updated_by`, `apartment_kapt_link_decision.decided_by`, `apartment_merge_history.merged_by`,
`apartment_transfer_history.transferred_by`, `apartment_match_rule.created_by`와 `ADMIN:{id}` 문자열(`ingest_gap.resolved_by`,
`ingest_exclusion_rule.created_by`·`deleted_by`, `transaction_link_review.reviewed_by`, `transaction_relink_history.requested_by`)의 id는
앱 회원 `member.id`가 아니라 관리자 계정 `admin_account.id`다. 컬럼 형식·CHECK는 그대로이고 FK도 두지 않는다(BE-071 V55의
`*_by_admin_id` FK 컬럼 방식과 다르다). V38·V69~V73의 컬럼 COMMENT에 남은 `member.id`·`ADMIN:{member_id}` 표기는 적용된 마이그레이션을
고치지 않는 원칙에 따라 그대로 둔다. 가드 적용 전(로컬·테스트에서만 켜졌던 임시 공개 시기)에 쌓인 값은 회원 id이거나 NULL·`ADMIN:0`일 수 있다.

### V38 제약 조건과 인덱스

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `apartment_transaction` | CHECK | `ck_apartment_transaction_match_method` | `match_method IS NULL OR IN (MANUAL_RULE, ROAD_ADDRESS, NAME, NAME_PARTIAL)` |
| `apartment_transaction` | INDEX | `idx_apartment_transaction_apt_seq` | `(apt_seq)` |
| `apartment_ingest_task` | UNIQUE | `uk_apartment_ingest_task_run_lawd` | `(run_key, lawd_code)` |
| `apartment_ingest_task` | CHECK | `ck_apartment_ingest_task_run_key` | `run_key ~ '^[0-9]{8}_[0-9]{3}$'` |
| `apartment_ingest_task` | CHECK | `ck_apartment_ingest_task_lawd_code` | `lawd_code ~ '^[0-9]{5}$'` |
| `apartment_ingest_task` | CHECK | `ck_apartment_ingest_task_status` | `status IN (PENDING, RUNNING, DONE, FAILED)` |
| `apartment_ingest_task` | CHECK | `ck_apartment_ingest_task_counts` | 모든 카운터 `>= 0` |
| `transaction_ingest_task` | UNIQUE | `uk_transaction_ingest_task_run_lawd_ym` | `(run_key, lawd_code, deal_ym)` |
| `transaction_ingest_task` | CHECK | `ck_transaction_ingest_task_run_key` | `run_key ~ '^[0-9]{8}_[0-9]{3}$'` |
| `transaction_ingest_task` | CHECK | `ck_transaction_ingest_task_lawd_code` | `lawd_code ~ '^[0-9]{5}$'` |
| `transaction_ingest_task` | CHECK | `ck_transaction_ingest_task_deal_ym` | `deal_ym ~ '^[0-9]{4}(0[1-9]\|1[0-2])$'` |
| `transaction_ingest_task` | CHECK | `ck_transaction_ingest_task_status` | `status IN (PENDING, RUNNING, DONE, FAILED)` |
| `transaction_ingest_task` | CHECK | `ck_transaction_ingest_task_counts` | 모든 카운터 `>= 0` |
| `transaction_ingest_task` | INDEX | `idx_transaction_ingest_task_last_success` | `(lawd_code, deal_ym, status, finished_at DESC)` |
| `ingest_gap` | CHECK | `ck_ingest_gap_data_type` | `data_type IN (APARTMENT, TRANSACTION)` |
| `ingest_gap` | CHECK | `ck_ingest_gap_task_type` | `task_type IS NULL OR IN (APARTMENT_INGEST, TRANSACTION_INGEST, GAP_REPROCESS)` |
| `ingest_gap` | CHECK | `ck_ingest_gap_status` | `status IN (PENDING, RESOLVED, IGNORED)` |
| `ingest_gap` | CHECK | `ck_ingest_gap_resolved_by` | `resolved_by ~ '^(BATCH\|ADMIN:[0-9]+)$'` |
| `ingest_gap` | CHECK | `ck_ingest_gap_resolution` | `PENDING`이면 `resolved_at`·`resolved_by` NULL, 아니면 둘 다 NOT NULL |
| `ingest_gap` | UNIQUE INDEX | `uq_ingest_gap_pending` | `(data_type, gap_key) WHERE status = 'PENDING'` |
| `ingest_gap` | INDEX | `idx_ingest_gap_status_type_reason` | `(status, data_type, reason_code)` |
| `apartment_match_rule` | UNIQUE | `uk_apartment_match_rule_apt_seq_dong` | `(apt_seq, apt_dong)`. **V40에서 제거**(아래 부분 UNIQUE 인덱스로 대체) |
| `apartment_match_rule` | FK | `fk_apartment_match_rule_apartment` | `apartment_id -> apartment.id` |

### V40 수동 매칭 규칙 소프트 삭제

`V40__add_apartment_match_rule_soft_delete.sql`(2026-10-21 사용자 결정 D2). 관리자가 지운 규칙은 행을 남기고
`deleted_at`만 채운다. 매처는 살아 있는 규칙(`deleted_at IS NULL`)만 수동 매칭에 쓰고, 지운 규칙은 "그 aptSeq(+동)
거래를 그 아파트에 자동 매칭하지 않는다"는 표시로 쓴다([BATCH_INGEST.md](BATCH_INGEST.md) 9.2·9.7).

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `apartment_match_rule` | 컬럼 | `deleted_at` | `TIMESTAMPTZ` NULL 허용. 규칙 삭제 시각 |
| `apartment_match_rule` | UNIQUE INDEX | `uq_apartment_match_rule_active_apt_seq_dong` | `(apt_seq, apt_dong) WHERE deleted_at IS NULL`. 같은 키의 삭제된 규칙은 여러 개 쌓일 수 있다 |
| `apartment_match_rule` | UNIQUE 제거 | `uk_apartment_match_rule_apt_seq_dong` | V38 제약을 내렸다 |

기존 행은 모두 살아 있는 규칙으로 남는다(V38 UNIQUE를 지켜 온 데이터라 새 인덱스와 충돌하지 않는다).

### V69 아파트 수동 등록·K-apt 연결 결정

`V69__add_apartment_manual_registration.sql`(S15P31F104-223, ADMIN-BE-001). K-apt에 없는 단지를 관리자가 `apartment`에 직접
등록하고(`source = MANUAL`, `complex_code = MANUAL-{UUID v4}`), 아파트 동기화가 수동 단지와 같아 보여 보류한 K-apt 단지에 대한
관리자 결정을 남긴다. API는 [API.md](API.md) "관리자 아파트 기준정보 API", 동기화 규칙은 [BATCH_INGEST.md](BATCH_INGEST.md) 8.9.

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `apartment` | 컬럼 | `source` | `VARCHAR(10) NOT NULL DEFAULT 'KAPT'`. 기존 행은 모두 `KAPT` |
| `apartment` | 컬럼 | `source_note` | `VARCHAR(500)` NULL 허용. 수동 등록 근거·출처 |
| `apartment` | 컬럼 | `created_by`·`updated_by` | `BIGINT` NULL 허용. 관리자 계정 `admin_account.id`(BE-071), FK 없음. K-apt 단지는 NULL |
| `apartment` | CHECK | `ck_apartment_source` | `source IN (KAPT, MANUAL)` |
| `apartment` | CHECK | `ck_apartment_source_complex_code` | `(source = 'MANUAL') = (complex_code LIKE 'MANUAL-%')`. 수동 단지만 `MANUAL-` 접두사를 쓴다 |
| `apartment` | INDEX | `idx_apartment_district_source` | `(district_code, source)`. 같은 시군구 수동 단지 조회 |
| `apartment_kapt_link_decision` | PK | — | `kapt_code`. kaptCode당 1행, 마지막 결정으로 덮는다 |
| `apartment_kapt_link_decision` | CHECK | `ck_apartment_kapt_link_decision_decision` | `decision IN (CONVERTED, DISTINCT)` |
| `apartment_kapt_link_decision` | CHECK | `ck_apartment_kapt_link_decision_converted` | `decision <> 'CONVERTED' OR apartment_id IS NOT NULL` |
| `apartment_kapt_link_decision` | CHECK | `ck_apartment_kapt_link_decision_kapt_code` | `kapt_code NOT LIKE 'MANUAL-%'` |
| `apartment_kapt_link_decision` | FK | `fk_apartment_kapt_link_decision_apartment` | `apartment_id -> apartment.id` |

- `CONVERTED`: 수동 단지(`apartment_id`)의 `complex_code`를 kaptCode로, `source`를 `KAPT`로 바꿨다. `apartment.id`는 그대로라
  찜·스터디·리포트·실거래 등 참조를 옮기지 않는다. `DISTINCT`: 별개 단지로 확정했다(`apartment_id` NULL). 다음 동기화가 새 행으로 저장한다.
- `Apartment` JPA 엔티티는 V69 컬럼을 매핑하지 않는다(H2 스키마로 엔티티를 쓰는 테스트 보호). 관리자 API·동기화는 JDBC로 읽고 쓰며,
  JPA로 넣는 행은 DB 기본값으로 `source = 'KAPT'`가 된다.
- 적용 시 기존 데이터: 행을 바꾸지 않는다. 기존 `complex_code`에 `MANUAL-`로 시작하는 값이 있으면 CHECK 추가가 실패한다
  (적용 전 `SELECT count(*) FROM apartment WHERE complex_code LIKE 'MANUAL-%'`가 0이어야 한다).

### V70 분할 단지 병합

`V70__add_apartment_merge.sql`(S15P31F104-238, ADMIN-BE-004). K-apt가 단지코드 여러 개로 나눠 등록한 한 단지를 관리자가 아파트 1개로
병합한다. 흡수 아파트를 가리키는 모든 행을 대표 `apartment.id`로 옮기고 흡수 행을 지우며, 단지코드는 별칭으로 남긴다. API는
[API.md](API.md) "분할 단지 병합", 동기화·매칭 규칙은 [BATCH_INGEST.md](BATCH_INGEST.md) 8.10.

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `apartment_kapt_alias` | PK | — | `kapt_code`. 단지코드당 1행(한 단지코드는 한 아파트에만 묶인다) |
| `apartment_kapt_alias` | CHECK | `ck_apartment_kapt_alias_role` | `role IN (PRIMARY, ABSORBED)` |
| `apartment_kapt_alias` | CHECK | `ck_apartment_kapt_alias_kapt_code` | `kapt_code NOT LIKE 'MANUAL-%'`(수동 단지는 별칭을 만들지 않는다) |
| `apartment_kapt_alias` | CHECK | `ck_apartment_kapt_alias_counts` | `household_count`·`parking_space_count`는 NULL 또는 0 이상 |
| `apartment_kapt_alias` | FK | `fk_apartment_kapt_alias_apartment` | `apartment_id -> apartment.id` |
| `apartment_kapt_alias` | UNIQUE INDEX | `uq_apartment_kapt_alias_primary` | `(apartment_id) WHERE role = 'PRIMARY'`. 아파트당 PRIMARY 1개 |
| `apartment_kapt_alias` | INDEX | `idx_apartment_kapt_alias_apartment` | `(apartment_id)` |
| `apartment_merge_history` | PK | — | `id BIGSERIAL` |
| `apartment_merge_history` | CHECK | `ck_apartment_merge_history_absorbed` | `cardinality(absorbed_apartment_ids) BETWEEN 1 AND 5` |
| `apartment_merge_history` | INDEX | `idx_apartment_merge_history_representative` | `(representative_apartment_id, merged_at DESC)` |

- `apartment_kapt_alias`: 병합된 아파트의 K-apt 단지코드별 마지막 K-apt 값(`name`, `address`, `legal_dong_code`, `dong_name`,
  `household_count`, `parking_space_count`). `PRIMARY`는 대표 자신의 `complex_code`, `ABSORBED`는 흡수한 단지코드(그 `apartment` 행은
  지워졌다). 대표 `apartment.household_count`·`parking_space_count`는 이 표의 합계(값이 있는 행만, 모두 NULL이면 NULL)다.
  `dong_name`은 매처·중복 확인의 단지명 키가 동 이름 접두사를 떼는 데 쓴다(스펙 목록 밖 컬럼, 238 changes 참고).
  아파트 동기화는 이 표에 있는 단지코드를 `apartment`에 INSERT하지 않는다.
- `apartment_merge_history`: 대표 id, 흡수 id 배열, 흡수 아파트 직전 값 스냅샷(JSON 배열: `id`, `complexCode`, `source`, `name`,
  `address`, `latitude`, `longitude`, `householdCount`, `parkingSpaceCount`), 테이블별 이전·삭제 행 수, 병합자, 시각. 옮긴 행 id는
  남기지 않는다(되돌리기 없음). `representative_apartment_id`는 FK가 없다(대표가 나중에 다른 병합에 흡수돼 지워져도 이력은 남는다).
- 병합 참조 이전 대상은 스키마의 `REFERENCES apartment` 전수와 같아야 한다(`ApartmentReferenceCoveragePostgresTest`). `apartment`를
  참조하는 테이블을 새로 만들면 그 테스트가 실패하므로 `ApartmentReferenceMover`에 이전 규칙을 함께 추가한다.
- 적용 시 기존 데이터: 새 테이블만 만들고 기존 행은 바꾸지 않는다.

### V71 실거래 원문·결손 제외 규칙

`V71__add_transaction_source_and_exclusion.sql`(S15P31F104-207, ADMIN-BE-002). 실거래 Job이 받은 원문을 내용이 다를 때만 새 행으로
보관하고, 관리자가 연결하지 않기로 한 실거래를 거래·단지(동) 단위로 수집·재처리에서 뺀다. API는 [API.md](API.md) "관리자 실거래 미매칭
연결 API", 배치 규칙은 [BATCH_INGEST.md](BATCH_INGEST.md) 15절.

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `transaction_source_record` | UNIQUE | `uk_transaction_source_record_content_hash` | `(content_hash)`. 같은 내용은 1행, 다시 오면 `last_seen_*`·`seen_count`만 갱신 |
| `transaction_source_record` | CHECK | `ck_transaction_source_record_content_hash` | `content_hash ~ '^[0-9a-f]{64}$'` |
| `transaction_source_record` | CHECK | `ck_transaction_source_record_seen_count` | `seen_count >= 1` |
| `transaction_source_record` | INDEX | `idx_transaction_source_record_dedup_key` | `(dedup_key)` |
| `transaction_source_record` | INDEX | `idx_transaction_source_record_gap_key` | `(gap_key)` |
| `transaction_source_record` | INDEX | `idx_transaction_source_record_lawd_deal_ym` | `(lawd_code, deal_ym)` |
| `ingest_exclusion_rule` | CHECK | `ck_ingest_exclusion_rule_scope` | `scope IN (TRANSACTION, COMPLEX)` |
| `ingest_exclusion_rule` | CHECK | `ck_ingest_exclusion_rule_target` | `TRANSACTION`이면 `gap_key`만, `COMPLEX`면 `apt_seq`·`apt_dong`만 NOT NULL |
| `ingest_exclusion_rule` | CHECK | `ck_ingest_exclusion_rule_reason` | `char_length(btrim(reason))` 1~500 |
| `ingest_exclusion_rule` | CHECK | `ck_ingest_exclusion_rule_actor` | `created_by`·`deleted_by`는 `^ADMIN:[0-9]+$`(`deleted_by`는 NULL 허용) |
| `ingest_exclusion_rule` | CHECK | `ck_ingest_exclusion_rule_deletion` | `(deleted_at IS NULL) = (deleted_by IS NULL)` |
| `ingest_exclusion_rule` | UNIQUE INDEX | `uq_ingest_exclusion_rule_active_transaction` | `(gap_key) WHERE scope = 'TRANSACTION' AND deleted_at IS NULL` |
| `ingest_exclusion_rule` | UNIQUE INDEX | `uq_ingest_exclusion_rule_active_complex` | `(apt_seq, apt_dong) WHERE scope = 'COMPLEX' AND deleted_at IS NULL` |
| `transaction_ingest_task` | 컬럼 | `excluded_count` | `INT NOT NULL DEFAULT 0`. 기존 행 0 |
| `transaction_ingest_task` | CHECK | `ck_transaction_ingest_task_excluded_count` | `excluded_count >= 0` |
| `ingest_gap` | 컬럼 | `exclusion_rule_id` | `BIGINT` NULL 허용 |
| `ingest_gap` | FK | `fk_ingest_gap_exclusion_rule` | `exclusion_rule_id -> ingest_exclusion_rule.id`(규칙은 소프트 삭제만 해 FK가 끊기지 않는다) |
| `ingest_gap` | INDEX | `idx_ingest_gap_exclusion_rule` | `(exclusion_rule_id) WHERE exclusion_rule_id IS NOT NULL`. 해제 시 되돌릴 결손 조회 |

- `transaction_source_record`: 원문 payload(160 결손 payload 필드 + `jibun`, `buildYear`, 서비스 키 없음), 연결 키(`dedup_key` 원문으로 계산,
  계산 불가면 NULL / `gap_key` / `lawd_code` / `deal_ym`), 처음·마지막 관측 runKey·시각, 받은 횟수. FK가 없다(거래·결손과 키로만 연결,
  거래가 지워져도 원문은 남는다). 이 마이그레이션 전에 저장된 거래는 원문이 없다.
- `ingest_exclusion_rule.created_by`·`deleted_by`는 `ingest_gap.resolved_by`와 같은 `ADMIN:{id}` 문자열(BE-071 관리자 계정 id)이며
  FK가 없다(데모 리셋 보존).
- 원장 불변식이 `fetched = matched + gap + excluded`로 바뀐다(정합성 점검 I1). 점검 SQL에 I10·I11(살아 있는 제외 규칙 범위에 PENDING 결손·저장
  거래 없음)과 정보 쿼리 INFO1(원문 없는 저장 거래 수)을 더했다.
- 적용 시 기존 데이터: 새 테이블·컬럼만 추가한다(`excluded_count` 기본 0, `exclusion_rule_id` NULL). 기존 행은 바꾸지 않는다.

### V72 기존 매칭 검수·재연결

`V72__add_transaction_link_review_and_relink.sql`(S15P31F104-226, ADMIN-BE-003). 저장 거래를 연결 단위로 검수하고, 잘못 붙은 aptSeq(+동)·기간의
저장 거래를 다시 연결한 이력을 남긴다. API는 [API.md](API.md) "관리자 기존 매칭 검수·재연결 API", 엔진·매처 정책은 [BATCH_INGEST.md](BATCH_INGEST.md) 16절.

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `transaction_link_review` | UNIQUE | `uk_transaction_link_review_link` | `(apt_seq, apt_dong, apartment_id)`. 연결당 1행 |
| `transaction_link_review` | CHECK | `ck_transaction_link_review_status` | `status IN (UNREVIEWED, CONFIRMED, ON_HOLD)`. `STALE`은 저장하지 않고 조회 때 근거 비교로 표시 |
| `transaction_link_review` | CHECK | `ck_transaction_link_review_reviewed_by` | `reviewed_by ~ '^ADMIN:[0-9]+$'` |
| `transaction_relink_history` | CHECK | `ck_transaction_relink_history_operation` | `operation IN (RULE_APPLY, RULE_UPDATE, RULE_RELEASE, REMATCH, NAME_PARTIAL_CONVERSION)` |
| `transaction_relink_history` | CHECK | `ck_transaction_relink_history_status` | `status IN (RUNNING, SUCCEEDED, PARTIAL, FAILED)` |
| `transaction_relink_history` | CHECK | `ck_transaction_relink_history_scope` | 전환이면 `apt_seq`·`apt_dong` NULL, 그 밖은 NOT NULL |
| `transaction_relink_history` | CHECK | `ck_transaction_relink_history_reason` | `char_length(btrim(reason))` 1~500 |
| `transaction_relink_history` | CHECK | `ck_transaction_relink_history_requested_by` | `requested_by ~ '^ADMIN:[0-9]+$'` |
| `transaction_relink_history` | CHECK | `ck_transaction_relink_history_progress` | `last_transaction_id >= 0 AND attempt_count >= 1` |
| `transaction_relink_history` | CHECK | `ck_transaction_relink_history_finished` | `(status = 'RUNNING') = (finished_at IS NULL)` |
| `transaction_relink_history` | CHECK | `ck_transaction_relink_history_succeeded` | `SUCCEEDED`면 `transactions_done AND recovery_done`, 규칙 작업이면 `rule_changed`도(규칙만 바뀌고 거래 갱신이 안 끝난 성공 금지) |
| `transaction_relink_history` | INDEX | `idx_transaction_relink_history_apt_seq` | `(apt_seq, id DESC)` |
| `transaction_relink_history` | INDEX | `idx_transaction_relink_history_status` | `(status, id DESC)` |
| `transaction_relink_item` | FK | `fk_transaction_relink_item_history` | `history_id -> transaction_relink_history.id` |
| `transaction_relink_item` | CHECK | `ck_transaction_relink_item_result` | `result IN (RELINKED, DETACHED, UNCHANGED, SKIPPED_NO_SOURCE)` |
| `transaction_relink_item` | CHECK | `ck_transaction_relink_item_detached` | `DETACHED` ⇔ `after_apartment_id IS NULL` ⇔ `gap_reason_code IS NOT NULL` |
| `transaction_relink_item` | INDEX | `idx_transaction_relink_item_history` | `(history_id, id)` |
| `transaction_relink_item` | INDEX | `idx_transaction_relink_item_dedup_key` | `(dedup_key)`. 떼어낸 거래의 결손·원문 추적 |
| `transaction_source_record` | INDEX | `idx_transaction_source_record_apt_seq` | `((payload ->> 'aptSeq'), id)`. 검수 STALE 판정의 aptSeq 원문 최대 id |

- 검수·이력의 `apartment_id`(검수 `apartment_id`, 항목 `before_apartment_id`·`after_apartment_id`)와 이력 `rule_id`, 항목 `transaction_id`에는 FK를 두지
  않는다. 병합(V70)으로 흡수된 아파트가 지워지거나 재연결로 거래 행이 삭제돼도 이력이 남아야 하기 때문이다. 병합은 이 값을 옮기지 않는다: 흡수
  아파트의 검수 행은 현재 연결과 맞지 않아 목록에 보이지 않고 대표 아파트 연결은 미검수로 다시 검수한다(참조 전수 테스트의 FK 없는 `*apartment_id*`
  허용 목록에 추가).
- 처리자(`reviewed_by`, `requested_by`)는 `ingest_gap.resolved_by`와 같은 `ADMIN:{id}` 문자열(BE-071 관리자 계정 id)이며 FK가 없다(데모 리셋 보존).
- 정합성 점검 SQL에 I12(`match_method = 'NAME_PARTIAL'` 저장 거래 0건)를 더했다. 배포 시 전환(BATCH_INGEST 16.6) 전에는 위반으로 나온다.
- 적용 시 기존 데이터: 새 테이블·인덱스만 추가한다. 기존 행은 바꾸지 않는다(이미 저장된 `NAME_PARTIAL` 거래는 운영 절차인 전환 API로 옮긴다).

### V73 수동 단지 삭제·이관 이력

`V73__add_apartment_transfer_history.sql`(S15P31F104-223 검토 반영, 2026-10-26 결정 D1). 수동 단지(`source = 'MANUAL'`)를 같은 시군구의
다른 아파트로 이관하고 지울 때 1행을 남긴다. 이관은 수동 단지 저장 거래의 `(apt_seq, apt_dong)`마다 수동 규칙을 대상으로 저장·수정하고
226 재연결(전체 기간)로 옮긴 뒤(재연결 상세는 `transaction_relink_history`), 실거래 외 참조를 238 병합과 같은 규칙으로 옮기고 수동 단지 행을
지운다. 병합(238)은 수동 단지를 흡수하지 않는다. API는 [API.md](API.md) "수동 단지 삭제·이관".

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `apartment_transfer_history` | PK | — | `id BIGSERIAL` |
| `apartment_transfer_history` | CHECK | `ck_apartment_transfer_history_target` | `manual_apartment_id <> target_apartment_id` |
| `apartment_transfer_history` | CHECK | `ck_apartment_transfer_history_reason` | `char_length(btrim(reason)) BETWEEN 1 AND 500` |
| `apartment_transfer_history` | INDEX | `idx_apartment_transfer_history_manual` | `(manual_apartment_id)` |
| `apartment_transfer_history` | INDEX | `idx_apartment_transfer_history_target` | `(target_apartment_id, transferred_at DESC)` |

- `manual_snapshot`: 삭제 직전 수동 단지 값(`id`, `complexCode`, `name`, `address`, `legalDongCode`, `dongName`, `latitude`, `longitude`,
  `householdCount`, `parkingSpaceCount`)와 `discardedMatchRules`(이관에서 대상으로 옮기지 않고 지운 "지운 수동 매칭 규칙" 행 배열:
  `id`, `aptSeq`, `aptDong`, `deletedAt`, round1 N1. 스키마 변경 없이 JSON 키만 추가). `rule_relinks`: 규칙·재연결 단계 배열(`aptSeq`,
  `aptDong`, `operation`, `ruleId`, `relinkHistoryId`, `status`). `moved_counts`·`deleted_counts`: 병합과 같은 테이블별 이전·삭제 수.
  `deleted_counts`에는 지운 규칙 수 `apartment_match_rule`이 더해진다(V73 컬럼 주석의 `apartment_favorite`·`apartment_image` 외).
- `manual_apartment_id`·`target_apartment_id`에는 FK를 두지 않는다. 수동 단지는 이관과 함께 지워지고, 대상도 나중에 병합으로 지워질 수
  있어 이력이 남아야 한다(참조 전수 테스트의 FK 없는 `*apartment_id*` 허용 목록에 추가). `transferred_by`도 데모 리셋 때문에 FK가 없다.
- 재연결이 끝나지 않아(`PARTIAL`·`FAILED`) 수동 단지를 지우지 않았으면 이 표에는 행이 없다(재연결 이력만 남는다).
- 정합성 점검 I9처럼 사라진 아파트 id를 빼고 비교하는 절차는 병합 이력(`absorbed_apartment_ids`)과 함께 이 표의 `manual_apartment_id`도
  뺀다.
- 적용 시 기존 데이터: 새 테이블만 만들고 기존 행은 바꾸지 않는다.

### V104 미매칭 묶음 거리 추천 좌표 캐시

`V104__create_apt_seq_geocode.sql`(spec-geo-candidate-recommend, 2026-11-05 승인, Jira 없음). 미매칭 실거래 aptSeq 묶음마다 원문에서 고른
대표 주소(최빈 지번, 없거나 못 찾으면 최빈 도로명)와 그 주소의 카카오 결과(좌표·주소·건물명)를 1행 둔다. 후보 단지·근거는 저장하지 않고 조회 때
현재 `apartment`·`apartment_transaction`·`apartment_match_rule`·`ingest_gap`에서 계산한다(단지 좌표·병합·규칙이 바뀌어도 캐시를 지우지 않는다).
규칙은 [BATCH_INGEST.md](BATCH_INGEST.md) 17절, API는 [API.md](API.md) "미매칭 묶음 거리 추천 조회".

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `apt_seq_geocode` | PK | — | `apt_seq VARCHAR(20)` |
| `apt_seq_geocode` | CHECK | `ck_apt_seq_geocode_status` | `status IN ('GEOCODED', 'NOT_FOUND', 'NO_ADDRESS', 'SKIPPED_NO_APARTMENT', 'FAILED')` |
| `apt_seq_geocode` | CHECK | `ck_apt_seq_geocode_address_kind` | `address_kind IS NULL OR address_kind IN ('JIBUN', 'ROAD')` |
| `apt_seq_geocode` | CHECK | `ck_apt_seq_geocode_coordinate` | `(status = 'GEOCODED') = (longitude IS NOT NULL AND latitude IS NOT NULL AND address_kind IS NOT NULL)` |
| `apt_seq_geocode` | CHECK | `ck_apt_seq_geocode_attempt_count` | `attempt_count >= 1` |

- 컬럼: `status`, `address_kind`, `legal_dong_code`·`legal_dong_name`(대표 법정동), `jibun_address`·`jibun_count`·`road_address`·`road_count`
  (카카오에 보낸 대표 주소 문자열과 원문 건수), `address_total`(계산에 쓴 원문 건수, 기본 0), `longitude`·`latitude`, `kakao_address`,
  `building_name`(참고용), `source_max_id`(계산 때 그 aptSeq `transaction_source_record.id` 최댓값, 원문 없이 결손 payload로 계산했으면 NULL),
  `error_code`(`FAILED`일 때만 `KAKAO_HTTP_{status}`·`KAKAO_IO`, 메시지·URL 없음), `attempt_count`(기본 1), `geocoded_at`(기본 `now()`).
- FK·추가 인덱스 없음(PK 조회, 백필은 PENDING 결손 aptSeq와 조인). 행 수 상한 ≈ aptSeq 수(수천~수만). `apartment` FK가 없어 병합·이관과
  무관하고, 데모 리셋(`DemoSeedResetService`)이 보존한다.
- 적용 시 기존 데이터: 새 테이블만 만들고 기존 행은 바꾸지 않는다. 운영은 배포 뒤 내부 백필 API로 채운다(BATCH_INGEST 17.6).

### V38 적용 시 기존 데이터

- `apartment`는 변경하지 않는다. `apartment.id`를 참조하는 데이터도 그대로다.
- 기존 `apartment_transaction` 행은 유지되고 새 컬럼은 NULL, `updated_at`은 V38 적용 시각이다.
- 기존 행은 `aptDong`이 없어 새 `dedup_key`를 계산할 수 없으므로, 배포 후
  [BATCH_INGEST.md](BATCH_INGEST.md) 7절의 정리·전체 재적재 절차를 따른다. 정리 전에는 `TransactionSyncJob`을
  실행하지 않는다.
- 옛 `dataload-tx` 프로필 적재기는 163에서 제거됐다. 163 이전 버전을 V38 이후 DB에 띄워 그 프로필로 실행하면 안 된다
  (재적재 완료 후에도 금지). 옛 키(`sggCd|umdCd|aptSeq|날짜|면적|층|가격`)를 만들어 새 `dedup_key`와 겹치지 않으므로
  같은 거래가 중복 INSERT된다.

## AI 실행 이력 (ADMIN-002 A0)

`V47__create_ai_execution_history.sql`(S15P31F104-208). 체크리스트 생성과 리포트 생성의 실행 사실을
Run(업무 요청 1건) / Attempt(실제 처리 시도) / Event(단계·폴백·중복·결과)로 남긴다. 관리자 API·화면은 이후 단계
(BE-071·FE-035 이후)에서 이 테이블을 읽는다.

- 코드·숫자만 저장한다. 프롬프트·생성 본문·처리 토큰과 그 해시·예외 메시지·이메일/닉네임은 저장하지 않는다.
- 도메인 테이블(report, checklist, member 등)에 FK를 두지 않는다. 이력이 업무 데이터의 삭제·파기를 막지 않게 하기 위해서다.
  `member_id`는 회원 ID 숫자만 담는다. 탈퇴 파기 후에는 익명화된 회원 행을 가리킨다.
- 보존기간은 1년이다(2026-11-02 결정, S15P31F104-208). 기간이 지난 행을 지우는 정리 작업은 아직 없다(Deferred). 정본은 [DATA_RETENTION_INVENTORY.md](privacy/DATA_RETENTION_INVENTORY.md).
- 체크리스트의 `client_attempt_id`와 `run_key`에는 클라이언트가 보낸 생성 시도 ID(`X-Checklist-Generation-Attempt-Id`, 최대 64자)가
  그대로 들어간다. `checklist_generation_progress.attempt_id`와 같은 값이다. 관리자 API로 내보낼 때는 `run_key`를 응답에서 뺀다.

| 테이블 | 핵심 컬럼 | 설명 |
| --- | --- | --- |
| `ai_execution_run` | `run_key` UNIQUE, `feature_type`(CHECKLIST/REPORT), `trigger_type`(USER_REQUEST/USER_RETRY/UNKNOWN), `status`(PENDING/IN_PROGRESS/SUCCEEDED/FAILED), `reuse_type`, `ai_called`, `result_adopted`, `fallback_tier`, `first_reason_code`, `final_reason_code`, `attempt_count` | 체크리스트는 `CHECKLIST:{session}:{member}:{attemptId}`, 리포트는 `REPORT:{reportId}:{순번}`. UNKNOWN은 요청 기록이 실패해 처리권 획득 기록이 Run을 연 경우다 |
| `ai_execution_attempt` | `(run_id, attempt_no)` UNIQUE, `attempt_kind`(FIRST/RETRY/LEASE_RECLAIM), `status`, `failed_stage`, `error_code`, `retryable` | 모델·프롬프트·배포 버전과 토큰·비용 컬럼은 FastAPI 계약 이후 채운다(현재 NULL) |
| `ai_execution_event` | `dedup_key` UNIQUE, `event_type`, `stage`, `reason_code`, `fallback_tier`, `ai_called`, `detail_json` | 같은 사실을 두 번 기록하지 않는다. 시도가 없는 중복 요청의 Event는 `attempt_no`가 NULL이고 요청별 deliveryId로 구분한다 |

### 기록 방식

- 리포트: 요청(세션 종료·재시도의 BEFORE_COMMIT)·획득·진행·완료·실패 기록이 리포트 업무 트랜잭션 안에서 JDBC savepoint 뒤에 실행된다.
  업무와 함께 커밋·롤백되고, 기록 SQL이 실패하면 savepoint까지만 되돌려 업무는 계속된다.
- 체크리스트: 생성 요청에 업무 트랜잭션이 없어 시작·종료를 각각 짧은 별도 트랜잭션으로 기록한다. 종료 기록은 Attempt·Run·Event를 한 트랜잭션에 넣는다.
- Run 결과는 그 Run의 현재 Attempt만 바꾼다(`attempt_count`·`IN_PROGRESS` 조건 갱신). 늦게 끝난 이전 시도는 `STALE_ATTEMPT_*` Event만 남긴다.
- 기록 실패는 사용자 응답을 바꾸지 않고 `AI execution history unavailable. code=<단계>_FAILED` 경고 로그만 남긴다.

### 제약 조건과 인덱스

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `ai_execution_run` | UNIQUE | `uq_ai_execution_run_run_key` | `(run_key)` |
| `ai_execution_run` | CHECK | `ck_ai_execution_run_feature_type` | `feature_type IN (CHECKLIST, REPORT)` |
| `ai_execution_run` | CHECK | `ck_ai_execution_run_trigger_type` | `trigger_type IN (USER_REQUEST, USER_RETRY, UNKNOWN)` |
| `ai_execution_run` | CHECK | `ck_ai_execution_run_status` | `status IN (PENDING, IN_PROGRESS, SUCCEEDED, FAILED)` |
| `ai_execution_run` | CHECK | `ck_ai_execution_run_fallback_tier` | `fallback_tier IN (NONE, CATALOG, HARDCODED, DETERMINISTIC)` |
| `ai_execution_run` | CHECK | `ck_ai_execution_run_attempt_count` | `attempt_count >= 0` |
| `ai_execution_run` | UNIQUE INDEX | `uq_ai_execution_open_report` | `(report_id) WHERE feature_type = 'REPORT' AND status IN (PENDING, IN_PROGRESS)` — 리포트당 열린 Run 1개 |
| `ai_execution_run` | INDEX | `idx_ai_execution_run_feature_requested`, `idx_ai_execution_run_status_requested` | `(feature_type, requested_at DESC)`, `(status, requested_at DESC)` |
| `ai_execution_run` | INDEX | `idx_ai_execution_run_report`, `idx_ai_execution_run_session_member` | `(report_id)`, `(field_session_id, member_id)` |
| `ai_execution_attempt` | FK | `fk_ai_execution_attempt_run` | `run_id -> ai_execution_run.id` |
| `ai_execution_attempt` | UNIQUE | `uq_ai_execution_attempt` | `(run_id, attempt_no)` |
| `ai_execution_attempt` | CHECK | `ck_ai_execution_attempt_attempt_no` | `attempt_no >= 1` |
| `ai_execution_attempt` | CHECK | `ck_ai_execution_attempt_attempt_kind` | `attempt_kind IN (FIRST, RETRY, LEASE_RECLAIM)` |
| `ai_execution_attempt` | CHECK | `ck_ai_execution_attempt_status` | `status IN (IN_PROGRESS, SUCCEEDED, FAILED)` |
| `ai_execution_event` | FK | `fk_ai_execution_event_run` | `run_id -> ai_execution_run.id` |
| `ai_execution_event` | UNIQUE | `uq_ai_execution_event_dedup_key` | `(dedup_key)` |
| `ai_execution_event` | INDEX | `idx_ai_execution_event_run_occurred` | `(run_id, occurred_at, id)` |

### 정합성 점검

`backend/src/main/resources/db/ops/ai_execution_consistency_check.sql`(읽기 전용, Flyway 경로 밖). 모든 쿼리가 0행이면 정상이다.
이력 테이블을 만든 마이그레이션 적용 이후의 업무 행만 본다.

| 불변식 | 내용 |
| --- | --- |
| I1 | 처리권을 한 번 이상 준 리포트에는 REPORT Run이 있다 |
| I2 | 리포트 상태와 최신 Run 상태가 대응한다(DONE↔SUCCEEDED, 나머지는 같은 이름) |
| I3 | Run의 `attempt_count` = Attempt 행 수, 진행 중 Attempt는 Run당 최대 1개 |
| I4 | 리포트당 열린 Run은 최대 1개 |
| I5 | 체크리스트마다 같은 세션·회원의 성공한 CHECKLIST Run이 있다 |
| I6 | 시도를 거쳐 끝난 CHECKLIST Run은 최종 Attempt의 결과 Event가 정확히 1개다 |

조회 서비스(`AiExecutionQueryService`)는 정체 기준(`ai.execution.checklist-stale-after` 기본 5분,
`ai.execution.report-stale-after` 기본 1시간)을 넘긴 열린 Run을 `INCOMPLETE`(결과 unknown)로 표시한다.
Run 자체가 없는 경우와 업무 상태와 다른 완료 Run은 점검 SQL로만 찾을 수 있다.

## 아파트 리뷰 작성 대기 (BE-073 1단계)

`V68__add_apartment_review_pending.sql`(S15P31F104-215, develop V66·V67 병합 뒤 V68로 재조정, 박진우 요청 반영). 임장 종료 직후
참여자별 「리뷰 작성 필요」 상태를 한 행으로 남긴다. 리뷰 테이블(BE-072, 214)은 아직 없어 `review_id`에는 FK가 없다.

| 테이블 | 주요 컬럼 | 설명 |
| --- | --- | --- |
| `apartment_review_pending` | `member_id`, `apartment_id`, `study_id`, `field_session_id`, `status`(PENDING/COMPLETED/VOIDED), `ended_at`, `completed_at`, `review_id` | 참여 종료와 같은 트랜잭션에서 만든다. 같은 세션·회원은 한 행(UNIQUE). 본인이 종료를 취소하면 VOIDED, 다시 종료하면 PENDING으로 되살리고, 리뷰를 제출하면 COMPLETED(같은 회원·아파트의 대기, BE-072) |

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `apartment_review_pending` | FK | `fk_apartment_review_pending_member` | `member_id -> member.id` ON DELETE CASCADE |
| `apartment_review_pending` | FK | `fk_apartment_review_pending_session` | `field_session_id -> field_session.id` ON DELETE CASCADE |
| `apartment_review_pending` | UNIQUE | `uq_apartment_review_pending_session_member` | `(field_session_id, member_id)` |
| `apartment_review_pending` | CHECK | `ck_apartment_review_pending_status` | `status IN (PENDING, COMPLETED, VOIDED)` |
| `apartment_review_pending` | INDEX | `idx_apartment_review_pending_member_status` | `(member_id, status, created_at DESC)` |

- `apartment_id`·`study_id`에는 FK를 두지 않는다(단지 병합·스터디 정리를 막지 않기 위해서다). 단지 병합 시에는 `ApartmentReferenceMover`가 이 컬럼도 새 단지로 옮긴다.
- 좌표·체류 시간·참여자 목록은 저장하지 않는다.

### 스터디 임장 인증 보정 이력 (BE-073 2단계)

`V102__add_apartment_visit_certification_override.sql`(S15P31F104-215, PM-025 #7·#8). 인증 자체는 저장하지 않고 `field_participant`(GPS 반경 검증 후 생성, `ENDED`)와 `study.apartment_id`에서 계산한다. 이 테이블은 관리자가 계산값을 덮는 예외 행만 추가로 쌓는다(수정·삭제 없음, 가장 최근 행이 효력, `CLEAR`는 계산값으로 되돌림).

| 테이블 | 컬럼 | 설명 |
| --- | --- | --- |
| `apartment_visit_certification_override` | `member_id`, `apartment_id`, `action`(GRANT/REVOKE/CLEAR), `reason`(1~500자), `admin_account_id`, `admin_login_id`, `created_at` | 관리자 보정 이력이자 감사 기록. `admin_audit_log` CHECK는 바꾸지 않았다(V88 선례) |
| `apartment_visit_certification_access_log` | `admin_account_id`, `login_id`, `action`(VIEWED/OVERRIDDEN), `member_id`, `target_apartment_id`, `ip_address`, `created_at` | 관리자 열람·보정 기록(PM-010 #6). `member_id`·`target_apartment_id`는 FK 없음(기록이라 단지 병합 때 옮기지 않는다) |

| 테이블 | 종류 | 이름 | 정의 |
| --- | --- | --- | --- |
| `apartment_visit_certification_override` | FK | `fk_apartment_visit_certification_override_member` | `member_id -> member.id` ON DELETE CASCADE |
| `apartment_visit_certification_override` | FK | `fk_apartment_visit_certification_override_admin` | `admin_account_id -> admin_account.id` |
| `apartment_visit_certification_override` | CHECK | `ck_apartment_visit_certification_override_action` | `action IN (GRANT, REVOKE, CLEAR)` |
| `apartment_visit_certification_override` | CHECK | `ck_apartment_visit_certification_override_reason` | `length(btrim(reason)) > 0` |
| `apartment_visit_certification_override` | INDEX | `idx_apartment_visit_certification_override_member_apartment` | `(member_id, apartment_id, created_at, id)` |
| `apartment_visit_certification_access_log` | FK | (이름 없음) | `admin_account_id -> admin_account.id` |
| `apartment_visit_certification_access_log` | CHECK | `ck_apartment_visit_certification_access_log_action` | `action IN (VIEWED, OVERRIDDEN)` |
| `apartment_visit_certification_access_log` | INDEX | `idx_apartment_visit_certification_access_log_member` | `(member_id, created_at)` |
| `apartment_visit_certification_access_log` | INDEX | `idx_apartment_visit_certification_access_log_admin` | `(admin_account_id, created_at)` |

- `apartment_id`에는 FK를 두지 않는다(단지 병합·이관을 막지 않기 위해서다). 단지 병합 때 `ApartmentReferenceMover`가 함께 옮긴다(PM-025 #9).

## 아파트 리뷰 (BE-072)

`V78__create_apartment_review.sql`(S15P31F104-214). 정책은 [PM-025](requirements/PM-025.md) #4·#5·#6·#9.

- 회원·아파트당 지우지 않은 리뷰는 하나다. PM-025 #4의 `UNIQUE (member_id, apartment_id)`를 `status <> 'DELETED'` 부분 유니크로 건다. 단지 병합 때 밀려난 리뷰를 `DELETED`로 남긴 채 대표 단지로 옮겨야 해서다(#9).
- 작성·수정은 `INSERT … ON CONFLICT DO UPDATE` 한 문장이다. 내용이 실제로 바뀔 때만 `edited_at`을 찍는다(재전송은 "수정됨"이 아니다). 숨긴(`HIDDEN`) 리뷰는 고치지 않는다.
- 작성자가 지운 뒤 다시 쓰면 새 행이 생긴다. 지운 행은 `deleted_reason`(AUTHOR/WITHDRAWAL/MERGE)과 함께 남는다.
- `experience_type`은 작성자가 고르는 값이다. 임장·거주 인증 배지는 저장하지 않고 계산한다(215 2단계·218).
- 단지 병합·이관(`ApartmentReferenceMover`)은 같은 회원의 리뷰가 겹치면 `updated_at`이 가장 늦은 것만 남기고 나머지를 `DELETED`(MERGE)로 바꾼 뒤 모두 옮긴다.
- 탈퇴 파기에서 "글도 삭제"를 고르면 `DELETED`(WITHDRAWAL), 고르지 않으면 남고 작성자는 "탈퇴한 회원"으로 보인다.

| 테이블 | 주요 컬럼 | 설명 |
| --- | --- | --- |
| `apartment_review` | `apartment_id`, `member_id`, `rating` NUMERIC(2,1), `content`(500, NULL 가능), `experience_type`(VISITED/RESIDENT), `status`(PUBLISHED/HIDDEN/DELETED), `deleted_reason`, `edited_at`, `created_at`, `updated_at` | 별점 1~5점 0.5 단위. 공개 목록·집계는 PUBLISHED만 |

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `apartment_review` | FK | `fk_apartment_review_apartment` | `apartment_id -> apartment.id` |
| `apartment_review` | FK | `fk_apartment_review_member` | `member_id -> member.id` ON DELETE CASCADE |
| `apartment_review` | CHECK | `ck_apartment_review_rating` | `rating BETWEEN 1 AND 5`, 0.5 단위 |
| `apartment_review` | CHECK | `ck_apartment_review_experience_type` | `experience_type IN (VISITED, RESIDENT)` |
| `apartment_review` | CHECK | `ck_apartment_review_status` | `status IN (PUBLISHED, HIDDEN, DELETED)` |
| `apartment_review` | CHECK | `ck_apartment_review_deleted_reason` | `DELETED`일 때만 `deleted_reason IN (AUTHOR, WITHDRAWAL, MERGE)` |
| `apartment_review` | UNIQUE INDEX | `uq_apartment_review_member_apartment_live` | `(member_id, apartment_id) WHERE status <> 'DELETED'` |
| `apartment_review` | INDEX | `idx_apartment_review_apartment_published` | `(apartment_id, id DESC) WHERE status = 'PUBLISHED'` — 공개 목록 |

## 관리자 웹 계정 (BE-071)

`V48__create_admin_account.sql`(S15P31F104-211). 관리자 웹 전용 계정·권한·감사 이력이다. 앱 회원(`member`)과 분리해
앱 Access Token으로는 관리자 API를 쓸 수 없게 한다. 세션은 DB가 아니라 Redis(`admin:session:{세션 ID 해시}`)에 둔다.

- 관리자 상태·권한은 요청마다 이 테이블에서 다시 읽는다. 정지(`DISABLED`)·권한 삭제가 다음 요청부터 반영된다.
- 관리자 계정은 지우지 않고 `DISABLED`로 바꾼다. 감사 이력 FK가 삭제를 막는다(이력 보존).
- 감사 이력 보존 기간은 정해지지 않았다(PM-010).

| 테이블 | 핵심 컬럼 | 설명 |
| --- | --- | --- |
| `admin_account` | `login_id` UNIQUE, `password_hash`(BCrypt), `name`, `status`(ACTIVE/DISABLED) | 첫 관리자는 서버 기동 시 환경변수로 만든다 |
| `admin_account_permission` | PK `(admin_account_id, permission)`, `permission`(COMMUNITY/BM/APARTMENT/REVIEW/AI_OPS) | 관리자 웹 메뉴 묶음 권한. 계정을 지우면 함께 지워진다(CASCADE) |
| `admin_audit_log` | `admin_account_id`(NULL 가능), `login_id`, `action`, `ip_address`, `target_type`·`target_id`(NULL 가능, V82), `created_at` | 로그인 성공·실패·잠금·로그아웃, 신고 대상 상세 열람(BE-021, 대상 유형·ID 기록). 없는 아이디로 실패하거나 잠긴 시도는 `admin_account_id`가 NULL. 로그인 기록은 대상 칸이 NULL. 거주 증빙 열람은 여기가 아니라 `residence_evidence_access_log`(V88)에 남긴다 |

### 제약 조건과 인덱스

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `admin_account` | UNIQUE | `uq_admin_account_login_id` | `(login_id)` |
| `admin_account` | CHECK | `ck_admin_account_status` | `status IN (ACTIVE, DISABLED)` |
| `admin_account_permission` | FK | (자동 이름) | `admin_account_id -> admin_account.id ON DELETE CASCADE` |
| `admin_account_permission` | CHECK | `ck_admin_account_permission_permission` | `permission IN (COMMUNITY, BM, APARTMENT, REVIEW, AI_OPS)` |
| `admin_audit_log` | FK | (자동 이름) | `admin_account_id -> admin_account.id` |
| `admin_audit_log` | CHECK | `ck_admin_audit_log_action` | `action IN (LOGIN_SUCCEEDED, LOGIN_FAILED, LOGIN_LOCKED, LOGOUT, REPORT_TARGET_VIEWED)`. V82에서 `REPORT_TARGET_VIEWED` 추가. 중요 행위를 추가할 때 다음 버전에서 넓힌다 |
| `admin_audit_log` | INDEX | `idx_admin_audit_log_admin_account_created` | `(admin_account_id, created_at)` |

## 콘텐츠 신고 (BE-019·BE-020)

`V57__create_content_report.sql`(S15P31F104-102·103). 코드의 `report`는 AI 임장 리포트라 신고는 `content_report`다.
보존·열람 기준은 [PM-010](requirements/PM-010.md).

- 대상은 `target_type` + `target_id`로 가리킨다(여러 테이블이라 FK 없음). 피신고자 `target_owner_id`는 서버가 대상에서 읽는다.
- 같은 신고자·대상·문구 위치는 한 행만 둔다(`uk_content_report_reporter_target`, `INSERT … ON CONFLICT DO NOTHING`). `target_part`는 AI 리포트 문구 위치이고 없으면 `''`(유니크 키에 NULL을 넣지 않으려고).
- 신고자 탈퇴 파기 때 `reporter_id`만 NULL로 끊고 기록은 남긴다(`MemberDataPurgeRepository`).
- 판정(처리자·처리 시각)은 V105 `moderation_decision`(아래 BE-022 절). 보존 기간 경과 파기 작업은 아직 없다.

### FE-014/AI-017 답변 생성 추적 (V90)

- `chatbot_message.generation_json`(JSONB, nullable): AI 서버가 반환한 최종 답변의 생성 방식·제공사·요청 모델명·응답 모델 버전·프롬프트 소스 해시를 답변과 같은 트랜잭션으로 저장한다.
- `content_report.generation_snapshot_json`(JSONB, nullable): 챗봇 답변 신고 최초 접수 시 서버에서 복사한다. 재신고나 원본 삭제가 이 사본을 변경하지 않는다. 관리자 AI_OPS 신고 상세의 `reports[].generation`에만 반환한다.
- 기존 행은 NULL을 유지한다. 오늘의 모델 설정을 과거 답변에 소급하지 않는다. 모델 미사용(`TRANSACTION`/`STATIC`)은 모델 정보가 없는 명시적 생성 방식으로 구분한다.
- `V90__add_chatbot_generation_trace.sql`은 두 nullable 열만 추가한다. 기존 마이그레이션·기존 행은 수정하지 않는다.

### FE-013 AI 리포트 생성 추적 (V91)

- `report.generation_json`(JSONB, nullable): AI Report Worker가 완료 요청의 `generation`으로 보낸 생성 방식(`LLM`/`STATIC`)·제공사·요청 모델명·응답 모델 버전·프롬프트 소스 해시를 `result_json`과 같은 트랜잭션으로 저장한다. 재시도 준비(`prepareRetry`) 때 `result_json`과 함께 비운다.
- AI 리포트 신고 최초 접수 시 `content_report.snapshot`에 신고한 위치의 문구(전체: 제목과 요약, `SUMMARY`: 요약, `CATEGORY:분야`: 분야 요약과 참여자 의견, 찾지 못한 위치: NULL)를, `generation_snapshot_json`에 `report.generation_json`을 복사한다. 재신고·리포트 재생성이 이 사본을 바꾸지 않는다.
- 기존 리포트는 NULL을 유지한다. `V91__add_report_generation_trace.sql`은 nullable 열 하나만 추가한다.

| 테이블 | 핵심 컬럼 | 설명 |
| --- | --- | --- |
| `content_report` | `reporter_id`(NULL 가능), `target_type`, `target_id`, `target_part`(기본 `''`), `target_owner_id`(NULL 가능), `reason`, `description`(500), `snapshot`, `status`, `created_at`, `updated_at` | 스냅샷은 신고 당시 내용(쪽지 `MESSAGE`는 쪽지 본문). AI 리포트는 신고한 위치의 문구(FE-013). 챗봇 답변·AI 리포트는 피신고자가 없어 `target_owner_id` NULL |

### 제약 조건과 인덱스

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `content_report` | FK | (자동 이름) | `reporter_id -> member.id`, `target_owner_id -> member.id` |
| `content_report` | UNIQUE | `uk_content_report_reporter_target` | `(reporter_id, target_type, target_id, target_part)` |
| `content_report` | CHECK | `ck_content_report_target_type` | `target_type IN (POST, COMMENT, CHAT_MESSAGE, MEMBER_REVIEW, AI_REPORT, CHATBOT_ANSWER, APARTMENT_REVIEW, MESSAGE, PRESALE_CAMPAIGN, PARTNER_PROFILE, PROPERTY_LISTING)`: 아파트 리뷰는 V78, 1:1 쪽지(`notification.id`)는 V92, BM 광고 3종은 V99에서 추가 |
| `content_report` | CHECK | `ck_content_report_reason` | `reason IN (ABUSE, SPAM, SEXUAL_ILLEGAL, IMPERSONATION, PRIVACY, MISINFORMATION, OTHER)` |
| `content_report` | CHECK | `ck_content_report_status` | `status IN (RECEIVED, IN_REVIEW, ACTIONED, DISMISSED)` |
| `content_report` | INDEX | `idx_content_report_target` | `(target_type, target_id)` — 대상별 신고 모아보기(BE-021) |

### V67 자동 점검 신고 구분 (BE-028, S15P31F104-114)

- `V67__add_content_report_source.sql`: `content_report.source`(`MEMBER` 기본, `AUTO_MODERATION`). 자동 신고는 `reporter_id`가 NULL이어야 한다(`ck_content_report_source`). 회원 신고에서 NULL `reporter_id`는 탈퇴 신고자라 `source`로 구분한다.
- `uk_content_report_auto_open_target`: `(target_type, target_id) WHERE source = 'AUTO_MODERATION' AND status IN ('RECEIVED','IN_REVIEW')` — 처리 전 자동 신고는 글마다 하나. 다시 걸리면 그 행의 사유·내용을 고친다. 처리(`ACTIONED`·`DISMISSED`)된 뒤 다시 걸리면 새로 접수한다.
- 롤백: 새 버전으로 인덱스·제약·열을 지운다(적용된 V67은 고치지 않는다).

### V105 신고 판정·회원 제재 (BE-022, S15P31F104-105)

`V105__create_moderation_decision_member_sanction.sql`. 정책은 [PM-009](requirements/PM-009.md)·[PM-010](requirements/PM-010.md). 테이블 생성과 nullable 열 추가만 한다(Flyway 사전 가드 PASS).

- 판정은 신고 대상 단위로 한 행을 남기고, 그때 열려 있던 `content_report`를 모두 `ACTIONED`/`DISMISSED`로 닫으며 `content_report.decision_id`로 잇는다. 고치지 않는 기록이라 관리자 감사 기록 역할을 한다(`admin_audit_log` CHECK는 V88 방침대로 바꾸지 않는다).
- 콘텐츠 조치는 기존 상태 칸을 쓴다: `post.status`(HIDDEN)·`post.deleted_at`, `post_comment.deleted_at`, `chat_message.deleted_at`, `apartment_review.status`(HIDDEN), `member_review.status`(HIDDEN). 새 상태 값은 없다. 댓글·공개본 숨김 칸은 V108(BE-027)이 더한다.
- 제재는 회원 상태(`member.status`)에 넣지 않고 따로 둔다(PM-009, `WithdrawnMemberAccessFilter`가 막지 않게). 제한 중 여부는 요청마다 `starts_at <= now < ends_at AND released_at IS NULL`로 판정한다(BE-025). 해제 칸은 BE-026 조기 해제 API가 채운다(해제 안 된 행만 바꿔 동시 해제는 한 번만 성공, 이의 인용이면 `release_reason` 앞에 `이의 인용: `).
- 회원 행은 물리 삭제되지 않으므로 탈퇴 최종 파기 때 `MemberDataPurgeRepository`가 `member_sanction`을 지운다. `moderation_decision`에는 회원 칸이 없다.
- 롤백: 새 버전으로 `content_report.decision_id`와 두 테이블을 지운다(적용된 V105는 고치지 않는다). 판정으로 바뀐 콘텐츠 상태는 되돌리지 않는다.

| 테이블 | 핵심 컬럼 | 설명 |
| --- | --- | --- |
| `moderation_decision` | `target_type`, `target_id`, `result`(ACTIONED/DISMISSED), `content_action`(NONE/HIDE/DELETE/RESTORE), `reason_code`, `public_reason`(200), `internal_memo`(1000), `report_count`, `admin_account_id`, `admin_login_id`, `created_at` | 신고 판정 기록(추가 전용). `public_reason`은 작성자 알림에 나가고 `internal_memo`는 보이지 않는다 |
| `member_sanction` | `member_id`, `sanction_type`(WARNING/COMMUNICATION_RESTRICTION), `reason_code`, `public_reason`(200), `internal_memo`(1000), `decision_id`, `starts_at`, `ends_at`, `admin_account_id`, `admin_login_id`, `released_at`, `released_by_admin_id`, `release_reason`(200), `policy_version`, `created_at` | PM-009 제재 기록 항목 그대로. 경고는 `ends_at` NULL, 연장은 새 행을 기존 종료 시각에 이어 붙인다 |
| `content_report` | `decision_id`(NULL 가능) | 이 신고를 닫은 판정 |

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `moderation_decision` | FK | (자동 이름) | `admin_account_id -> admin_account.id` |
| `moderation_decision` | CHECK | `ck_moderation_decision_result` | `result IN (ACTIONED, DISMISSED)` |
| `moderation_decision` | CHECK | `ck_moderation_decision_content_action` | `content_action IN (NONE, HIDE, DELETE, RESTORE)` |
| `moderation_decision` | CHECK | `ck_moderation_decision_dismissed_no_action` | `result = ACTIONED OR content_action = NONE` |
| `moderation_decision` | CHECK | `ck_moderation_decision_reason` | 조치면 `reason_code` 필수(`RESTORE` 제외), 값은 신고 사유 7종 |
| `moderation_decision` | CHECK | `ck_moderation_decision_report_count` | `report_count >= 0` |
| `moderation_decision` | INDEX | `idx_moderation_decision_target` | `(target_type, target_id, created_at)` |
| `member_sanction` | FK | (자동 이름) | `member_id -> member.id`, `decision_id -> moderation_decision.id`, `admin_account_id -> admin_account.id`, `released_by_admin_id -> admin_account.id` |
| `member_sanction` | CHECK | `ck_member_sanction_type` | `sanction_type IN (WARNING, COMMUNICATION_RESTRICTION)` |
| `member_sanction` | CHECK | `ck_member_sanction_reason` | 신고 사유 7종 |
| `member_sanction` | CHECK | `ck_member_sanction_period` | 경고만 `ends_at` NULL, `ends_at > starts_at` |
| `member_sanction` | CHECK | `ck_member_sanction_release` | `released_at`과 `released_by_admin_id`는 함께 채운다 |
| `member_sanction` | INDEX | `idx_member_sanction_member` | `(member_id, starts_at)` |
| `content_report` | FK | (자동 이름) | `decision_id -> moderation_decision.id` |

### V108 댓글·공개본 운영자 숨김 (BE-027, S15P31F104-113)

`V108__add_moderation_hidden_at_to_comment_and_report_publication.sql`. nullable 열 추가만 한다(CD Flyway 게이트 ADDITIVE). 제약·인덱스는 없다.

- `post_comment.hidden_at`: 운영자 숨김 시각. 값이 있으면 댓글 목록·댓글 수에서 빠지고 작성자 수정·삭제도 없는 댓글로 본다. 복구는 NULL로 되돌린다. HOT VIEW(`post_hot_metric`)의 댓글 수는 V1 그대로라 숨긴 댓글도 센다.
- `report_publication.hidden_at`: 운영자가 신고 판정으로 숨긴 공개본(PM-001 D7). `status` CHECK(PUBLISHED·WITHDRAWN)를 바꾸지 않으려고 따로 둔다. 값이 있으면 공개 경로에서 빠지고, 철회된 뒤에도 복구 전까지 그 리포트의 새 공개를 막는다.
- 누가 왜 숨겼는지는 `moderation_decision`이 남기므로 시각만 둔다.
- 롤백: 새 버전으로 두 열을 지운다(숨긴 콘텐츠가 다시 보인다).

## 사용자 차단 (BE-023)

`V59__add_member_block.sql`(S15P31F104-106). 차단한 회원 기준의 개인 보호 설정이고 운영자 7일 제재와는 따로 둔다.

- 같은 회원을 다시 차단하면 새 행을 만들지 않는다(`uk_member_block_blocker_blocked`, `INSERT … ON CONFLICT DO NOTHING`). 해제는 행 삭제다.
- 탈퇴 파기 때 `blocker_id`·`blocked_id` 어느 쪽이든 그 회원인 행을 지운다(`MemberDataPurgeRepository`, `follow`와 같음).
- "둘 중 한쪽이라도 차단했는지"는 유니크 인덱스로 두 방향을 각각 조회한다. 탈퇴 파기의 `blocked_id` 단독 조건은 `V74__add_member_block_blocked_id_index.sql`의 `idx_member_block_blocked_id`가 받는다(`follow`의 V42 `idx_follow_following_id`와 같음).

| 테이블 | 핵심 컬럼 | 설명 |
| --- | --- | --- |
| `member_block` | `blocker_id`, `blocked_id`, `created_at` | 차단한 회원 → 차단당한 회원 |

### 제약 조건과 인덱스

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `member_block` | FK | (자동 이름) | `blocker_id -> member.id`, `blocked_id -> member.id` |
| `member_block` | UNIQUE | `uk_member_block_blocker_blocked` | `(blocker_id, blocked_id)` |
| `member_block` | CHECK | `ck_member_block_not_self` | `blocker_id <> blocked_id` |
| `member_block` | INDEX | `idx_member_block_blocked_id` | `(blocked_id)` (V74) |

## 커뮤니티 이용 규칙 동의 (FE-012 서버)

`V86__add_ugc_rules_agreement.sql`(S15P31F104-115). 회원이 동의한 이용 규칙 버전과 서버 기준 동의 시각을 남긴다. 현재 버전은 코드 상수(`UgcRulesAgreementService.CURRENT_VERSION`)다.

- 같은 버전에 다시 동의해도 새 행을 만들지 않는다(PK, `INSERT … ON CONFLICT DO NOTHING`). 동의 시각은 처음 값으로 남는다.
- 규칙이 개정되면 새 버전 행이 추가되고 이전 버전 행은 이력으로 남는다. 작성 검사는 현재 버전 행이 있는지만 본다.
- 기존 약관 동의 저장은 없다(가입 API는 동의 값을 받지 않고, `member_preference`는 알림·광고·연령대 공개 설정뿐). 그래서 새 테이블로 둔다.
- 탈퇴 파기 때 그 회원의 행을 지운다(`MemberDataPurgeRepository`).
- 작성 검사의 회원별 조회는 PK 앞 열(`member_id`)이 받으므로 따로 인덱스를 두지 않는다.

| 테이블 | 핵심 컬럼 | 설명 |
| --- | --- | --- |
| `ugc_rules_agreement` | `member_id`, `rules_version`, `agreed_at` | 회원이 동의한 이용 규칙 버전 |

### 제약 조건과 인덱스

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `ugc_rules_agreement` | PK | (자동 이름) | `(member_id, rules_version)` |
| `ugc_rules_agreement` | FK | (자동 이름) | `member_id -> member.id` |

## BE-018 지표 추가 (V93)

`member(1) → service_metric_consent(0..1)`, `member(1) → service_metric_event(N)`. 이벤트는 (member_id,origin,event_id) UNIQUE, resource_kind/resource_id/placement/type만 허용, 기간·업체·만료 인덱스. business_id는 선택 FK. 회원 동의 철회/탈퇴 시 삭제하며 기간 집계는 원장을 직접 읽는다. 자유 JSON·전화·GPS·내용 저장 열 없음. [계약](requirements/BE-018.md).

## BE-040 문의 (V94)

`member`, `business_account` → `bm_inquiry(UUID)` → `bm_inquiry_action`. 요청 UUID·행동 UUID 고유, 연락처는 AAD 결합 AES-GCM 암호문. 상태·접수/전달/종료 시각·증빙 기간 스냅샷·업체 삭제 요청/확인을 따로 보관. 회원/업체/미처리·증빙 만료 인덱스. [계약](requirements/BE-040.md). 기존 '테이블 없음' 표시는 BE-077 시점 기록이며 V94부터 본 절을 따른다.

## BE-041 성과 원장·조회 grant (V95)

`business_account`·`member` → `business_performance_event` (회원/UUID unique, 수신/발생/만료 시각, 판정/제외 사유), 유효 클릭은 `impression_id`로 유효 노출 최대 1건에 귀속(부분 unique, 부모 파기 시 cascade). `business_metric_viewer` PK(업체,회원)은 명시적 조회 권한, `business_metric_grant_audit`는 관리자 변경 행위. 회원 동의 철회/탈퇴에 성과 파기, 탈퇴 시 grant 삭제/감사 회원 연결 해제. [현재 계약](requirements/BE-041.md).

## BE-040 문의 응답·심사 (신규 V96)

bm_inquiry에 acceptance_status(PENDING/ACCEPTED/REJECTED), accepted_at/rejected_at, validity_status(PENDING/VALID/INVALID/DISPUTED), validity_reason(정형 코드), qualification_policy_version, reviewed_at, qualified_at 추가. bm_inquiry_action에 reason_code/policy_version/duplicate_checked/exclusions_checked 추가. 기존 UUID·행동별 고유 제약/파기 CASCADE 유지. 응답·심사 상태 조합은 CHECK로 제한. 사용자 원문·자유 JSON·가격/결제 열 추가 없음. 기존 V1~V95 불변, 새 행은 PENDING 기본값이며 과거 수락/유효 이력을 생성하지 않는다.
## BE-042 테스트 금융 원장 — V97 (2026-11-02)

- `business_account` 1:N `bm_billing_contract`: UUID, 종류/리소스/계약 참조·버전, 불변 terms JSONB, test_only=true, 서명 시각/증빙, 실제 admin 생성자. `(business_id,reference,contract_version)` unique.
- `bm_billing_contract` 1:N `bm_billing_invoice`: 동일 사업자 복합 FK, `[period_from,period_to)`, 수량·원금·세액 불변, DRAFT/ISSUED/HELD/VOID, row_version, issued_at. 같은 사업자/종류/대상의 기간 겹침은 사업자 row lock 안에서 검사.
- invoice 1:N `bm_billing_source`: 문의 UUID unique, 원본 row_version·qualified_at·정책 버전만 보존. 원본 문의 FK/cascade 없음(원본 정리 후에도 금융 증빙은 유지, 원본 소실은 hold reason).
- invoice 1:N `bm_billing_adjustment`: net/tax 증감액·사유·증빙, admin 생성자, append-only.
- invoice 1:N `bm_billing_payment`: 양수 입금, 원본 입금 reversal_of unique(self FK), 증빙·확인 시각·admin. 취소 행은 합계에서 빼며 원본은 그대로 유지.
- `bm_billing_operation`: business/request UUID unique, SHA256, action/entity/admin, 전후 JSONB, 증빙. append-only 감사/멱등성 원장.
- 트리거가 계약 조건/청구 원금의 변경·삭제 및 source/adjustment/payment/operation의 수정·삭제를 차단한다. admin/member ID 혼용 없음. 실제 연락처·이름·member_id는 금융 테이블에 복제하지 않는다.
- FK 조회/기간/청구 자식/감사 주체 인덱스 포함. 기존 V1~V96 변경 없음. 보존·폐기는 팀 합의 전 자동 실행하지 않으며 운영 적재 불가.

### BE-018 금융 지표 조회 (2026-11-02)

추가 테이블/뷰/마이그레이션 없음. `bm_billing_operation` → 같은 사업자의 실제 contract/invoice를 단일 statement로 검증·집계한다. 원장 발생 시각 기준 최초 서명/발행, 발행 후 조정과 입금·취소를 분리하며 복제 이벤트를 만들지 않는다. 기존 member → service_metric_event에는 금융 사실을 적재하지 않고 과거 금융 유형도 이용 집계에서 제외한다. TEST_ONLY와 실제 매출은 엄격히 분리한다. [API·집계 정의](requirements/BE-018.md).

## 스터디원 익명 평가 공개 상태 (BE-036, S15P31F104-149, V98)

`V98__add_member_review_status.sql`. 운영자가 위반 평가를 숨기면 목록·요약에서 뺄 수 있게 공개 상태를 둔다. 값 이름은 아파트 리뷰(V78)와 같다.

- `member_review.status VARCHAR(20) NOT NULL DEFAULT 'PUBLISHED'`, `ck_member_review_status`: `status IN ('PUBLISHED', 'HIDDEN')`. `DELETED`는 만들지 않는다(작성자 삭제 기능이 없고 원문은 신고 증거로 보존한다. 물리 삭제는 탈퇴 파기만).
- 기존 행: 컬럼 기본값으로 모두 `PUBLISHED`가 된다. 데이터 변경 SQL(UPDATE·INSERT·DELETE)은 없다.
- 노출 규칙(조회 조건): 평가 목록 `content`, 요약 `reviewCount`·`likeReceivedCount`·`topTags`, 회원 프로필 `reviewSummary`, 새 신고 대상 확인은 `PUBLISHED`만 본다. 요약은 저장하지 않고 요청마다 세므로 숨김·복구가 바로 반영된다(캐시 컬럼 없음).
- 숨긴 평가도 남는 곳: `uq_member_review_study_reviewer_reviewee` 중복 검사, 스터디 멤버 목록 `reviewedByMe`, 내 스터디 `pendingReviewCount`. 숨긴 뒤 같은 대상에게 다시 쓰지 못한다. 이미 접수된 신고·스냅샷과 관리자 신고 상세 원문(`content.state=HIDDEN`)도 그대로다.
- 상태를 바꾸는 코드는 아직 없다. 숨김·복구 조치와 누가 언제 바꿨는지(판정·감사 기록)는 BE-022·BE-027이 붙인다. 그래서 `hidden_at`·`hidden_by`는 두지 않는다(아파트 리뷰와 같다).
- 인덱스 추가 없음. 기존 `idx_member_review_reviewee_created`가 피평가자 범위를 좁히고 상태는 그 안에서 거른다.
- CD 게이트: `flyway_history_gate.classify` 결과 `[]`(ADD COLUMN NOT NULL DEFAULT, ADD CONSTRAINT 모두 가산).
- 롤백: 이전 앱은 `status`를 모르고 INSERT해도 기본값이 들어간다. 다만 이전 앱은 숨긴 평가도 보여 준다. 컬럼 제거는 새 버전 마이그레이션으로 한다(적용된 V98은 고치지 않는다).

| 테이블 | 구분 | 이름 | 정의 |
| --- | --- | --- | --- |
| `member_review` | CHECK | `ck_member_review_status` | `status IN (PUBLISHED, HIDDEN)` |

## BE-045 분양 실적·청구 대조 (2026-11-04)

추가 테이블·뷰·마이그레이션 없음. `bm_billing_invoice.contract_id → bm_billing_contract`의 사업자/종류/캠페인/기간과 불변 원금, `bm_billing_adjustment/payment/operation`의 기존 조정·수납·감사 근거를 읽는다. 동일 사업자의 `presale_campaign → presale_campaign_revision(current_revision)`은 현재 지역·계약 연결·예산의 참고 증빙이며 원장 스냅샷을 덮어쓰지 않는다.

`business_performance_event`는 같은 business_id/PRESALE/resource_id와 KST 청구 기간으로 한정하고 관측·유효·제외를 분리한다. 이 임시 실적 테이블은 청구 원장의 FK나 원금 계산 원천으로 만들지 않는다. 동의 철회/보존 파기가 원장을 변경하지 않으며 관측 0건을 확정 미노출로 취급하지 않는다. 읽기 대조 전체는 REPEATABLE_READ 트랜잭션이고 기존 관리자/사업자/원장 잠금 순서를 재사용한다. [API/한계](requirements/BE-045.md).

2026-11-04 승인된 예산 상한은 VAT 포함 계약 총액이다. 서명·청구 생성·증액·발행/수납 검증은 기존 사업자 직렬화 잠금 아래 현재 캠페인/계약 참조·버전·기간과 대조한다. 앱 게시 snapshot은 같은 업체/캠페인의 서명 계약, 해당 기간의 유일한 원장 및 append-only 조정 합계(numeric)를 읽는다. HELD/VOID·초과·누락/상충은 비노출이며 동액은 정상 집행한다. 사진 I/O 전후 별도 REPEATABLE_READ snapshot을 유지한다. 자동 환불·클릭 차감·새 집행 잔액 컬럼은 추가하지 않는다.
