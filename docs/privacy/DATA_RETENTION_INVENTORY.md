# 데이터 보존·파기 인벤토리와 계약 (BE-016)

- Jira: S15P31F104-55 (BE-016). 스펙: [spec-s15p31f104-55.md](../review/spec-s15p31f104-55.md)
- 기준 코드: `origin/develop` `5423209` + BE-016 작업 트리(2026-10-29 수정 라운드1). BE-016이 바꾸지 않은 파일의 줄 번호는
  `5423209`와 같다. BE-016이 바꾼 파일(`MemberDataPurgeRepository`, `MemberDataPurgeScheduler`, `MemberWithdrawalService`,
  `AccountDeletionPageController`)은 메서드·상수 이름과 수정 라운드1 최종 작업 트리의 줄 번호를 함께 적는다(8-1절). 병합 전에
  다시 바뀌면 8-1절만 고친다.
- 상태: **정본.** 보존 기간·파기 시점·처리 주체는 이 문서가 기준이다. 다른 문서(PM-010, BM-INQUIRY-FOUNDATION,
  GPS 선언, INF-007, ERD, API.md)의 값이 이 문서와 다르면 이 문서를 먼저 고치고 그 문서를 맞춘다.
- 탈퇴 회원 데이터별 파기·보존 기준, 외부 업체 전달, 백업 30일과 복원 뒤 재파기 절차는 [BE-031.md](../requirements/BE-031.md)(S15P31F104-230)가
  기준 문서다. 이 문서는 탈퇴 외 자료까지 포함한 전체 인벤토리와 다른 일감용 계약을 맡는다.
- 참조하는 일감: 124(개인정보처리방침, Dani), 127(BE-032 위치 확인자료), 172(BE-040 문의), 221(INF-007 증빙).
  각 일감이 쓸 값은 [5절 계약](#5-계약)에 있다.

## 2026-11-07 BE-075 거주 인증 신청·심사 (현행, 운영 비활성)

S15P31F104-218. 증빙 저장소(`ssabangpalbang.residence-evidence.enabled`)와 본인확인 저장소가 모두 켜졌을 때만 동작하고 기본은 둘 다 꺼짐이다. 운영에는 행이 없다.

| 자료 | 저장 위치 | 보존·파기 | 백업 |
| --- | --- | --- | --- |
| 거주 인증 신청·심사 결과·배지 | V109 `residence_application`(회원·단지·문서 종류·상태·대조 4항목 일치 여부·사유 코드·사유 문구 200자·처리자·시각·배지 기간). 이름·주소 원문 없음 | PM-010 "배지 유효 기간 + 1년", 탈퇴 시 파기. 탈퇴 최종 파기 때 `MemberDataPurgeRepository`가 행 삭제. **+1년 정리 작업은 아직 없음**(운영 비활성, 2027-10 전 추가) | 덤프 30일 |
| 신청 이력·증빙 연결 | V109 `residence_application_event`(처리자·사유 코드·시각), `residence_application_evidence`(파일 ID·회차) | 신청 행과 같이(FK CASCADE) | 덤프 30일 |

- 신청 취소·보완 기한(14일) 초과 자동 취소 때 증빙 원본은 `destroySoon(CANCELED)`, 이름은 `cancelResidence`로 바로 파기한다. 승인·반려 확정 때 원본은 `scheduleRetention`, 이름은 `finalizeResidence`로 확정 +30일 파기를 예약한다(5-4절).
- 업로드만 하고 어느 신청에도 연결되지 않은 원본은 거주 인증 주기 작업이 업로드 만료 +24시간에 파기를 예약한다(`UPLOAD_ABANDONED`).
- 리뷰의 거주 인증 표시는 저장하지 않고 배지 기간으로 계산한다. 증빙이 파기돼도 리뷰와 작성 당시 표시는 남는다(PM-010). 탈퇴 회원(유예 포함)은 표시하지 않는다.

## 2026-11-05 BE-074 본인확인 보완 (현행, 운영 비활성)

아래 내용은 과거의 "실명 결과 미구현/218 범위/덤프30일" 표기를 대체한다. 기존 회원·증빙 정책은 바꾸지 않는다. 본인확인은 가입/일반 리뷰가 아닌 선택형 거주 인증 신청에만 사용한다.

| 자료 | 저장·접근 | 보존·파기 | 백업 |
| --- | --- | --- | --- |
| 임시 본인확인 요청·검증 이름 | V106 `identity_verification_request`. 이름은 요청UUID/회원ID AAD의 AES-256-GCM 암호문만. 일반 DTO/로그/프로필에 이름 없음. CLAIMED 이름은 관리자 REVIEW+지정 allowlist+접근 감사 성공 시만 no-store 반환 | 사용자 확정: 요청10분. 미연결 이름은 만료부터 접근 금지/파기 대상. 연결 이름은 최초 승인·반려 확정+30일, 신청 취소 즉시. 회원 파기는 기존14일 유예 뒤 같은 트랜잭션에서 요청 행 삭제. 일반 cleanup은 기본/상한1분·100건 SKIP LOCKED이며 신규 API를 꺼도 storage를 유지하면 계속 실행 | 테이블 **데이터 전체 제외**, 스키마 유지. 수동/일일/리허설3경로에 제외 옵션. 복원 뒤 진행 중 신청은 새 본인확인 필요 |
| 본인확인 이름 접근 감사 | V106 `identity_verification_access`: request UUID/admin ID/VIEWED 또는 DENIED/시각만. 이름·회원번호·제공자 응답·토큰 없음 | UTC 달력 기준1년 지난 행을 cleanup에서 삭제. 회원 요청이 삭제돼도 감사는 유지 | 일반 덤프에 포함. 복원 후 만료 감사 재파기 |
| API Secret·이름 암호키 ring | 서버 외부 비밀 저장소/런타임 주입. 앱·Git·로그에 없음. 키 ID만 암호문 envelope에 포함 | 키 회전 시 미파기 암호문을 읽는 이전 키는 유지. 데이터가 남은 상태에서 storage/cleanup을 끄지 않음 | DB 덤프에 키 없음. 비밀 저장소 백업·접근 권한은 운영 담당자가 별도 검증 |

- 수집 활성에는 `contract-approved`, `privacy-approved`, `backup-exclusion-verified`와 서버 키/동의 버전이 모두 필요하다. 기본 storage/API/승인 false. TEST 성공은 LIVE 거주 신청에 사용하지 않는다.
- 저장소 밖의 배포 controller 등 **모든** 덤프 생성 경로와 기존 사본은 운영 담당자 확인 전 미검증이다. 백업 제외 승인 플래그를 켜거나 운영 파일을 수정하지 않았다. 제외 옵션이 기존 덤프의 이름을 소급 삭제하지는 않는다.
- 실제 PortOne 통신에 이름이 일시 수신되지만 CI/DI/전화/PG 원문은 추출·저장하지 않는다. HTTP wire/body 로그를 켜지 않는다. 실사용자 성공·위탁/처리방침·LIVE 계약·BE-075 실제 소비는 출시 전 별도 검증 대상이다.
- 복원 후 BE-075는 임시 요청 누락을 성공으로 처리하지 않고 재인증을 요청한다. 확정 배지는 신청 결정 스냅샷으로 보존하며 임시 요청의 생존/복원 FK에 의존하지 않는다. [호출·복원 계약](../contracts/identity-residence-binding.md).

## 0. 표기

| 표기 | 뜻 |
| --- | --- |
| 단계 | `core`(선행 출시 앱 범위), `gps`(위치·임장·STT), `후속`(UGC·AI·BM·운영). 1절 참고 |
| 활성 | `on` / `off` / `확인 필요`. 운영 설정 기준(1절) |
| 보존 기간 | 확정값, 또는 `미정(Q#)`(7절). 법정 기간은 근거 확인 전까지 숫자를 확정하지 않는다 |
| 근거 | `파일명:줄` 또는 `클래스.메서드`. 전체 경로는 [8절 근거 파일 색인](#8-근거-파일-색인). `V1:34`는 Flyway `V1__init_schema.sql` 34행. 클래스 없이 쓴 `deletePersonalData`·`softDeleteContents`·`findFilesToErase`는 `MemberDataPurgeRepository`의 메서드 |
| (BE-016 이번 MR) | 이 MR에서 새로 생기거나 바뀌는 동작 |
| 파기 스케줄러 | `MemberDataPurgeScheduler`. 매시 정각(Asia/Seoul) 100명씩, 회원 1명당 트랜잭션 1개(`FOR UPDATE SKIP LOCKED`), 트랜잭션 뒤 저장소 원본 삭제. 운영 플래그 `SSABANGPALBANG_MEMBER_PURGE_ENABLED`는 [BE-031.md](../requirements/BE-031.md) 기록상 **2026-10-28 `true`로 켜졌다**(`PURGE_ENABLE_RESULT=PASS`, BE-016에서 운영 재확인은 안 함). BE-016 배포 뒤 절차는 [F104_CD_RECOVERY_STATUS.md 8-1-1](../ops/F104_CD_RECOVERY_STATUS.md) |

## 1. 범위·단계 정의

| 단계 | 뜻 | 근거 |
| --- | --- | --- |
| core | 로그인 → 단지 검색 → 단지 상세·실거래 → 관심 단지. 위치·임장·AI·채팅·UGC·BM 진입점이 없는 앱 빌드 | [PLAY_CORE_SCOPE_DRAFT.md](../PLAY_CORE_SCOPE_DRAFT.md) 1절 |
| gps | 위치 사용 5종(홈 날씨, 지도 내 위치, 임장 시작 확인, 챗봇 위치 질문, 임장 궤적), 임장 기록·STT·스터디 | [GPS_LOCATION_DECLARATION.md](../GPS_LOCATION_DECLARATION.md) 1절 |
| 후속 | 커뮤니티·채팅·쪽지·팔로우·리뷰, AI(챗봇·리포트), BM(광고·사업자·문의), 운영(관리자·신고) | 같은 문서 1절 "core에서 빼는 것" |

**활성 판정 기준.** 운영 Compose 기본값(`infra/docker-compose.prod.yml`), `infra/.env.prod.example`,
`docs/ops/F104_CD_RECOVERY_STATUS.md` 운영 확인 기록 순으로 본다. 서버 실제 `.env.prod`와 다를 수 있는 항목은
`확인 필요`로 적고 운영 점검 단계 `retentioncheck`(BE-016 이번 MR)가 확정한다. core 앱 빌드에서 진입점을 숨겨도
서버 API가 켜져 있으면 gps 빌드·구버전 앱으로 수집이 가능하므로 `on(서버)`로 본다.

**대상에서 뺀 것.** 소비자 결제(140/152), 원스토어(145), 구 BM(93), RAG 아파트 재임베딩(232~235, 폐기),
쓰지 않는 기능(금융·대출 입력 등)은 수집 대상으로 적지 않는다. 127의 GPS 기록 상세는 5-2절에서 계약만 참조한다.

## 2. 자료 인벤토리

### 2-1. DB (PostgreSQL, 볼륨 `postgres-prod-data`)

"탈퇴 파기 시"는 **이번 MR 이후 동작**이다(파기 플래그가 켜진 뒤 적용).

| 자료 | 저장 위치(근거) | 단계 | 활성 | 보존 기간 | 파기 트리거 | 처리 주체 | 탈퇴 파기 시 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 계정(이메일·비밀번호 해시·닉네임·프로필 URL·연령대·동의 플래그) | `member` V1:34, `Member.java:144` `anonymize()` | core | on | 탈퇴 요청 후 14일(`MemberWithdrawal.java:33` `GRACE_PERIOD`) | 원장 `purge_scheduled_at` 도래 | 파기 스케줄러 | 익명화(이메일·닉네임 임의값, 해시·연령대·동의 NULL/false). 행·`created_at`은 남음 |
| 소셜 계정(provider·소셜 ID·이메일) | `social_account` V1:64 | core | on | 탈퇴 파기까지 | 같음 | 파기 스케줄러 | 삭제 `deletePersonalData` |
| 온보딩 선호(목적·가구·예산·관심 지역·우선순위) | `member_preference` V1:51 | gps(core는 온보딩 건너뜀) | on(서버) | 탈퇴 파기까지 | 같음 | 파기 스케줄러 | 삭제 `deletePersonalData` |
| 관심 단지·관심 리포트 | `apartment_favorite` V1:151, `report_favorite` V1:353 | core / gps | on | 회원이 해제하거나 탈퇴 파기까지 | 해제, 탈퇴 파기 | 회원 / 파기 스케줄러 | 삭제 `deletePersonalData` |
| 팔로우·차단 | `follow` V1:83, `member_block` V59 | 후속 | on | 해제하거나 탈퇴 파기까지 | 해제, 탈퇴 파기 | 회원 / 파기 스케줄러 | 양방향 삭제 `deletePersonalData` |
| 알림(받은 것) | `notification` V1:92(`recipient_id`) | gps / 후속 | on | 활성 회원 상한 `미정(Q4)` | 탈퇴 파기 | 파기 스케줄러 | 삭제 `deletePersonalData`:59 |
| 알림(탈퇴자가 actor). 팔로우·스터디 신청 알림 본문에 탈퇴자 닉네임이 들어감 | `notification.actor_id`, 본문 생성 `MemberFollowService.java:206`, `StudyNotificationPortImpl.java:38` | 후속 | on | 탈퇴 파기까지 | 탈퇴 파기 | 파기 스케줄러 | `type IN ('MEMBER_FOLLOWED','STUDY_APPLICATION_SUBMITTED')` 행 삭제 `deletePersonalData`:63~70 (BE-016 이번 MR). 조회용 부분 인덱스 `notification(actor_id)`는 `V87__add_member_purge_actor_index.sql` (BE-016 이번 MR) |
| 쪽지(보낸 것) = `notification.type='MESSAGE'`, body=본문 | `MemberMessageWriter.java:49`, `Notification.java:23` | 후속 | on | `deleteContents=true`: 탈퇴 파기까지. false: 받은 회원의 알림으로 남음(상한 `미정(Q4)`) | 탈퇴 파기 | 파기 스케줄러 | `deleteContents=true`면 삭제 `softDeleteContents`:182 (BE-016 이번 MR, Q3a). false면 남고, 발신자는 파기 뒤 익명화된 닉네임(`탈퇴회원#…`)으로 보인다(채팅과 같음, 유예 중에는 원래 닉네임) |
| FCM 토큰·deviceId | `fcm_token` V1:74 | gps(core는 등록 안 함) | 확인 필요(`FCM_ENABLED`: compose 기본 false, example true) | 기기 등록 동안. 무효 토큰 정리 없음(Deferred) | 로그아웃(`DELETE /{deviceId}/fcm-token`), 탈퇴 접수 | 회원 / 백엔드 | 탈퇴 접수 즉시 삭제 `MemberWithdrawalService.requestWithdrawal` + 파기 때 다시 `deletePersonalData` |
| 탈퇴 원장 | `member_withdrawal` V41 | core | on | `미정(Q10)` | — | — | 유지(`COMPLETED` 기록). 원장 없는 `WITHDRAWN` 회원(운영 3명, 2026-10-27)은 스케줄러가 처리하지 않는다. BE-016 배포 뒤 백업을 확보하고 운영에서 **사람이 backfill SQL을 1회 실행**해 `PENDING` 원장을 만든다(Q5, [F104_CD_RECOVERY_STATUS.md](../ops/F104_CD_RECOVERY_STATUS.md) 8-1-1). V87은 인덱스만 담는다(CD 게이트가 데이터 변경 SQL을 막음). 기존 원장 행은 바꾸지 않음 |
| 신고(신고자·대상·사유·설명·스냅샷). 스냅샷에는 받은 1:1 쪽지 본문(`target_type='MESSAGE'`, 보낸 사람이 피신고자)도 들어간다(S15P31F104-147, V92). 쪽지 원본이 탈퇴 파기로 지워져도 스냅샷은 남고, 관리자 `COMMUNITY` 신고 대상 상세에서만 보인다 | `content_report` V57·V67·V92 | 후속 | on | 처리 후 1년, 스냅샷은 이의제기 기간 종료 시 파기(PM-010 #1·#2) | 기간 도래 | **정리 작업 없음**(Deferred, G9) | 신고자 연결만 끊음 `deletePersonalData` |
| 신고 판정(대상·결과·콘텐츠 조치·사유 코드·회원에게 보인 사유·내부 메모·처리 관리자 login_id). 회원 칸은 없고 피신고자는 `content_report.target_owner_id`로 이어진다(S15P31F104-105) | `moderation_decision` V105, `content_report.decision_id` | 후속(운영) | on | 신고 기록과 같이 처리 후 1년, 관리자 접근 기록(신고 판정)으로도 1년(PM-010 #1·#6) | 기간 도래 | **정리 작업 없음**(Deferred, 신고 기록과 같이) | 회원 탈퇴와 무관. 내부 메모에 개인정보를 쓰지 않는다(API 문서 안내) |
| 회원 제재(경고·소통 제한: 종류·사유 코드·회원에게 보인 사유·내부 메모·관련 판정·시작·종료·처리 관리자·해제)(S15P31F104-105) | `member_sanction` V105 | 후속(운영) | on | 종료 후 1년(경고는 부과 후 1년), 재위반 판단(90일·1년)에 쓴다(PM-009) | 기간 도래, 탈퇴 파기 | 파기 스케줄러(탈퇴), 기간 정리 작업 없음(Deferred) | 탈퇴 파기 때 `deletePersonalData`가 삭제(PM-009 보존·탈퇴) |
| 챗봇 대화·메시지(질문 원문) | `chatbot_conversation`·`chatbot_message` V1:479·487 | 후속(AI) | 확인 필요(AI `RAG_ENABLED`: example false, 운영 활성화 진행 중) | 활성 회원 상한 `미정(Q4)` | 탈퇴 파기 | 파기 스케줄러 | 삭제 `deletePersonalData` |
| 챗봇 "내 위치" 좌표 | 요청 DTO `ChatbotMessageCreateRequest.java:31`, 장소 질문이면 메모리 이벤트로만 전달(`PlaceSearchOrigin`) | gps | on(장소 질문만 사용) | 원좌표는 저장하지 않음. 약 500m 격자 중심으로 바꾼 값만 Kakao 로컬 장소 검색에 전송. 사용·미사용 사실은 아래 원장에 `CHATBOT_LOCATION`(`USED`/`RECEIVED_UNUSED`)으로 남음 | — | — | 해당 없음 |
| 챗봇 장소 답변(위치 파생: 카카오 장소 ID·이름·주소·좌표, 기준점 종류, 격자 중심 기준 100m 단위 거리, 검색 시각) (S15P31F104-19) | `chatbot_message.places_json` V111, 저장 `ChatbotPlaceAnswerService` | gps·후속(AI) | on(장소 질문 답변만) | 챗봇 대화와 같음(활성 회원 상한 `미정(Q4)`) | 탈퇴 파기 | 챗봇 메시지 행 삭제에 포함 | 삭제(챗봇 대화와 같이) |
| 임장 시작 위치 해시 | `field_visit_start_request.request_fingerprint` V11, 생성 `FieldVisitStartFingerprint.java:19`(좌표 소수 7자리 문자열의 SHA-256, 솔트 없음 → 위치 파생값으로 취급) | gps | on | 세션 종료 후 30일(Q4·Q8 결정, S15P31F104-127). 원장 파기 플래그가 꺼져 있는 동안은 탈퇴 파기까지 | 세션 `ended_at` +30일(원장 파기 작업), 탈퇴 파기 | `LocationLedgerPurgeScheduler`(플래그 `SSABANGPALBANG_LOCATION_LEDGER_PURGE_ENABLED` 기본 false, `LocationLedgerPurgeRepository.deleteEndedStartRequests`), 파기 스케줄러 | 삭제 `deletePersonalData`(`MemberDataPurgeRepository.java:119`) |
| 위치정보 이용·제공사실 확인자료 원장(회원 ID·시각·목적·처리 유형·결과·`studyId`·`fieldSessionId`·동의 스냅샷. **좌표·해시·거리·주소 없음**) (S15P31F104-127) | `location_usage_ledger` V103:15, 기록 `LocationUsageRecorder.java:50`(REQUIRES_NEW). 기록 지점 `FieldVisitStartService.java:488`·`:261`·`:288`, `HomeService.java:36`, `ApartmentService.java:135`, 챗봇 `ChatbotMessageController.java:234`·`:247`(넘기지 않는 위치 `RECEIVED_UNUSED`)·`ChatbotPlaceAnswerService.java:119`(카카오 검색 직전 `USED`, 실패하면 단지 중심으로 검색)·`:94`(답변 실패로 버린 위치 `RECEIVED_UNUSED`) | gps | on(항상, 끄는 설정 없음) | `미정(Q9)`. 설정 `ssabangpalbang.location-ledger.retention-days` 기본 180일은 144 결과 전 잠정값 | `occurred_at <= now() - retention-days`(파기 때 계산) | `LocationLedgerPurgeScheduler`(매시 30분, 1000건, 플래그 기본 false). 트리거 V103:45~53이 UPDATE(항상)와 플래그 없는 DELETE 거부. 플래그는 파기 작업만 켠다. TRUNCATE 트리거는 없다(CD 마이그레이션 가드 허용 형태 밖, 앱 코드에 TRUNCATE 경로 없음. 데모 리셋은 원장도 비운다) | **남김**(Q2=A). 회원 행 익명화 뒤에도 회원 ID로 남고 보존 기간 경과로만 파기 |
| 위치 동의·철회 이력(회원 ID·AGREED/WITHDRAWN·고지 버전·시각) (S15P31F104-127) | `location_consent_event` V103:5, `LocationConsentService`, API `/api/v1/members/me/location-consent` | gps | on(API만, 화면은 125) | 탈퇴 파기까지 | 탈퇴 파기 | 파기 스케줄러 | 삭제 `deletePersonalData`(`MemberDataPurgeRepository.java:125`) |
| 임장 경로 | `field_visit_route`·`field_visit_route_waypoint` V18·V19 | gps | on | 스터디 존속 동안 | — | — | 남김. 단지 좌표로 계산한 스터디 공용 경로라 개인 위치가 아님(`FieldVisitRouteService.java:125`) |
| 임장 궤적(포그라운드 서비스) | 기기 내부만([GPS 선언](../GPS_LOCATION_DECLARATION.md) 1절 #5·2절) | gps | on(앱) | 서버로 보내지 않음. 로그아웃 시 기기에서 삭제 | — | 앱 | 해당 없음 |
| 임장 참여·체크리스트(체류 시간, 개인화 체크리스트 항목·완료 여부) | `field_participant` V1:267, `checklist`·`checklist_item`·`checklist_answer` V1:280~315 | gps | on | 스터디 존속 동안 | — | — | 남김(리포트 근거). 항목 문구가 회원 선호에서 만들어질 수 있음 → **확인 필요**(BE-016에서는 파기 범위 변경 없음) |
| 현장 기록(메모·사진 ID·STT 상태) | `field_record` V1:300 | gps | on | 탈퇴 파기까지(리포트 근거라 행 유지) | 탈퇴 파기 | 파기 스케줄러 | `text_content` NULL + soft delete `deletePersonalData` |
| STT 전사 구간 | `field_record_transcript_segment` V52 | gps | on(`STT_ENABLED=true`) | 탈퇴 파기까지 | 탈퇴 파기 | 파기 스케줄러 | 삭제 `deletePersonalData` |
| STT·사진 작업 원장(ID·상태·코드) | `stt_job`·`stt_job_attempt` V5, `photo_job` V45 | gps | STT on / 사진 작업 off | 유지(개인 내용 없음) | — | — | 남김 |
| 파일 메타(원본 파일명·저장 키·만료 시각) | `file_meta` V1:219 | gps / 후속 | on(`MEDIA_GATEWAY_ENABLED=true`) | `STT_AUDIO`만 업로드 +24h 만료(`MediaMutationService.java:122`, `application.yaml:161`) | 만료, 사용자 삭제, 탈퇴 파기 | 백엔드 → 미디어 게이트웨이 | `original_name` NULL, 용도별 `expires_at`을 파기 시각으로 당김(`deletePersonalData`·`softDeleteContents`) |
| 비식별 사본 메타 | `file_derivative` V43 | 후속 | off(`DEIDENTIFICATION_ENABLED` 미전달) | 원본과 같이 | 원본 삭제 | 파기 스케줄러 | 사본을 원본보다 먼저 지움(`findFilesToErase` 정렬) |
| 채팅 | `chat_message` V1:235, `chat_read_status` V1:245 | 후속 | on | 스터디 존속 동안 | 탈퇴 파기(`deleteContents=true`) | 파기 스케줄러 | `deleteContents=true`면 본문 NULL(`softDeleteContents`:187), 첨부 원본 삭제(`markFilesForErasure`). false면 남고 작성자는 파기 뒤 익명화된 닉네임(`탈퇴회원#…`)으로 보인다. 읽음 상태는 남음 |
| 게시글·댓글·좋아요·첨부 | `post`·`post_comment`·`post_like`·`post_attachment` V1:365~404 | 후속 | on | `deleteContents=false`: 작성자 "탈퇴한 회원"으로 남김 | 탈퇴 파기(`deleteContents=true`) | 파기 스케줄러 | `deleteContents=true`면 soft delete와 **본문을 DB에서도 비움**(BE-016 이번 MR, Q3b). 게시글은 빈 값을 막는 DB 제약(V6 `ck_post_title_not_blank`·`ck_post_content_length`) 때문에 **제목을 "삭제된 글", 본문을 "탈퇴한 회원이 삭제한 글입니다."로 덮어쓰고**(`PURGED_POST_TITLE`·`PURGED_POST_CONTENT` :26~27, `softDeleteContents`:149, 결정2), 댓글 본문은 빈 문자열(:169). **이미 소프트 삭제된 글·댓글도 본문을 비운다**(삭제 시각은 유지). 자동 리포트 게시글은 남김. 신고 대응은 `content_report.snapshot`이 따로 보관 |
| 스터디원 평가 | `member_review`·`member_review_tag` V28·V32·V98 | 후속 | on | 스터디 존속 동안 | 탈퇴 파기 | 파기 스케줄러 | 받은 것 삭제(`deletePersonalData`), 쓴 것은 `deleteContents=true`일 때 삭제(`softDeleteContents`). `deleteContents=false`로 남은 평가는 응답에 작성자가 없다(`MemberReviewItemResponse`). 공개 상태 `status`(PUBLISHED/HIDDEN, V98, S15P31F104-149): 운영자가 숨긴 평가는 목록·요약·새 신고에서 빠지지만 행·원문·작성자 연결은 신고 증거로 그대로 보존한다(물리 삭제는 위 탈퇴 파기만). 신고 스냅샷(`content_report.snapshot`)에는 태그 라벨·좋아요·본문이 남고 작성자는 `target_owner_id`로만 연결된다(관리자 `COMMUNITY` 상세에서만 보임) |
| 아파트 리뷰·작성 대기 | `apartment_review` V78, `apartment_review_pending` V68(본문 없음) | 후속 | on | `deleteContents=false`: 남김 | 탈퇴 파기(`deleteContents=true`) | 파기 스케줄러 | `deleteContents=true`면 `status='DELETED'`와 **본문 NULL**(`softDeleteContents`:201, BE-016 이번 MR, Q3b). **이미 삭제된 리뷰도 본문을 비우고, 기존 `deleted_reason`(AUTHOR·MERGE 등)은 그대로 둔다**(새로 지우는 리뷰만 `WITHDRAWAL`). 작성 대기 행은 남음 |
| 스터디 임장 인증 보정 이력 | `apartment_visit_certification_override` V102(회원 ID·사유·관리자 로그인 ID) | 후속 | on | 관리자 감사 기록으로 남김(탈퇴 유예 파기 단계에서 지우지 않음) | 없음(회원 행은 물리 삭제되지 않아 FK CASCADE도 실행되지 않는다) | 없음 | 사유는 1~500자, **개인정보를 쓰지 않는다**(API 문서 안내). 탈퇴(유예 포함) 회원에게는 새 보정을 받지 않는다. 조회·보정은 `apartment_visit_certification_access_log`(V102, 관리자·대상 회원·단지·IP, 사유·참여 내용 없음)에도 남는다. 인증 자체는 저장하지 않고 참여 기록에서 계산(BE-073, PM-025 #8). 열람·보정 기록은 관리자 접근 기록이라 **1년(PM-010 #6, 2026-11-06 PM-010 담당 이상민 결정, 증빙 열람 기록과 같은 방식)**, 정리 작업 없음(Deferred) |
| 스터디 신청 소개글 | `study_application.intro` V1:184 | gps | on | 탈퇴 파기까지 | 탈퇴 파기 | 파기 스케줄러 | **항상 NULL** `deletePersonalData`:73, 신청 행·상태는 유지 (BE-016 이번 MR, Q3d) |
| 스터디장이 쓴 스터디 제목·소개·목표·공지·일정(모임 장소)·멤버 | `study`·`study_notice`·`schedule`·`study_member` V1:159~207 | gps | on | 스터디 존속 동안 | — | — | **남김(공동 기록, Q3c).** API.md·웹 안내에 고지. 진행 중 스터디는 취소(`MemberDataPurgeService.java:75`) |
| 리포트·근거·공개본·동의 | `report` V1:327, `report_evidence` V1:344, `report_publication` V79·V80 | 후속(AI) | 생성 확인 필요(`REPORT_KAFKA_ENABLED` 기본 false) | 스터디 공동 결과물로 유지 | — | — | 남김(고지됨) |
| RAG 문서(리포트 청크·임베딩) | `apartment_rag_document` V1:514·V35, AI `db.py:105` `_DELETE_INELIGIBLE_REPORT_DOCUMENTS` | 후속(AI) | 확인 필요 | 리포트와 같음 | 리포트 비공개 전환 | AI 색인 CLI | 남김. 색인 전 개인정보 가림 `report_documents.py:273` |
| AI 실행 이력(코드·건수) | `ai_execution_run/attempt/event` V47, `AiExecutionWriter.java:252` | 후속 | on | 1년(2026-11-02 결정, S15P31F104-208). 개인 내용 없음 | 기간 도래 | 정리 작업 미구현(Deferred) | 남김(`member_id`는 익명화된 회원) |
| 관리자 계정·접근 기록(login_id·IP·행위·대상: 로그인·신고 대상 열람. 증빙 열람은 아래 `residence_evidence_access_log`) | `admin_account`·`admin_audit_log` V48, V82 | 후속(운영) | on | 접근 기록 1년(PM-010 #6) | 기간 도래 | **정리 작업 없음**(Deferred, G9) | 회원과 무관 |
| 거주 증빙 원본 메타(회원 ID·업로드 키·최종 키·형식·크기·파기 예약·사유) (S15P31F104-221) | `residence_evidence_file` V88:6, 218 호출 API `ResidenceEvidenceFileService`(`reserveUpload`·`confirmUpload`·`scheduleRetention`·`destroySoon`) | 후속(221·218) | **off**(`SSABANGPALBANG_RESIDENCE_EVIDENCE_ENABLED` 코드 기본 false, 운영 Compose에 키 없음. 운영에 행 없음) | 원본: 승인·반려 확정 후 30일(PM-010 #3, 설정 `retention-after-decision: 30d`). 확인 안 된 업로드는 예약 만료 +24시간(`abandoned-upload-grace`). 파기 뒤 메타 행 보존 `미정(Q13)` | 4종: 확정 +30일(`scheduleRetention`, `RETENTION_EXPIRED`), 신청 취소(`destroySoon`, `CANCELED`), 탈퇴 파기(`MemberDataPurgeRepository.markResidenceEvidenceForDestruction`, `MEMBER_PURGED`), 업로드 미확인(`UPLOAD_ABANDONED`) | `ResidenceEvidenceDestructionScheduler`(10분 주기, 100행, `FOR UPDATE SKIP LOCKED`, 플래그 `SSABANGPALBANG_RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED` 기본 false) → 게이트웨이 delete(업로드 키, 최종 키). 실패 행은 다음 주기 재시도 | `deletePersonalData`가 예약: 탈퇴 파기 시 `destroy_after = LEAST(COALESCE(destroy_after, now), now)`. 기존 예약이 없거나 now보다 늦으면 파기 시각을 now로 당기고 사유를 `MEMBER_PURGED`로 바꾼다. 기존 예약이 더 이르면 시각·사유를 그대로 둔다. 원본 삭제는 위 파기 작업(꺼져 있으면 예약만). 행은 `DESTROYED`로 남음 |
| 증빙 열람 기록(admin_account_id·login_id·행위 `EVIDENCE_VIEWED`/`EVIDENCE_VIEW_DENIED`·증빙 ID·IP) (S15P31F104-221) | `residence_evidence_access_log` V88:45, `ResidenceEvidenceAuditRecorder`. 서명 URL·객체 키는 저장하지 않음 | 후속(운영) | off(기능이 꺼져 있으면 기록 없음) | 1년(PM-010 #6, 관리자 접근 기록), 월 1회 점검 | 기간 도래 | **정리 작업 없음**(Deferred, 2027-10 전 구현. 221 Q6) | 회원과 무관 |
| 위치 원장 열람 기록(admin_account_id·login_id·행위 `LOCATION_LEDGER_VIEWED`/`LOCATION_LEDGER_VIEW_DENIED`·대상 회원 ID·IP) (S15P31F104-127) | `location_ledger_view_audit` V103:66, `LocationLedgerAuditRecorder`(REQUIRES_NEW). 원장 내용은 저장하지 않음 | 후속(운영) | on(지정 관리자 목록이 비어 있으면 거부 기록만) | 1년(PM-010 #6, 관리자 접근 기록), 월 1회 점검 | 기간 도래 | **정리 작업 없음**(Deferred) | 회원과 무관(관리자 행위 기록이라 탈퇴 파기에서 지우지 않음. `target_member_id`는 FK 없음) |
| 사업자 계정(상호·사업자번호·담당자 이름·전화·이메일) | `business_account` V49·V50(담당자 열), soft delete V51 | 후속(BM, 관리자 입력) | on | `미정(Q7)` | 업체 삭제 | 관리자 | 회원과 무관 |
| BM 광고 사진·분양·중개·파트너·매물 | V54~V60, V76·V77, `BmPhotoCleanupScheduler.java:15` | 후속(BM) | on(관리자) | 광고 운영 기간 | 사진 정리 의도 기록 | 백엔드(10분 주기) | 개인 회원 자료 아님 |
| BM 문의 | `bm_inquiry`·`bm_inquiry_action` V94 ([BE-040](../requirements/BE-040.md)) | 후속(172) | 기본 off(정책·정리·키·운영 승인 설정 필요) | 미처리 30일, 증빙 Q8 미정 | 종료/탈퇴 원본 파기, 미전달 만료 | `InquiryExpiryScheduler` (cleanup-enabled 기본 false) | `MemberDataPurgeRepository` 연락처 NULL·종료·업체 삭제 후속. 증빙은 승인 스냅샷 기간, 미확인 업체 삭제는 최소 상태 보류 |
| 서비스·BM 지표 | `service_metric_consent`·`service_metric_event` V93 ([BE-018](../requirements/BE-018.md)) | 후속(64) | 기본 off(동의/보존 기간/수집·정리 승인 필요) | 승인 설정 전 미정, 기간 후 삭제 | 동의 철회·탈퇴·만료 | 철회 API·회원 파기·`MetricsExpiryScheduler`(cleanup-enabled 기본 false) | 원문/자유 속성 없음. 동의·이벤트 삭제, 집계에 재반영 |
| 사업자 성과·조회 권한 | `business_performance_event`·`business_metric_viewer`·`business_metric_grant_audit` V95 ([BE-041](../requirements/BE-041.md)) | 후속(173) | 수집/정리 기본 off, grant 기본 없음 | 성과는 승인 지표 기간, 관리자 권한 변경 감사 1년 | 지표 동의 철회·탈퇴·만료 | 철회 API·회원 파기·`PerformanceExpiryScheduler` | 성과/조회 grant DELETE, 감사의 대상 회원 연결 NULL, 원장에서 재집계 |

### 2-2. 저장소·캐시·메시지

| 자료 | 위치(근거) | 단계 | 활성 | 보존 기간 | 파기 트리거 | 처리 주체 |
| --- | --- | --- | --- | --- | --- | --- |
| 사진·음성·채팅 이미지·게시 첨부 원본 | S3(미디어 게이트웨이 Lambda, 저장소 밖), `MediaGatewayClient.java` | gps / 후속 | on | 사용자 삭제 또는 `file_meta.expires_at`까지 | 사용자 삭제, 탈퇴 파기(`MemberDataPurgeScheduler.eraseFiles`:51, 100건/시, 실패 시 다음 시각 재시도), STT 성공 후 정리(`SttResultHandler.java:94`) | 백엔드 → 게이트웨이 |
| STT 음성 원본(실패·미요청) | 같음, `file_usage='STT_AUDIO'` | gps | on | 업로드 +24h | `expires_at` 경과 + 진행 중(`PENDING`·`PROCESSING`) STT 작업 없음 | `SttAudioExpiryScheduler` (BE-016 이번 MR, Q11, 기본 10분 주기, 게이트웨이 실패 시 다음 주기 재시도). 그 전에는 만료 후에도 남았음(G7) |
| 거주 증빙 원본(S15P31F104-221) | S3 `residence-evidence/` prefix, 게이트웨이 purpose `RESIDENCE_EVIDENCE` + 전용 토큰 `RESIDENCE_EVIDENCE_GATEWAY_TOKEN`([계약](../../contracts/residence-evidence-storage-v1.md)). 회원 미디어(`file_meta`·`/api/v1/media`)와 분리 | 후속(221·218) | **off** | 2-1절 `residence_evidence_file` 행과 같음 | 같음 | 파기 작업 → 게이트웨이. SSE-KMS·버전 만료·복제는 게이트웨이 담당 확인 필요(계약 요청 항목 4·7) |
| S3 버전 관리·수명주기 규칙 | 게이트웨이 계정 설정(저장소 밖) | gps / 후속 | 확인 필요 | 확인 필요 | — | 게이트웨이 담당(Deferred) |
| Refresh Token | Redis `auth:refresh:{memberId}` `RefreshTokenStore.java:19` | core | on | 30일(`application.yaml:114`) | 로그아웃, 탈퇴 접수·파기(`revokeAll`, `MemberWithdrawalService.requestWithdrawal`) | 백엔드 |
| 비밀번호 재설정 코드·쿨다운·시도 | Redis `auth:password-reset:*` `PasswordResetCodeStore.java:21~24` | core | on | TTL(코드 10분) | TTL | Redis. 키에 이메일 원문(Deferred: 해시 키) |
| 소셜 가입 임시 토큰 | Redis `auth:social-signup:{sha256}` `SocialSignupTokenStore.java:19` | core | on | TTL | TTL | Redis |
| 웹 계정 삭제 OAuth state·확인 토큰 | Redis `account-deletion:*` `WebSocialAccountDeletionService.java:37~40` | core | on | 10분, 사용 시 즉시 삭제 | TTL·`getAndDelete` | Redis |
| 공개 API 속도 제한(경로+IP) | Redis `rate-limit:public:{uri}:{ip}` `PublicEndpointRateLimitFilter.java:33,62` | core | on | 1분 | TTL | Redis |
| 신고 속도 제한 | Redis `rate-limit:content-report:{memberId}` `ContentReportRateLimiter.java:19` | 후속 | on | 1시간 | TTL | Redis |
| 관리자 세션·로그인 실패 | Redis `admin:session:{sha256}` `AdminSessionStore.java:28`, `admin:login-failure:{loginId}` `AdminLoginFailureStore.java:16` | 후속(운영) | on | 유휴·절대 만료 TTL, 잠금 시간 | TTL | Redis |
| AI STT 결과 캐시(전사 원문 포함) | Redis `stt:attempt:{sttId}:{attemptNo}:result` `config.py:218~222` | gps | on | 7일(604800초) | TTL | Redis. **탈퇴 파기와 무관하게 최대 7일 남음**(G11, 고지로 처리) |
| AI 사진 작업 결과 캐시 | Redis `photo-job:attempt:*` `config.py:361~365` | 후속 | off | 7일 | TTL | Redis |
| Redis 영속화 | `redis-server --appendonly yes` (`docker-compose.prod.yml:38~43`) | 공통 | on | 위 TTL을 따름(AOF 디스크 사본) | TTL·재작성 | Redis |
| Kafka STT 요청·결과(objectKey, 전사 `textContent`) | `field-visit.stt.*.v1` (`application.yaml:221~224`), 토픽 retention 명시 없음 | gps | on | 브로커 기본값(**확인 필요**, `retentioncheck`가 `retention.ms` 출력) | 보존 기간 경과 | Kafka |
| Kafka 리포트 요청·DLT | `REPORT_KAFKA_RETENTION_MS` 604800000 (`docker-compose.prod.yml:139~140`) | 후속 | off | 7일 | 보존 기간 경과 | Kafka |
| 홈 날씨 캐시(좌표 소수 3자리, 회원 무관) | Caffeine `HomeWeatherService.java:155~168` | gps | on | 메모리 15분~1시간 | 만료 | 백엔드 |
| 기기 저장(토큰·궤적) | 앱 SecureStore·모듈 상태 | core / gps | on | 로그아웃 시 궤적 삭제(GPS 선언 2절) | 로그아웃 | 앱 |

### 2-3. 탈퇴 파기 범위 요약 (이번 MR 이후)

| 구분 | 항목 |
| --- | --- |
| 탈퇴 접수 즉시 | Refresh Token 전체 폐기, FCM 토큰 삭제, 대기 신청 `REJECTED`, 일반 멤버 `REMOVED` |
| 14일 뒤 파기(항상) | 거주 증빙 원본 파기 예약(S15P31F104-221, 기능 운영 비활성이라 현재 대상 없음), 계정 익명화, 소셜 계정·선호·관심·팔로우·차단·받은 알림·FCM 토큰 삭제, **탈퇴자가 actor인 `MEMBER_FOLLOWED`·`STUDY_APPLICATION_SUBMITTED` 알림 삭제**(BE-016 이번 MR), 챗봇 대화, 임장 시작 위치 해시, 위치 동의 이력(S15P31F104-127), 받은 스터디원 평가, 회원 제재 기록(S15P31F104-105), 전사 구간 삭제, 현장 기록 본문 비움, **스터디 신청 소개글 NULL**(BE-016 이번 MR), 파일명 비움, 사진·음성 원본 삭제, 신고자 연결 끊기, 스터디장인 진행 중 스터디 취소 |
| 14일 뒤 파기(`deleteContents=true`일 때만) | **보낸 쪽지 삭제**(BE-016 이번 MR), 게시글(자동 리포트 제외)·댓글·아파트 리뷰 삭제 처리와 **본문 비움, 게시글 제목 고정 문구로 덮어쓰기**(BE-016 이번 MR, 이미 소프트 삭제된 글·댓글·리뷰 포함, 삭제된 리뷰의 기존 `deleted_reason` 유지), 채팅 본문 비움, 쓴 스터디원 평가 삭제, 채팅 이미지·게시 첨부 원본 삭제 |
| 남는 것 | `deleteContents=false`인 게시글·댓글·아파트 리뷰(작성자 "탈퇴한 회원"), 채팅·보낸 쪽지(작성자는 파기 뒤 익명화된 닉네임 `탈퇴회원#…`, 유예 14일 동안은 기존 닉네임), 쓴 스터디원 평가(작성자 비노출), 스터디장이 쓴 스터디 제목·소개·공지·모임 장소(공동 기록), 임장 리포트·공개본, 임장 경로, STT·사진 작업 행, AI 실행 이력, 신고 기록(신고자 연결 없음, 처리 후 1년), 탈퇴 원장, 위치정보 이용 기록 원장(좌표 없음, 보존 기간 `미정(Q9)` 경과로만 파기, S15P31F104-127 Q2=A) |
| 파기 후에도 일정 기간 남는 사본 | DB 덤프(최대 30일, 복원 검증된 최신 덤프 1개는 다음 백업이 생길 때까지 유지, 4-2절), AI STT 결과 캐시(최대 7일), Kafka STT 토픽(브로커 보존 기간), app·ai 로그(내부 ID만), nginx 로그(IP·UA). 로그 30일은 잠정 목표로 기간 보장 아님(4-1절) |
| 원장 없는 탈퇴 회원 | BE-016 배포 뒤 운영에서 사람이 backfill SQL을 1회 실행해 `PENDING` 원장을 만든다(`requested_at`=탈퇴 시각, +14일, Q5). 파기 기한이 이미 지났고 플래그가 켜져 있으므로 SQL을 커밋한 뒤 첫 정각 실행에서 파기된다. 절차는 [F104_CD_RECOVERY_STATUS.md](../ops/F104_CD_RECOVERY_STATUS.md) 8-1-1 |

고지 위치: [API.md](../API.md) "회원 탈퇴" 처리 기준, 웹 `/account/delete`(`AccountDeletionPageController.DELETION_NOTICE`:44~62, 폼·소셜 확인 화면 공통. 위치정보 이용 기록 원장 한 줄 :59, S15P31F104-127),
앱 `settings.tsx:836~858`(앱 문구 갱신은 Deferred, frontend. 원장 안내 한 줄은 gps 트랙 전용으로 127에서 추가), 개인정보처리방침(124).

## 3. 외부 전송·수탁 (124 위탁·국외 이전 입력)

| 수신자 | 보내는 자료(근거) | 단계 | 활성 | 124 확인 사항 |
| --- | --- | --- | --- | --- |
| Kakao·Naver OAuth | 인가 코드 → 소셜 ID·이메일 수신 | core | on | 제3자 제공 아님(이용자가 직접 인증). 처리방침 수집 경로에 기재 |
| SMTP(`MAIL_HOST`) | 이메일 주소, 비밀번호 재설정 코드 | core | on | 수탁자명·국외 여부 확인 필요 |
| AWS(S3·Lambda, ap-northeast-2) | 사진·음성·채팅 이미지·게시 첨부 원본 | gps / 후속 | on | 수탁. 버전 관리·복제 확인 필요(2-2절) |
| AWS(같은 게이트웨이, `residence-evidence/` prefix) | 거주 증빙 원본(S15P31F104-221·218) | 후속 | **off**(운영 비활성) | 수탁. 전용 토큰·SSE-KMS·버전 만료 확인 필요([계약](../../contracts/residence-evidence-storage-v1.md)) |
| OpenAI Whisper(`STT_PROVIDER=openai`, `.env.prod.example:209~211`) | 음성 원본 | gps | on | 국외 이전(미국) 여부·수탁자 보존 기간 확인 필요 |
| SSAFY GMS → Google Gemini(`GMS_GEMINI_ENDPOINT_URL`, `.env.prod.example:63`) | 체크리스트 개인화 입력, 챗봇 질문, 리포트 입력(현장 기록 텍스트) | 후속(AI) | 일부 on | 국외 이전·수탁 관계(SSAFY 경유) 확인 필요 |
| Firebase FCM | 알림 제목·본문(채팅 미리보기 포함 `ChatMessagePushListener.java:112~120`), 토큰 | gps | 확인 필요 | 국외 이전 확인 필요 |
| Open-Meteo·Kakao 로컬·기상청 | 홈 위치 좌표(`HomeController.java:65~77`) | gps | on | 회원 식별자 없이 좌표만. 위치정보 제공 해당 여부는 127·144 결과 |
| Kakao 웹 검색(AI) | 챗봇 재작성 질의 | 후속 | off(`WEB_SEARCH_PROVIDER=none`, example) | 켤 때 다시 검토 |
| Mapbox | SDK 텔레메트리 | core | 확인 필요 | `미정(Q12)`, Deferred(FE·124) |

## 4. 로그·백업·캐시

### 4-1. 서버·SDK 로그

보존 기간: **30일은 잠정 목표(Q2)이며 기간 보장이 아니다.** 현재 회전은 크기 기준(app·ai·redis·kafka 10MB×5)이라 로그 양에 따라
30일보다 짧거나 길게 남을 수 있고, PostgreSQL·nginx는 회전 설정을 아직 확인하지 못했다. 일반 로그에 적용할 법령은 Dani 확인 필요.
개인정보취급자 접속기록 1년은 `admin_audit_log`(로그인·신고 대상 열람), `residence_evidence_access_log`(증빙 열람·거부, S15P31F104-221 Q6에서 별도 테이블로 결정), `location_ledger_view_audit`(위치 원장 열람·거부, S15P31F104-127, 같은 이유로 별도 테이블), `apartment_visit_certification_access_log`(임장 인증 열람·보정, S15P31F104-215), `moderation_decision`(신고 판정, S15P31F104-105) 다섯 곳에 적용한다(PM-010 #6). 점검·정리 대상도 이 다섯 테이블이다. 이번 작업에서 로그 회전 설정은 바꾸지 않았고,
`retentioncheck`가 현재 설정을 출력한다.

| 로그 | 위치(근거) | 담기는 값 | 현재 회전 |
| --- | --- | --- | --- |
| app(Spring) stdout | `application-prod.yaml:87~90` INFO, `docker-compose.prod.yml:291~295` json-file | memberId 등 내부 ID, 예외 클래스. 탈퇴 접수 한 줄(memberId·withdrawalId·channel, `MemberWithdrawalService.logAcceptedAfterCommit`:133, 호출 :120). DB 예외는 클래스·SQLState만 남김(`DatabaseFailureLogging`, BE-016 이번 MR). 적용 범위는 전역 예외 처리기(`GlobalExceptionHandler`), 채팅 예외 처리기(`ChatMessageExceptionHandler`), 탈퇴 파기 스케줄러 `MemberDataPurgeScheduler.purgeSafely`(:65·70, 결정4)이고, 같은 스케줄러의 `eraseFiles` 실패 로그는 fileId·예외 클래스만 남긴다(:51·57). 그 밖에서 직접 남기는 예외 로그에는 적용되지 않는다 | 10MB×5(크기 기준) |
| ai(FastAPI) stdout | `main.py:32~35`, `docker-compose.prod.yml:440~444` | 상태·건수. httpx 요청 URL(서명 URL)과 챗봇 검색어 원문은 남기지 않음(T7, BE-016 이번 MR) | 10MB×5(크기 기준) |
| redis·kafka stdout | `docker-compose.prod.yml:62~66`, `:119~123` | 서버 상태 | 10MB×5 |
| PostgreSQL 서버 로그 | 컨테이너 stdout. Compose에 `logging` 지정 없음(`docker-compose.prod.yml:4~32`) | 오류 시 DETAIL에 값이 들어갈 수 있음 | Docker 데몬 기본값 **확인 필요**(`retentioncheck`가 LogConfig·`log_statement` 출력) |
| nginx access/error | `ssabangpalbang.conf:6~9`(`ssabang_safe`: `$uri`만, 쿼리 제외), `:22~23` | IP·경로·UA | 호스트 logrotate **확인 필요**(`retentioncheck`가 `/etc/logrotate.d/nginx` 출력) |
| 관리자 접근 기록 | `admin_audit_log` | login_id·IP·행위·대상 | 1년(PM-010 #6), 정리 작업 없음 |
| 증빙 열람 기록(S15P31F104-221) | `residence_evidence_access_log` | admin ID·login_id·행위·증빙 ID·IP | 1년(PM-010 #6), 정리 작업 없음(Deferred). 월 1회 건수는 `retentioncheck` `EVIDENCE_VIEWS_LAST_31D`·`EVIDENCE_VIEW_DENIALS_LAST_31D` |
| 위치 원장 열람 기록(S15P31F104-127) | `location_ledger_view_audit` | admin ID·login_id·행위·대상 회원 ID·IP | 1년(PM-010 #6), 정리 작업 없음(Deferred). 최근 31일 거부 건수는 `retentioncheck` `LOCATION_LEDGER_VIEW_DENIALS_LAST_31D` |
| 임장 인증 열람·보정 기록(S15P31F104-215) | `apartment_visit_certification_access_log` | admin ID·login_id·행위·대상 회원·단지·IP | 1년(PM-010 #6, 2026-11-06 결정), 정리 작업 없음(Deferred) |
| 신고 판정 기록(S15P31F104-105) | `moderation_decision` | admin ID·login_id·대상·결과·조치·사유 | 1년(PM-010 #1·#6), 정리 작업 없음(Deferred) |
| CD·ops 출력 | `infra/cd/ops/lib.sh` `mask` | 마스킹된 값, 건수 | 운영자 PC·호스트 파일 |
| 앱 SDK | Mapbox(`package.json:41` `@rnmapbox/maps` 10.3.5), expo-notifications(core 끔). 크래시·분석 SDK 없음 | Mapbox 텔레메트리 | `미정(Q12)` |

app·ai 로그에 남겨도 되는 값은 내부 ID(memberId, studyId, reportId, sttId 등), 상태·에러 코드, 예외 클래스명, 건수·길이뿐이다.
이메일·전화·정확 좌표·질문/전사 원문·토큰·서명 URL·재설정 코드는 남기지 않는다. 거주 증빙(221) 로그는 fileId·상태·오류 코드·게이트웨이 위반 규칙 이름·HTTP 상태·예외 클래스명·건수만 남기고, 서명 URL·업로드 URL·요청 헤더 값·객체 키·토큰은 남기지 않는다. nginx 접근 로그는 이 규칙의 예외로 IP·UA·경로를
담는다(쿼리 제외). PostgreSQL 서버 로그는 오류 DETAIL에 행 값이 들어갈 수 있다.

### 4-2. 백업

| 대상 | 위치(근거) | 보존 기간 | 정리 방식 | 처리 주체 |
| --- | --- | --- | --- | --- |
| 배포 전 DB 덤프 | `$CFG/cd/db-auto-bootstrap-*/pre-migration.dump`, `$CFG/cd/db-rehearsal-*/production.dump`, `$CFG/cd/ops-228/rehearsal-*/prod-*.dump`(+`.sha256`). 목록은 `envcheck.sh:91`, `retentioncheck` | **30일(Q1, S15P31F104-230 develop 기준).** 단 복원 검증된 가장 최신 덤프 1개는 나이와 관계없이 다음 백업이 생길 때까지 보호. 검증된 덤프가 하나도 없으면 아무것도 지우지 않음 | `infra/backup/f104-backup-retention`: 운영 `/etc/cron.daily/f104-backup-retention`로 매일 실행, 30일 지난 덤프 폴더 삭제. 운영 설치·적용 결과는 [BE-031.md](../requirements/BE-031.md) 백업 절(2026-10-29 적용 기록) 근거 | cron(root), 담당 이상민(S15P31F104-230) |
| 수동 백업 도구 덤프 | `backup-postgres.sh`가 만든 `BACKUP_DIR` 파일 | 30일(Q1과 같은 원칙) | `f104-backup-retention` 대상이 아님. 실제 실행 기록 없음(INF-007), 만들면 손으로 정리 | 운영자 |
| 거주 증빙 원본(S15P31F104-221) | 저장소 `residence-evidence/`. **DB 덤프에는 `residence_evidence_file` 메타데이터만**(PM-010 #10) | 원본은 2-1절 기한(확정 +30일 등). 덤프의 메타 행은 덤프 30일(Q1) | 파기 작업이 저장소 원본 삭제. 덤프 복원 뒤 재파기는 [INF-007_OPERATIONS.md](../INF-007_OPERATIONS.md#after-restoring-a-database-dump) 8단계 | 백엔드 파기 작업, 게이트웨이 담당 |
| S3 버전·복제 | 게이트웨이 계정(저장소 밖) | 확인 필요 | — | 게이트웨이 담당 |

- DB 덤프에는 회원 자료가 들어 있다. 탈퇴 파기된 자료는 그 시점 이전 덤프에 남고, 덤프가 정리될 때 함께 사라진다.
  백업에서도 바로 지워졌다고 고지하지 않는다(123 인수 조건).
- 덤프는 최대 30일 남는다. 예외로 복원 검증된 가장 최신 덤프 1개는 30일이 지나도 다음 백업이 생길 때까지 남는다(복구 지점 보호).
  정리는 `f104-backup-retention`이 매일 하고(BE-031 백업 절), `retentioncheck`가 `DUMPS_OLDER_THAN_30D`, cron 설치 여부, 마지막
  실행 요약을 보여 준다.
- 저장소 원본(사진·음성·증빙)은 DB 덤프에 들어가지 않는다. 덤프에는 `file_meta`·`residence_evidence_file` 메타데이터만 있다(PM-010 #10).
- 복원 후 재파기 절차: [INF-007_OPERATIONS.md "Backup retention·복원 후 재파기"](../INF-007_OPERATIONS.md#backup-retention복원-후-재파기).

### 4-3. 파기 후에도 남을 수 있는 사본 (124 고지 입력)

| 사본 | 남는 기간 | 근거 |
| --- | --- | --- |
| DB 덤프 | 최대 30일. 복원 검증된 최신 덤프 1개는 다음 백업이 생길 때까지 유지 | 4-2절 |
| AI STT 결과 캐시(전사 원문) | 7일 | `config.py:218~222` |
| Kafka STT 토픽(objectKey·전사) | 브로커 보존 기간(확인 필요) | 2-2절 |
| app·ai 로그(내부 ID만) | 30일 잠정 목표. 현재 크기 기준 회전(10MB×5)이라 기간 보장 아님 | 4-1절 |
| nginx 접근 로그(IP·UA·경로) | 30일 잠정 목표. 호스트 logrotate 확인 필요 | 4-1절 |
| Redis AOF | 각 키 TTL | 2-2절 |

## 5. 계약

124·127·172·221이 이 절의 값을 그대로 쓴다. 열은 스펙 Contracts의 정의를 따른다.

| 자료 | 단계 | 보존 기간 | 파기 트리거 | 파기 방법 | 처리 주체 | 백업 처리 | 고지 위치 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 계정 식별정보(이메일·닉네임·비밀번호 해시·연령대·동의) | core | 탈퇴 요청 후 14일 | 원장 `purge_scheduled_at` 도래 | 익명화(행 유지) | 파기 스케줄러 | 덤프 최대 30일(복원 검증된 최신 1개는 다음 백업까지 유지), 덤프 정리 시 소멸. 복원 시 재파기(4-2절) | API.md, 웹 `/account/delete`, 앱 설정, 처리방침 |
| 소셜 계정·선호·관심·팔로우·차단·받은 알림 | core / gps / 후속 | 탈퇴 파기까지. 받은 알림의 활성 회원 상한 `미정(Q4)` | 같음 | 행 삭제 | 파기 스케줄러 | 같음 | 같음 |
| 탈퇴자가 actor인 팔로우·신청 알림 | 후속 | 탈퇴 파기까지 | 같음 | 행 삭제 (BE-016 이번 MR) | 파기 스케줄러 | 같음 | API.md, 웹 |
| 보낸 쪽지 | 후속 | `deleteContents=true`: 탈퇴 파기까지. false: 받은 회원 쪽에 남음(`미정(Q4)`) | 같음 | 행 삭제(true) / 남김, 발신자는 익명화된 닉네임 `탈퇴회원#…`(false) | 파기 스케줄러 | 같음 | API.md, 웹 (앱은 Deferred) |
| FCM 토큰 | gps | 기기 등록 동안 | 로그아웃, 탈퇴 접수 | 행 삭제 | 백엔드 | 같음 | API.md |
| 챗봇 대화 | 후속 | 탈퇴 파기까지, 활성 회원 상한 `미정(Q4)` | 탈퇴 파기 | 행 삭제 | 파기 스케줄러 | 같음 | API.md, 웹, 앱 |
| 임장 기록 본문·전사·사진·음성 원본 | gps | 탈퇴 파기까지. 음성 원본은 업로드 +24h | 탈퇴 파기, 음성 만료 | 본문 NULL·soft delete, 전사 삭제, 원본은 게이트웨이 삭제 | 파기 스케줄러, `SttAudioExpiryScheduler`(BE-016 이번 MR) | DB 덤프엔 메타데이터만. 원본은 저장소 수명주기(확인 필요). STT 캐시 최대 7일 | API.md, 웹, 앱 |
| 임장 시작 위치 해시 | gps | 세션 종료 후 30일(Q8, 원장 파기 플래그를 켠 뒤), 탈퇴 시 파기 | 세션 `ended_at` +30일, 탈퇴 파기 | 행 삭제 | `LocationLedgerPurgeScheduler`(기본 꺼짐), 파기 스케줄러 | 덤프 30일 | API.md, GPS 선언 4-3 |
| 게시글·댓글·아파트 리뷰 | 후속 | false: 남김(작성자 "탈퇴한 회원"). true: 탈퇴 파기까지 | 탈퇴 파기(true) | soft delete + 본문 비움, 게시글 제목 고정 문구, 이미 삭제된 행 포함 (BE-016 이번 MR) | 파기 스케줄러 | 덤프 30일 | API.md, 웹, 앱 |
| 채팅·쓴 스터디원 평가 | 후속 | false: 남김(채팅 작성자는 익명화된 닉네임 `탈퇴회원#…`). true: 탈퇴 파기까지 | 탈퇴 파기(true) | 채팅 본문 NULL, 평가 삭제, 첨부 원본 삭제 | 파기 스케줄러 | 덤프 30일 | API.md, 웹, 앱 |
| 스터디 신청 소개글 | gps | 탈퇴 파기까지 | 탈퇴 파기 | NULL (BE-016 이번 MR) | 파기 스케줄러 | 덤프 30일 | API.md, 웹 |
| 스터디장이 쓴 스터디 제목·소개·공지·모임 장소 | gps | 스터디 존속 동안(공동 기록) | — | 남김 | — | — | API.md·웹에 "공동 기록이라 남는다" |
| 임장 리포트·공개본 | 후속 | 스터디 공동 결과물로 유지 | — | 남김 | — | — | API.md, 웹, 앱 |
| 신고 기록 | 후속 | 처리 후 1년. 스냅샷은 이의제기 기간 종료 시 | 기간 도래, 탈퇴 시 신고자 연결 끊기 | 정리 작업 미구현(Deferred) | 백엔드(예정) | 덤프 30일 | 웹("처리 후 1년"), 처리방침 |
| 관리자 접근 기록(`admin_audit_log`. 증빙 열람은 아래 "증빙 열람 기록" 행) | 후속(운영) | 1년 | 기간 도래 | 정리 작업 미구현(Deferred) | 백엔드(예정) | 덤프 30일 | 처리방침(개인정보취급자) |
| AI 실행 이력(`ai_execution_run/attempt/event`, S15P31F104-208) | 후속 | 1년(2026-11-02 결정) | 기간 도래 | 정리 작업 미구현(Deferred). 탈퇴 시 `member_id`는 익명화된 회원 행을 가리킴 | 백엔드(예정) | 덤프 30일 | 확인 필요(124 처리방침에 AI 운영 기록 항목 포함 여부) |
| 거주 증빙 원본 | 후속(221 기반, 218 제출) | 승인·반려 확정 후 30일 | 확정 +30일, 신청 취소, 탈퇴 파기, 업로드 미확인(+24시간) | 저장소 원본 삭제(업로드 키·최종 키), 행은 `DESTROYED` | `ResidenceEvidenceDestructionScheduler`(플래그 `SSABANGPALBANG_RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED`), 218이 `scheduleRetention`·`destroySoon` 호출. **운영 비활성**(`SSABANGPALBANG_RESIDENCE_EVIDENCE_ENABLED=false`) | DB 덤프엔 메타데이터만(`residence_evidence_file`), 원본은 저장소 수명주기. 복원 뒤 재파기(INF-007) | 처리방침, 증빙 동의 화면(219·220) |
| 실명 결과 | 후속(217·218) | 미연결10분, 연결 후 최초 심사 확정+30일 | 만료·확정+30일·취소·기존 회원 파기 | AES-GCM 암호문 제거/요청 삭제 | 217 `IdentityVerificationFlow` 및 cleanup. 218이 소비·확정·취소 hook 호출 | 요청 데이터 제외, 복원 후 재인증(위 현행 보완) | 처리방침·거주 인증 동의 |
| 거주 인증 심사 결과·배지(V109) | 후속(218) | 배지 유효 기간 + 1년(PM-010), 탈퇴 시 파기 | 탈퇴 최종 파기 | 행 삭제(이력·연결 CASCADE). +1년 정리 작업 미구현(Deferred, 2027-10 전) | `MemberDataPurgeRepository.deletePersonalData` | 덤프 30일 | 처리방침, 거주 인증 동의 화면(219) |
| 증빙 열람 기록 | 후속(운영, 221) | 1년(PM-010 #6), 월 1회 점검 | 기간 도래 | 정리 작업 미구현(Deferred, 2027-10 전) | 백엔드(예정) | 덤프 30일 | 처리방침(개인정보취급자) |
| 위치 원장 열람 기록(`location_ledger_view_audit`) | 후속(운영, 127) | 1년(PM-010 #6) | 기간 도래 | 정리 작업 미구현(Deferred) | 백엔드(예정) | 덤프 30일 | 처리방침(개인정보취급자) |
| 사업자 담당자 연락처 | 후속(BM) | `미정(Q7)` | 업체 삭제 | 미정 | 관리자 | 덤프 30일 | 처리방침(해당 시) |
| BM 문의 원본 | 후속(172) | 미처리 30일, 목적 달성·취소·철회 시 삭제 | 5-3절 | 172 구현 | 172 구현 | 덤프 30일 | 문의 동의 화면, 처리방침 |
| BM 문의 동의·전달 증빙 | 후속(172) | `미정(Q8)` | 미정 | 미정 | 172 구현 | 덤프 30일 | 같음 |
| 위치정보 이용·제공사실 확인자료(`location_usage_ledger`) | gps(127) | `미정(Q9)`. 설정 기본 180일은 144 결과 전 잠정값(`SSABANGPALBANG_LOCATION_LEDGER_RETENTION_DAYS`) | `occurred_at <= now() - retention-days`(파기 때 계산, 값을 바꾸면 기존 행에도 바로 적용). 탈퇴는 트리거가 아님(Q2) | 행 삭제(파기 트랜잭션에서만 `SET LOCAL ssabangpalbang.location_ledger_purge='on'`, 실행당 1000건) | `LocationLedgerPurgeScheduler`, 플래그 `SSABANGPALBANG_LOCATION_LEDGER_PURGE_ENABLED` **기본 false(운영 꺼진 채 배포)** | 덤프 30일. 복원 뒤에는 다음 파기 실행이 기간 지난 행을 다시 지운다(플래그가 켜져 있을 때) | 웹·앱(gps) 탈퇴 안내 한 줄, API.md, GPS 선언 4-3, 위치기반서비스 약관(해당 시) |
| 위치 동의·철회 이력(`location_consent_event`) | gps(127) | 탈퇴 파기까지 | 탈퇴 파기 | 행 삭제 | 파기 스케줄러 | 덤프 30일 | API.md, 동의 화면(125) |
| 탈퇴 원장 | core | `미정(Q10)` | — | — | — | 덤프 30일 | — |
| 서버 로그(app·ai·nginx) | 공통 | 30일 잠정 목표(Q2). 현재 크기 기준 회전(10MB×5)이라 기간 보장 아님 | 회전 | 로그 회전(설정 변경은 후속) | 운영자 | 해당 없음 | 처리방침(접속 로그) |
| DB 덤프 | 공통 | 30일(Q1). 복원 검증된 최신 덤프 1개는 다음 백업이 생길 때까지 보호 | 생성 +30일 | 덤프 폴더 삭제(`infra/backup/f104-backup-retention`, cron.daily) | 운영 cron(S15P31F104-230) | — | 처리방침 백업 문구, 웹·앱 탈퇴 안내 |
| Redis 단기 키·AI STT 결과 캐시 | core / gps | 각 TTL(STT 결과 7일) | TTL | 자동 만료 | Redis | AOF는 TTL을 따름 | 처리방침(STT 캐시 최대 7일) |

### 5-1. 124 개인정보처리방침 (Dani)

- 수집 항목: 2-1·2-2절 "자료" 열. core만 수집하는 항목과 gps·후속 항목을 단계 열로 나눈다.
- 보유 기간·파기 시점: 위 표 "보존 기간"·"파기 트리거". `미정(Q#)` 항목은 7절 결정 뒤 채운다.
- 파기 방법: 전자 파일은 행 삭제·값 비움·익명화, 저장소 원본은 게이트웨이 삭제.
- 위탁·국외 이전: 3절 표. "124 확인 사항" 열을 처리방침 작성 때 확인한다.
- 백업 문구: 웹·앱 고지와 같은 "지운 정보도 운영 백업에는 최대 30일(복구용 최신 백업 1개는 다음 백업이 생길 때까지) 남았다가
  지워져요."를 기준으로 한다([BE-031.md](../requirements/BE-031.md) 백업 절). 백업에서도 바로 지워졌다고 표시하지 않는다.
- 로그 문구: 접속 로그(IP 등)는 30일 보관이 잠정 목표이고 현재는 크기 기준으로 회전된다. 기간을 약속하는 문구는 Q2 확정과
  회전 설정 변경 뒤에 쓴다.
- 파기 후 잔존 사본: 4-3절(STT 결과 캐시 최대 7일, 덤프, 로그).

### 5-2. 127 위치정보 (BE-032)

- 서버는 원좌표를 저장하지 않는다. 임장 시작 위치는 `field_visit_start_request.request_fingerprint`(좌표 해시)만 저장하고
  탈퇴 파기 때 삭제한다. 원장 파기 플래그를 켜면 세션 종료 30일 뒤에도 지운다(Q4 위치 해시 부분을 127 Q8=B로 결정).
- 홈 날씨 좌표는 소수 3자리로 반올림해 메모리 캐시(15분~1시간)에만 두고, 챗봇 "내 위치" 원좌표는 저장하지 않는다. 장소 질문이면 약 500m 격자 중심으로 바꾼 값만 Kakao 로컬로 보내고, 답변에는 격자 중심 기준 100m 단위 거리만 남긴다(`places_json`, S15P31F104-19).
- 임장 궤적은 기기 안에만 있고 서버로 보내지 않는다. 원장 기록 대상도 아니다(Q3b, 144 결과 대기).
- backend 로그에는 정확 좌표를 남기지 않는다(스펙 C표 L13). 원장 기록 로그는 목적·회원 ID·예외 클래스만 남긴다.
- **구현(S15P31F104-127, 2026-11-04)**: 서버가 사용자 좌표를 처리할 때마다 `location_usage_ledger`(V103)에 1행(좌표 없음). 목적 4종
  (`FIELD_VISIT_START_CHECK`·`HOME_WEATHER`·`APARTMENT_NEARBY_SEARCH`·`CHATBOT_LOCATION`), 처리 유형은 지금 `USE`만(외부 전달의 '제공' 해당 여부는 144, Q3c).
  동의·철회는 `location_consent_event`에 쌓고 원장 행에 기록 시점 스냅샷을 넣는다. 동의 없이도 기능은 막지 않는다(Q5).
  열람은 본인 API(`/api/v1/members/me/location-usage`)와 REVIEW + 지정 관리자 API(`/api/v1/admin/review/location-usage`, 열람·거부 모두 `location_ledger_view_audit`) 두 경로뿐이다.
- 이용·제공사실 확인자료 보존 기간: `미정(Q9)`. **설정값으로 구현했고 기간은 미확정이다.** 설정 기본 180일은 144 결과 전 잠정값이며 파기 스케줄러는 꺼진 채 배포한다
  (삭제가 일어나지 않으므로 나중에 기간이 늘어도 잃는 기록이 없다). 후보 6개월(위치정보법 제16조②), 적용 여부는 144 결과에 따른다(근거 확인 필요).
- 탈퇴 회원의 원장은 탈퇴 파기에서 지우지 않는다(Q2=A). 144에서 보존 의무가 없다고 나오면 `deletePersonalData`에 원장 DELETE와 트리거 예외를 추가해 바꾼다.
- 운영 점검: `retentioncheck` 2-2절(`LOCATION_LEDGER_PURGE_ENABLED`, `LOCATION_LEDGER_RETENTION_DAYS`, `LOCATION_LEDGER_ROWS`, `LOCATION_LEDGER_PAST_RETENTION`, `LOCATION_LEDGER_VIEW_DENIALS_LAST_31D`, `START_FINGERPRINTS_PAST_30D`).

### 5-3. 172 BM 문의 (BE-040)

- V94 구현: `bm_inquiry`(암호화 연락처), `bm_inquiry_action`(원문 없는 감사). [BE-040](../requirements/BE-040.md) 정본. 종전 '테이블 없음/off' 표시는 구현 전 기록이며 운영 허용 기본 off는 유지.
- 원본은 취소·철회·목적 달성·탈퇴 시 NULL, 미전달 30일 경과 시 10분 주기 파기. 전달만으로 목적 달성하지 않음.
- Q8 승인 기간은 행별 스냅샷으로 종료 시점부터 적용, 미확정이면 접수 차단. 업체 사본 미확인은 원본 없는 최소 후속 상태를 남기며 기간 상한은 팀 합의 필요. 백업 Q1 유지.

- 문의 원본(연락처·문의 내용): **미처리 30일**, 목적 달성·취소·철회 시 삭제. 전달 완료만으로 목적 달성을 판정하지 않는다
  ([BM-INQUIRY-FOUNDATION.md](../requirements/BM-INQUIRY-FOUNDATION.md)).
- 동의·전달 증빙: `미정(Q8)`. 후보 1년 / 3년, 근거 확인 필요(Dani·172).
- 탈퇴 시 처리: 172가 만드는 문의 테이블을 탈퇴 파기 경로(`MemberDataPurgeRepository`)에 넣는다. 업체 사본은 삭제 요청과 삭제 확인을
  구분해 기록한다.
- 백업: DB 덤프 보존 기간(Q1, 30일)이 지나 덤프가 정리될 때 소멸(복원 검증된 최신 덤프 1개 예외, 4-2절).
- 172는 새 테이블을 만들 때 같은 MR에 인벤토리 행 추가, 파기 경로, `retentioncheck` 건수를 넣는다(6절 체크리스트).

### 5-3-1. 서비스·BM 지표 (BE-018)

- V95 확장(BE-041): `business_performance_event` 동일 승인 지표 기간·동의 철회/탈퇴 DELETE, `business_metric_viewer` 탈퇴 DELETE, `business_metric_grant_audit` 회원 연결 NULL·관리자 권한 변경 감사 1년 정리. 원문 없으며 수집·정리 기본 off. 운영 고지/세부 기준 승인 전 비활성 유지. [BE-041](../requirements/BE-041.md).

지표 보존 계약은 [BE-018](../requirements/BE-018.md)을 따른다. V93 회원 ID 연결 자료는 익명으로 보지 않으며, 원문/자유 속성은 없다. 동의 버전·기간·수집/정리 승인 전 기본 차단(테스트 7일은 정책 아님). 철회·탈퇴 시 두 테이블 즉시 DELETE, 만료 이벤트는 명시적으로 켠 정리 작업에서 매시간 삭제. 원장 집계에 철회/만료 재반영, 백업 Q1 유지.

### 5-4. 221 증빙 (INF-007)

- 거주 증빙 원본: 승인·반려 확정 후 30일(PM-010 #3). 실명 결과의 현행217 구현·미연결10분/연결확정30일·백업 제외는 위11/05 보완을 따른다. 218은 같은 트랜잭션의 소비·확정·취소 hook을 연결한다.
- 관리자 접근 기록: 1년, 월 1회 점검(PM-010 #6).
- 백업: DB 백업엔 메타데이터만 두고, 원본은 저장소 수명주기로 파기(PM-010 #10). DB 덤프 보존 30일(Q1).
- 탈퇴 회원 원본은 탈퇴 파기 뒤 저장소에 없어야 한다(PM-010 인수 조건). 221이 테이블을 만들 때 6절 체크리스트를 적용한다.

**구현(S15P31F104-221 B, 운영 비활성).** 저장소·파기 기반만 만들었고 218의 제출·심사 상태기계는 없다.

| 계약 | 실제 경로·플래그 |
| --- | --- |
| 저장 위치 | 테이블 `residence_evidence_file`(V88:6), 원본은 게이트웨이 purpose `RESIDENCE_EVIDENCE`, prefix `residence-evidence/`, 전용 토큰([계약](../../contracts/residence-evidence-storage-v1.md)). `FileUsage`·`/api/v1/media`와 분리(회원 재열람 경로 없음) |
| 기능 스위치 | `ssabangpalbang.residence-evidence.enabled` ← `SSABANGPALBANG_RESIDENCE_EVIDENCE_ENABLED`, 코드 기본 false. 운영 Compose에 키를 넣지 않음 |
| 파기 작업 | `ResidenceEvidenceDestructionScheduler` ← `SSABANGPALBANG_RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED`(기본 false, `enabled=true`이면 함께 켜야 기동). 10분 주기, 100행, 업로드 키·최종 키 delete(404는 없음), 실패 행 재시도 |
| 30일 | `scheduleRetention(fileId, decidedAt)`: **업로드 확인(`STORED`) 뒤에만** 부른다(`PENDING`이면 `IllegalStateException`으로 롤백, 218 호출 순서 규칙. `DESTROYED`는 변화 없음, 없는 ID는 404 `RESIDENCE_EVIDENCE_NOT_FOUND`). `destroy_after = min(기존, decidedAt + retention-after-decision)`이고, 시각이 더 이르게 바뀔 때만 사유를 `RETENTION_EXPIRED`로 바꾼다 |
| 취소 | `destroySoon(fileId, CANCELED)` → `destroy_after = min(기존, now)`, 시각이 더 이르게 바뀔 때만 사유를 `CANCELED`로 바꾼다 |
| 탈퇴 | `MemberDataPurgeRepository.deletePersonalData` → `markResidenceEvidenceForDestruction`(그 회원의 미파기 행. 탈퇴 파기 시 `destroy_after = LEAST(COALESCE(destroy_after, now), now)`. 기존 예약이 없거나 now보다 늦으면 파기 시각을 now로 당기고 사유를 `MEMBER_PURGED`로 바꾼다. 기존 예약이 더 이르면 시각·사유를 그대로 둔다) |
| 열람 | `POST /api/v1/admin/review/residence-evidence-files/{fileId}/view-url`, `REVIEW` 권한 + 지정 관리자 allowlist(`SSABANGPALBANG_RESIDENCE_EVIDENCE_REVIEWER_ADMIN_IDS`, 비면 아무도 못 봄), 서명 URL 5분 이하. 열람·거부를 `residence_evidence_access_log`(V88:45)에 기록 |
| 점검 | `Invoke-F104Ops -Step retentioncheck` 2-1절: `RESIDENCE_EVIDENCE_ENABLED`·`RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED`(true/false/ABSENT/OTHER), `RESIDENCE_EVIDENCE_STORED`, `RESIDENCE_EVIDENCE_NOT_DESTROYED`, `RESIDENCE_EVIDENCE_DESTROY_OVERDUE`, `EVIDENCE_VIEWS_LAST_31D`, `EVIDENCE_VIEW_DENIALS_LAST_31D`(테이블이 없으면 `TABLE_ABSENT`) |
| 복원 | [INF-007_OPERATIONS.md](../INF-007_OPERATIONS.md#after-restoring-a-database-dump) 8단계 |
| 끄기·알려진 제약 | 기능을 끄면 파기 작업도 멈춘다(스케줄러는 두 플래그가 모두 true일 때만 생김). 끄는 절차와 verify 뒤 앱 중단 시 고아 객체: [INF-007_OPERATIONS.md](../INF-007_OPERATIONS.md) "Residence evidence" 절 |

6절 체크리스트 처리(221 B):

| 항목 | 처리 |
| --- | --- |
| 2절 행 | 2-1 `residence_evidence_file`·`residence_evidence_access_log`, 2-2 원본, 3절 수신자, 4-1·4-2 |
| 탈퇴 파기 경로 | `deletePersonalData`에 예약 UPDATE, `MemberWithdrawalPostgresTest` 케이스(backend) |
| 저장소 원본 | `markFilesForErasure` 대신 별도 파기 작업(`ResidenceEvidenceDestructionScheduler`). 사본 없음 |
| 스케줄러·끄는 플래그 | 위 파기 작업, 기본 false |
| `retentioncheck` 건수 | 위 "점검" 행 |
| 고지 | API.md 관리자 API 절(backend). 앱·웹 탈퇴 안내와 처리방침(124)은 218 공개 때 맞춘다(지금은 수집 없음) |
| 로그 | fileId·상태·코드·위반 규칙 이름·예외 클래스·건수만(4-1절) |
| 외부 전송 | 3절 AWS 행 |
| 5절 계약 행 | 거주 증빙 원본·실명 결과·증빙 열람 기록 |

## 6. 후속 기능 추가 체크리스트

새 테이블·컬럼·저장소 용도·외부 전송을 추가하는 MR은 같은 MR에서 다음을 처리한다.

- [ ] 회원과 연결되거나 자유 텍스트·연락처·위치·파일을 담으면 2절에 행을 추가한다(근거 `file:line`, 단계, 활성, 보존 기간 또는 `미정(Q#)`, 파기 트리거, 처리 주체).
- [ ] 탈퇴 파기 경로: `MemberDataPurgeRepository`의 `deletePersonalData`(항상) 또는 `softDeleteContents`(`deleteContents=true`)에 넣고, `MemberWithdrawalPostgresTest`에 케이스를 추가한다. 다른 회원 화면에 탈퇴자 닉네임·본문이 복사되는지(알림 본문 등) 확인한다.
- [ ] 저장소 원본: `file_usage`를 `markFilesForErasure` 대상에 넣거나 별도 만료 정리 작업을 둔다. 사본은 원본보다 먼저 지운다.
- [ ] 기간 정리 작업이 필요하면 스케줄러와 끄는 플래그를 두고, 기본값은 꺼 둔다.
- [ ] `infra/cd/ops/retentioncheck.sh`에 대상 건수를 추가한다(값 없이 `count(*)`만).
- [ ] 고지: API.md 처리 기준, 웹 `/account/delete`(`AccountDeletionPageController`), 앱 `settings.tsx`, 124 처리방침 입력(5-1절)을 맞춘다.
- [ ] 로그: 내부 ID·상태·코드·건수만 남긴다(4-1절).
- [ ] 외부로 보내면 3절에 수신자를 추가한다.
- [ ] 5절 계약 표에 행을 추가한다. 법정 기간은 근거 확인 전까지 `미정(Q#)`으로 둔다.

## 7. 미정 결정

2026-10-29 담당자(mandy9766) 승인 기준.

| Q | 항목 | 상태 | 값·후보 | 근거·확인 필요 |
| --- | --- | --- | --- | --- |
| Q1 | 백업 덤프 보존 기간·정리 방식·복원 후 재파기 | **확정 30일 (S15P31F104-230 develop 기준, 2026-10-29)** | 30일. 복원 검증된 최신 덤프 1개는 다음 백업이 생길 때까지 보호. 정리는 `infra/backup/f104-backup-retention`(cron.daily). 처음 승인한 7일과 BE-016 정리 스크립트는 develop 230과 중복이라 철회 | 마이그레이션 사고를 알아채고 되돌릴 여유로 정한 운영 기준, 법정 기간 아님(BE-031). 복원 뒤 재파기는 [BE-031.md](../requirements/BE-031.md) "복원 뒤 다시 파기"와 INF-007 |
| Q2 | 서버 로그 보존 기간 | **잠정 목표** | 30일. 현재 크기 기준 회전(10MB×5)이라 기간 보장 아님 | 일반 로그 적용 법령 **Dani 확인 필요**. 회전 설정 변경은 후속 |
| Q3 | 탈퇴 파기 범위 추가 | **확정** | (a) 보낸 쪽지: `deleteContents=true`일 때 삭제, false면 남고 발신자는 익명화된 닉네임(`탈퇴회원#…`, 라운드1 결정3) (b) 게시글·댓글·아파트 리뷰 본문 비움(true일 때, 이미 삭제된 행 포함), 게시글 제목도 고정 문구(라운드1 결정2) (c) 스터디장 본문 남김+고지 (d) 신청 소개글 항상 NULL | 제품 결정 |
| Q4 | 활성 회원 자료 상한(챗봇 대화·알림·시작 위치 해시) | 미정(시작 위치 해시만 **확정**: 세션 종료 후 30일, S15P31F104-127 Q8=B, 2026-11-04) | 챗봇: 탈퇴 시까지 / 마지막 대화 후 1년. 알림 90일 | 제품 결정. 시작 위치 해시는 원장 파기 작업이 지운다(플래그 기본 꺼짐) |
| Q5 | 원장 없는 탈퇴 회원 | **확정(라운드1 변경)** | 운영에서 사람이 backfill SQL 1회 실행(BE-016 배포 뒤, 백업 뒤). 기존 원장 불변. V87은 인덱스만 | 처음 결정한 V87 backfill은 CD 마이그레이션 게이트가 INSERT를 막아 불가(`flyway_history_gate.py`). 절차는 F104_CD_RECOVERY_STATUS.md 8-1-1 |
| Q6 | 파기 플래그 활성 시점·승인자 | **확정(절차)** | T3·T4 배포 → 테스트 계정 E2E → 2026-11-10 14:06 KST 전 Dani 승인 → 백업 → backfill SQL 1회 → `retentioncheck`(`WITHDRAWN_MEMBERS_WITHOUT_LEDGER=0`) → 사람이 켬 | [F104_CD_RECOVERY_STATUS.md 8-1](../ops/F104_CD_RECOVERY_STATUS.md) |
| Q7 | 사업자 담당자 연락처 | 미정 | 업체 삭제 시 즉시 비움 / 거래 발생 시 5년 | 전자상거래법 계약 기록 5년은 실제 거래(과금) 시에만 해당 가능. **근거 확인 필요**(Dani·172). 현재 과금 미구현 |
| Q8 | 172 문의 동의·전달 증빙 | 미정 | 1년 / 3년 | 동의 증빙 법정 기준 **근거 확인 필요**(Dani·172) |
| Q9 | 127 위치 이용·제공사실 확인자료 | 미정(**설정값으로 구현, 기간 미확정**. S15P31F104-127, 2026-11-04) | 설정 기본 180일(144 결과 전 잠정값, 파기 스케줄러 꺼짐) / 6개월 | 위치정보법 제16조②. 적용 여부는 144 결과, **근거 확인 필요**. 확정되면 env `SSABANGPALBANG_LOCATION_LEDGER_RETENTION_DAYS`만 바꾸고 파기 플래그를 켠다 |
| Q10 | 탈퇴 원장 보존 | 미정 | 파기 완료 후 1년 / 영구(개인정보 없음) | 파기 이행 증빙 목적 |
| Q11 | 실패·미요청 STT 음성 24시간 정리 | **확정** | 만료 즉시 정리(`SttAudioExpiryScheduler`, BE-016 이번 MR) | 만료 후 재시도는 이미 거부(`SttRetryTransaction.java:149~150`) |
| Q12 | core 지도 Mapbox 텔레메트리 | Deferred | 끄기(`setTelemetryEnabled(false)`) / 데이터 보안 선언 | FE·124 확인 |
| Q13 | 파기된 증빙의 메타 행(`residence_evidence_file`, `DESTROYED`) 보존 | 미정 | 심사 결과와 같이 / 파기 즉시 키·크기 비움 | 원본은 지워지고 회원 ID·키·시각만 남는다. 218 심사 결과 테이블과 함께 정한다(S15P31F104-221). 218(V109)은 신청 행의 연결만 탈퇴 파기 때 지우고 메타 행은 그대로 둔다. 심사 결과 +1년 정리 작업을 만들 때 함께 정한다 |

## 8. 근거 파일 색인

표에서 파일명으로 줄인 근거의 전체 경로다(기준 `5423209` + BE-016 작업 트리).

| 파일명 | 경로 |
| --- | --- |
| `MemberDataPurgeRepository.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/member/repository/MemberDataPurgeRepository.java` |
| `MemberDataPurgeService.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/member/service/MemberDataPurgeService.java` |
| `MemberDataPurgeScheduler.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/member/service/MemberDataPurgeScheduler.java` |
| `MemberWithdrawal.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/member/domain/MemberWithdrawal.java` |
| `V87` (BE-016 이번 MR) | `backend/src/main/resources/db/migration/V87__add_member_purge_actor_index.sql` |
| `SttAudioExpiryScheduler.java` (BE-016 이번 MR) | `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/stt/service/SttAudioExpiryScheduler.java` |
| `SttAudioExpiryQueryRepository.java` (BE-016 이번 MR) | `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/stt/repository/SttAudioExpiryQueryRepository.java` |
| `DatabaseFailureLogging.java` (BE-016 이번 MR) | `backend/src/main/java/com/ssafy/ssabangpalbang/global/error/DatabaseFailureLogging.java` |
| `GlobalExceptionHandler.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/global/error/GlobalExceptionHandler.java` |
| `ChatMessageExceptionHandler.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/chat/controller/ChatMessageExceptionHandler.java` |
| `flyway_history_gate.py` | `infra/cd/flyway_history_gate.py` |
| `MemberWithdrawalService.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/member/service/MemberWithdrawalService.java` |
| `Member.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/member/domain/Member.java` |
| `MemberFollowService.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/member/service/MemberFollowService.java` |
| `StudyNotificationPortImpl.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/study/service/port/StudyNotificationPortImpl.java` |
| `MemberMessageWriter.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/member/service/MemberMessageWriter.java` |
| `Notification.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/notification/entity/Notification.java` |
| `ChatbotMessageCreateRequest.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/chatbot/dto/request/ChatbotMessageCreateRequest.java` |
| `FieldVisitStartFingerprint.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/service/FieldVisitStartFingerprint.java` |
| `FieldVisitRouteService.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/service/FieldVisitRouteService.java` |
| `MediaMutationService.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/media/service/MediaMutationService.java` |
| `MediaGatewayClient.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/media/gateway/MediaGatewayClient.java` |
| `SttResultHandler.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/stt/service/SttResultHandler.java` |
| `SttRetryTransaction.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/stt/service/SttRetryTransaction.java` |
| `RefreshTokenStore.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/auth/token/RefreshTokenStore.java` |
| `PasswordResetCodeStore.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/auth/token/PasswordResetCodeStore.java` |
| `SocialSignupTokenStore.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/auth/token/SocialSignupTokenStore.java` |
| `WebSocialAccountDeletionService.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/member/service/WebSocialAccountDeletionService.java` |
| `PublicEndpointRateLimitFilter.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/auth/security/PublicEndpointRateLimitFilter.java` |
| `ContentReportRateLimiter.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/moderation/service/ContentReportRateLimiter.java` |
| `AdminSessionStore.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/admin/security/AdminSessionStore.java` |
| `AdminLoginFailureStore.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/admin/security/AdminLoginFailureStore.java` |
| `HomeWeatherService.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/home/weather/HomeWeatherService.java` |
| `HomeController.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/home/controller/HomeController.java` |
| `ChatMessagePushListener.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/chat/event/ChatMessagePushListener.java` |
| `AiExecutionWriter.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/aiexecution/AiExecutionWriter.java` |
| `AccountDeletionPageController.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/member/controller/AccountDeletionPageController.java` |
| `BmPhotoCleanupScheduler.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/bmphoto/service/BmPhotoCleanupScheduler.java` |
| `application.yaml` | `backend/src/main/resources/application.yaml` |
| `application-prod.yaml` | `backend/src/main/resources/application-prod.yaml` |
| `V1` | `backend/src/main/resources/db/migration/V1__init_schema.sql` |
| `V5` | `backend/src/main/resources/db/migration/V5__add_stt_job_tables.sql` |
| `V11` | `backend/src/main/resources/db/migration/V11__add_field_visit_start_request.sql` |
| `V18`·`V19` | `backend/src/main/resources/db/migration/V18__add_field_visit_route.sql`, `backend/src/main/resources/db/migration/V19__add_field_visit_walking_path.sql` |
| `V28`·`V32` | `backend/src/main/resources/db/migration/V28__add_member_review.sql`, `backend/src/main/resources/db/migration/V32__member_review_tags_and_likes.sql` |
| `V35` | `backend/src/main/resources/db/migration/V35__change_rag_embedding_dimension_384.sql` |
| `V41` | `backend/src/main/resources/db/migration/V41__create_member_withdrawal.sql` |
| `V43` | `backend/src/main/resources/db/migration/V43__add_file_derivative.sql` |
| `V45` | `backend/src/main/resources/db/migration/V45__add_photo_job_tables.sql` |
| `V47` | `backend/src/main/resources/db/migration/V47__create_ai_execution_history.sql` |
| `V48` | `backend/src/main/resources/db/migration/V48__create_admin_account.sql` |
| `V49`·`V50`·`V51` | `backend/src/main/resources/db/migration/V49__add_business_draft.sql`, `backend/src/main/resources/db/migration/V50__admin_managed_businesses.sql`, `backend/src/main/resources/db/migration/V51__business_lifecycle_and_soft_delete.sql` |
| `V52` | `backend/src/main/resources/db/migration/V52__add_field_record_transcript_segment.sql` |
| `V57`·`V67` | `backend/src/main/resources/db/migration/V57__create_content_report.sql`, `backend/src/main/resources/db/migration/V67__add_content_report_source.sql` |
| `V59` | `backend/src/main/resources/db/migration/V59__add_member_block.sql` |
| `V68` | `backend/src/main/resources/db/migration/V68__add_apartment_review_pending.sql` |
| `V102` | `backend/src/main/resources/db/migration/V102__add_apartment_visit_certification_override.sql` |
| `V105` (S15P31F104-105) | `backend/src/main/resources/db/migration/V105__create_moderation_decision_member_sanction.sql` |
| `V78` | `backend/src/main/resources/db/migration/V78__create_apartment_review.sql` |
| `V79`·`V80` | `backend/src/main/resources/db/migration/V79__create_report_publication.sql`, `backend/src/main/resources/db/migration/V80__add_report_publication_withdrawal.sql` |
| `V82` | `backend/src/main/resources/db/migration/V82__add_admin_audit_log_target.sql` |
| `main.py` | `ai/app/main.py` |
| `config.py` | `ai/app/config.py` |
| `db.py` | `ai/app/rag/db.py` |
| `report_documents.py` | `ai/app/rag/report_documents.py` |
| `docker-compose.prod.yml` | `infra/docker-compose.prod.yml` |
| `.env.prod.example` | `infra/.env.prod.example` |
| `ssabangpalbang.conf` | `infra/nginx/ssabangpalbang.conf` |
| `envcheck.sh` | `infra/cd/ops/envcheck.sh` |
| `retentioncheck.sh` (BE-016 이번 MR) | `infra/cd/ops/retentioncheck.sh` |
| `f104-backup-retention` | `infra/backup/f104-backup-retention` |
| `V88` (S15P31F104-221) | `backend/src/main/resources/db/migration/V88__create_residence_evidence_file.sql` |
| `V92` (S15P31F104-147) | `backend/src/main/resources/db/migration/V92__add_content_report_message_target.sql` |
| `V98` (S15P31F104-149) | `backend/src/main/resources/db/migration/V98__add_member_review_status.sql` |
| `V103` (S15P31F104-127) | `backend/src/main/resources/db/migration/V103__create_location_usage_ledger.sql` |
| `LocationUsageRecorder`·`LocationLedgerPurgeScheduler`·`LocationConsentService` (S15P31F104-127) | `backend/src/main/java/com/ssafy/ssabangpalbang/locationledger/service/` (`repository/LocationLedgerPurgeRepository.java`, `config/LocationLedgerProperties.java`) |
| `FieldVisitStartService.java`·`HomeService.java`·`ApartmentService.java`·`ChatbotMessageController.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/{fieldvisit/service,home/service,apartment/service,chatbot/controller}/` |
| `MemberDataPurgeRepository.java` | `backend/src/main/java/com/ssafy/ssabangpalbang/member/repository/MemberDataPurgeRepository.java` |
| `ResidenceEvidence*` (S15P31F104-221) | `backend/src/main/java/com/ssafy/ssabangpalbang/residenceevidence/` (`service/ResidenceEvidenceFileService.java`, `service/ResidenceEvidenceDestructionScheduler.java`, `service/ResidenceEvidenceAuditRecorder.java`, `gateway/GatewayResidenceEvidenceStorage.java`) |
| 증빙 저장소 계약 | `contracts/residence-evidence-storage-v1.md` |
| `backup-postgres.sh` | `infra/scripts/backup-postgres.sh` |
| `settings.tsx` | `frontend/app/(app)/settings.tsx` |
| `package.json` | `frontend/package.json` |

### 8-1. BE-016이 바꾼 파일의 줄 (수정 라운드1 최종 작업 트리, 2026-10-29)

| 파일 | 위치 | 줄 |
| --- | --- | --- |
| `MemberDataPurgeRepository.java` | `PURGED_POST_TITLE`·`PURGED_POST_CONTENT` | 26~27 |
| | `deletePersonalData` | 31~135 (받은 알림 59, actor 알림 63~70, 신청 소개글 73) |
| | `softDeleteContents` | 143~216 (게시글 제목·본문 149, 댓글 169, 보낸 쪽지 182, 채팅 187, 아파트 리뷰 201) |
| | `findFilesToErase` / `markFilesForErasure` | 222~248 / 250~262 |
| `MemberDataPurgeScheduler.java` | `eraseFiles` / `purgeSafely` | 51(로그 57) / 65(`logIfDatabaseFailure` 70) |
| `MemberWithdrawalService.java` | 탈퇴 접수 로그 호출 / `logAcceptedAfterCommit` | 120 / 133 |
| `AccountDeletionPageController.java` | `DELETION_NOTICE` / `DELETE_CONTENTS_CHECKBOX` | 44~61(파기 47~49, 남는 글·발신자 50~53, 공동 기록 54, 백업 59) / 62~ |
| `docs/API.md` | 회원 탈퇴 머리말 / `deleteContents=true` 처리 / false 쪽지 표시 / 백업 | 3311 / 3360 / 3361 / 3367 |

## 변경 이력

### BE-040 응답·심사 메타데이터 보완 (2026-11-02)

V96은 기존 문의 원장에 업체 수락/거절·유효/무효/분쟁 상태, 서버 시각, 정형 사유, 승인 정책 버전만 추가한다. 행동 감사에는 중복·제외 검토 확인을 함께 보관한다. 전화/이름/주소/증빙 원문·자유 사유는 새로 저장하지 않는다. 원장과 행동은 기존 신청 시 증빙 기간 스냅샷/종료 후 파기 및 업체 사본 삭제 미확인 최소 메타 보류 규칙에 동일하게 묶인다. 취소/철회/탈퇴 시 원본 파기와 조회 차단은 그대로다. 지표 동의 철회는 수락/유효 단계의 서비스 지표도 기존 삭제 경로로 지우며, 별도 문의 동의 원장을 무조건 삭제한 것으로 간주하지 않는다. 새 보존 기간을 임의 확정하지 않는다.

| 날짜 | 변경 | 근거 |
| --- | --- | --- |
| 2026-10-29 | 최초 작성. 스펙 Design Notes A~D와 확정 결정 Q1~Q12 반영 | S15P31F104-55 |
| 2026-10-29 | 수정 라운드1: Q5를 운영 수동 SQL로 변경(V83은 인덱스만), 쪽지·채팅 발신자 표시를 실제 동작(`탈퇴회원#…`)으로, 덤프·로그 기간 표현을 실제 동작에 맞춤, 게시글 제목 덮어쓰기·이미 삭제된 행 처리, DB 예외 로그 마스킹 범위, 근거 표기를 메서드 이름으로 | 계약 리뷰 B1·M1·M2·m1·m2·m4, 사용자 결정 1~4 |
| 2026-10-30 | 덤프 보존 Q1 7일 → 30일(develop S15P31F104-230 `f104-backup-retention`·BE-031.md에 맞춤), BE-016 덤프 정리 스크립트 철회, BE-031.md를 탈퇴 데이터 기준 문서로 연결, 운영 파기 플래그가 2026-10-28 켜졌다는 BE-031 기록 반영 | 사용자 결정(라운드2) |
| 2026-10-30 | develop이 V83·V84(사진 초안·챗봇 사진 참조)를 먼저 써서 알림 actor 인덱스 마이그레이션을 V85로 변경 | S15P31F104-55 |
| 2026-10-30 | develop에 V86(`add_ugc_rules_agreement`, S15P31F104-115)이 먼저 들어와 알림 actor 인덱스 마이그레이션을 V87로 변경 | S15P31F104-55 |
| 2026-10-30 | S15P31F104-221 B: 거주 증빙 저장·열람 기록 행(V88), 원본 저장소·외부 전송·백업 행, 5절 계약 행을 실제 경로·플래그로, 5-4 구현 표와 6절 체크리스트 처리, Q13(파기된 증빙 메타 행 보존) 추가. 기능은 운영 비활성 | S15P31F104-221 |
| 2026-10-30 | S15P31F104-221 수정 라운드1: 증빙 파기 사유 규칙을 실제 동작으로(탈퇴는 `LEAST(COALESCE(destroy_after, now), now)`, 기존 예약이 없거나 늦을 때만 `MEMBER_PURGED`), `scheduleRetention`은 `STORED` 뒤에만(리뷰 m1·m3) | S15P31F104-221 |
| 2026-10-30 | S15P31F104-147: 신고 스냅샷 대상에 받은 1:1 쪽지 본문 추가(`content_report.target_type='MESSAGE'`, V91). origin/develop에 V89(S15P31F104-236)가 있고 V88 중복 해소(!163)로 챗봇 생성 추적이 V90을 써서 V91로 정함 | S15P31F104-147 |
| 2026-11-02 | S15P31F104-149: 스터디원 평가 공개 상태(`member_review.status`, V98) 추가. 숨긴 평가는 노출·집계에서만 빠지고 원문은 보존. `MEMBER_REVIEW` 신고 스냅샷에 태그 라벨·좋아요를 함께 남겨 본문 없는 평가도 스냅샷이 남게 함. 보존 기간·파기 경로 변경 없음 | S15P31F104-149 |
| 2026-11-04 | S15P31F104-127(BE-032): 위치정보 이용·제공사실 확인자료 원장(`location_usage_ledger`, V103)과 위치 동의 이력(`location_consent_event`) 행 추가, 탈퇴 범위(동의 이력 삭제·원장 유지 Q2=A), 관리자 원장 열람 기록, 5절 확인자료 행을 설정값·파기 방법·주체로 채움(기간은 `미정(Q9)` 유지, 180일 잠정), 시작 위치 해시 상한 세션 종료 후 30일(Q4 일부·Q8=B), 5-2·7·8절 갱신. 원장 파기 플래그는 기본 꺼짐 | S15P31F104-127 |
| 2026-11-05 | S15P31F104-127 라운드2(CD 마이그레이션 가드): 관리자 원장 열람·거부 기록을 `admin_audit_log`에서 전용 테이블 `location_ledger_view_audit`(V103)로 옮김(2-1·4-1·5절 행 추가, `admin_audit_log` 설명 원복). 원장 TRUNCATE 트리거 제거(UPDATE 항상·플래그 없는 DELETE만 거부) | S15P31F104-127 |
| 2026-11-06 | S15P31F104-105: 신고 판정 기록(`moderation_decision`)·회원 제재(`member_sanction`, V105) 추가, 제재는 탈퇴 파기 때 삭제. S15P31F104-215의 미결이던 `apartment_visit_certification_access_log` 보존 기간을 관리자 접근 기록 1년(PM-010 #6)으로 정함(PM-010 담당 결정). 정리 작업은 다른 접근 기록과 같이 Deferred | S15P31F104-105 |

## BE-042 테스트 계약·청구 원장 (2026-11-02)

`bm_billing_contract/invoice/source/adjustment/payment/operation`은 기본 비활성·TEST_ONLY, 로컬/격리 DB의 합성 데이터만 사용. 실제 고객 계약·은행 증빙·입금 기록 적재 및 실청구 금지. 운영 보존·폐기·법정 증빙 범위는 팀 합의/검토 필요이며 자동 보존기간을 임의 확정하지 않는다.

문의 UUID와 당시 판정 버전/시각은 정산 근거로 별도 보존하되 연락처·이름·member_id·주소는 복제하지 않는다. 원본 문의 정리/회원 삭제가 금융 원본을 연쇄 삭제하지 않는다. 원본 소실 시 재검증 불가로 발행/양수 입금은 차단한다. 증빙 참조는 내부 불투명 ID만 허용하며 원본 문서/토큰/URL/자유 입력 개인정보는 API·로그·CSV에 넣지 않는다. 관리자 ID와 전후 감사 상태는 관리 권한으로만 조회한다. 테스트 데이터 정리는 해당 격리 DB의 명시적 수명주기로 수행하고 운영 원장을 임의 DELETE/DROP하지 않는다.

### BE-018 금융 전환 집계 경계 (2026-11-02)

금융 원장 읽기 집계는 별도 개인정보 복제/보존 테이블을 만들지 않는다. BM 관리자에게 날짜/종류/단계별 건수·정확한 금액 문자열만 no-store로 제공하며 회원/관리자 ID·증빙/연락처·전후 JSON은 반환하지 않는다. 회원 동의·철회·탈퇴 파기는 기존 회원 지표에 적용하고 사업자 금융 원장에는 연쇄 적용하지 않는다. 실청구 미지원/원장 비활성/원본 증빙 오류는 ‘매출 0’으로 오인되지 않게 available=false로 구분한다. TEST_ONLY 합성 사실을 실제 매출이나 실사용 개인정보로 표시하지 않는다. 기존 미정 보존·폐기 정책은 그대로 유지한다.
