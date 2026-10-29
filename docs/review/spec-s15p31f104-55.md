---
title: 'core·GPS/후속 데이터 보존·파기·로그 정책과 구현 정합화 (BE-016)'
type: 'chore'
created: '2026-10-29'
status: 'approved'
baseline_commit: '5423209'
jira: 'S15P31F104-55'
context:
  - 'docs/API.md (회원 탈퇴 처리 기준, 3276~3301행)'
  - 'docs/requirements/PM-010.md (신고·증빙·접근 기록 보존 확정값)'
  - 'docs/requirements/BM-INQUIRY-FOUNDATION.md (문의 미처리 30일, BE-016 후속 항목)'
  - 'docs/GPS_LOCATION_DECLARATION.md (위치 사용 5종, 4-3 데이터 보안)'
  - 'docs/INF-007_OPERATIONS.md (백업 도구, 로그 비밀값 금지)'
  - 'docs/ops/F104_CD_RECOVERY_STATUS.md 8-1 (회원 파기 플래그 보류 판단)'
  - 'docs/PLAY_CORE_SCOPE_DRAFT.md (core 범위)'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 출시 버전이 실제로 저장하는 자료(DB 80여 테이블, S3 원본, Redis, Kafka, AI 캐시, 서버 로그, 백업 덤프)별 보존 기간·파기 시점·처리 주체를 한곳에 정리한 문서가 없다. 그래서 124(개인정보처리방침)·172(문의)·221(증빙)이 기준으로 삼을 계약이 없다. 탈퇴 파기 코드(123)는 있지만 운영에서 꺼져 있다(`SSABANGPALBANG_MEMBER_PURGE_ENABLED` 기본 false). 파기 경로에는 아직 빠진 자료가 있다. 탈퇴자 닉네임이 박힌 알림, 보낸 쪽지, 스터디 신청 소개글, 원장 없는 탈퇴 회원 3명이 그 예다. 백업 덤프와 서버 로그의 보존 기간은 정해지지 않았다. AI 서버 로그에는 서명 URL과 챗봇 검색어가 남는다.

**Approach:** 실제 코드 기준 인벤토리와 "계약" 절을 `docs/privacy/DATA_RETENTION_INVENTORY.md`에 정본으로 먼저 만든다. 다른 이슈는 이 문서를 참조한다. 그다음 코드로 갭을 메운다. core와 현재 운영에서 켜진 gps/후속 기능만 대상으로, 탈퇴 파기 범위를 확장하고 AI·backend 로그 노출을 제거한다. 운영 상태 확인 스크립트도 확장한다. 법적 근거가 필요한 기간은 확정하지 않고 Ask First 결정으로 남긴다. 결정 전까지 문서에는 "미정(Q#)"으로 표기한다.

## Boundaries & Constraints

**Always:**
- 이미 확정된 값은 그대로 쓴다. 탈퇴 유예 14일(`MemberWithdrawal.GRACE_PERIOD`), 신고 기록 처리 후 1년, 신고 스냅샷은 이의제기 종료 시 파기, 거주 증빙 원본은 확정 후 30일, 관리자 접근 기록 1년(PM-010 105~114행), BM 문의 미처리 상한 30일(BM-INQUIRY-FOUNDATION)이 해당한다.
- 파기 기존 구조를 유지한다. 회원 1명당 트랜잭션 1개, `FOR UPDATE SKIP LOCKED`로 처리하고, 트랜잭션이 끝난 뒤 저장소 원본을 지운다. 사본을 원본보다 먼저 지우고, 실패하면 다음 실행에서 다시 시도한다.
- 인벤토리 각 행에는 근거(`file:line`)를 단다. 단계는 core / gps / 후속, 활성 여부는 운영 설정 기준(on / off / 확인 필요)으로 적는다.
- 로그에 허용하는 값은 내부 ID(memberId, studyId, reportId, sttId 등), 상태·에러 코드, 예외 클래스명, 건수·길이뿐이다.
- 계정 삭제 고지(앱 `settings.tsx`, 웹 `/account/delete`, API.md)와 파기 구현이 같은 항목을 말해야 한다. 파기 범위가 바뀌면 같은 MR에서 API.md와 웹 문구를 함께 고친다. 앱 문구는 Deferred에 넘긴다.
- 백업에 대해서는 "모든 백업에서 즉시 삭제됐다"고 표시하지 않는다(123 인수 조건). 표시하려면 백업 보존 기간이 끝날 때 함께 사라진다고 고지해야 한다.
- Flyway 새 번호는 병합 직전 `origin/develop` 최고 번호 +1로 정한다. 2026-10-29 기준 `origin/develop`에 V81·V82가 있으므로 V83이다.

**Ask First:** (상세 후보값·근거는 Design Notes D절)
- Q1 백업 덤프 보존 기간과 정리 방식, 복원 후 재파기 절차. 후보는 7일(INF-007 권고)이다.
- Q2 서버 로그 보존 기간. app·ai 컨테이너 로그(현재 크기 기준 10MB×5)와 nginx access log(IP 포함, logrotate 미확인)가 대상이다.
- Q3 탈퇴 파기 범위 추가 결정. (a) 보낸 쪽지 (b) 소프트 삭제된 게시글·댓글·아파트 리뷰 본문 비우기 (c) 스터디장이 쓴 스터디 제목·소개·공지·모임 장소 (d) 스터디 신청 소개글.
- Q4 활성 회원 자료의 보존 상한. 챗봇 대화, 알림, 임장 시작 위치 해시가 대상이다.
- Q5 원장(`member_withdrawal`) 없는 WITHDRAWN 회원 3명 처리 방식. V83 backfill과 수동 처리 중 고른다.
- Q6 회원 파기 플래그를 켜는 시점과 승인자.
- Q7 사업자 담당자 연락처(`business_account.contact_*`) 보존 기간.
- Q8 172 문의 전달·동의 증빙 보존 기간.
- Q9 127 위치정보 이용·제공사실 확인자료 기간. 144 결과에 따르며, 55는 참조만 한다.
- Q10 `member_withdrawal` 원장 보존 기간.
- Q11 STT 실패·미요청 음성 원본에 24시간 만료를 적용할지.
- Q12 core 지도 Mapbox SDK 텔레메트리 수집 여부. FE·124 확인이 필요하다.
- 구현 중 파기 대상 테이블이 이 스펙 표에 없는 새 테이블(origin/develop 신규 포함)로 드러나면 멈추고 묻는다.

**확정 결정 (2026-10-29, 담당자 mandy9766 승인):**
- Q1 → 덤프 보존 **7일**. T9 진행(기본 dry-run, `--apply`만 삭제, 최신 1개 항상 유지). 복원 후 재파기 절차는 D절 Q1 제안안대로 `docs/INF-007_OPERATIONS.md`에 쓴다.
- Q2 → 서버 로그 **30일(잠정)**. 인벤토리에 "잠정, 일반 로그 적용 법령 Dani 확인 필요"를 함께 적는다. 이번 작업에서 로그 회전 설정 코드는 바꾸지 않는다(T8이 현재 설정만 출력).
- Q3a → 보낸 쪽지(`notification.type='MESSAGE'`, actor=탈퇴자)는 `deleteContents=true`일 때만 삭제. false면 남기고 발신자를 "탈퇴한 회원"으로 보이게 한다(현재 표시가 이미 그렇게 되는지 확인하고, 아니면 채팅과 같은 규칙으로 맞춘다).
- Q3b → `deleteContents=true`일 때 소프트 삭제되는 post·post_comment·apartment_review **본문을 DB에서도 비운다**. 신고 대응은 `content_report.snapshot`이 별도 보관한다.
- Q3c → 스터디장이 쓴 스터디 제목·소개·공지·모임 장소는 **남기고 고지**한다(API.md·웹 안내에 "공동 기록이라 남는다" 명시).
- Q3d → `study_application.intro`는 탈퇴 파기 시 **항상 NULL**(T3 b).
- Q4 → 이번 범위에서 정하지 않음. Deferred 유지, 인벤토리에 `미정(Q4)`.
- Q5 → **V83 backfill**(Contracts의 INSERT). 기존 원장 행은 바꾸지 않는다.
- Q6 → T3·T4 배포 → `retentioncheck` 확인 → 테스트 계정 E2E → **11/10 14:06 KST 전 Dani 승인 후** 사람이 켠다. 이번 작업은 절차 문서화까지만 하고, `envapply`에 플래그 변경 단계를 추가하는 코드 변경은 하지 않는다(필요하면 멈추고 묻는다).
- Q7·Q8·Q9 → **미정 유지**(법정 기간 확인 필요: Q7·Q8 Dani/172 담당, Q9 144 결과). 인벤토리에 후보값과 "근거 확인 필요"만 적는다.
- Q10 → **미정**(후보: 파기 완료 후 1년 / 영구). 인벤토리에 `미정(Q10)`.
- Q11 → **적용**. T5 진행.
- Q12 → Deferred(FE·124 확인).

**Never:**
- 법정 보존 기간 숫자를 임의로 확정해 문서·코드에 넣지 않는다. 후보값과 "근거 확인 필요"로만 적는다.
- 운영 DB·백업·S3를 이 작업에서 직접 지우지 않는다. 파기 플래그도 승인 없이 켜지 않는다. 운영 스크립트는 읽기 전용이며 건수만 출력한다.
- 로그·응답·테스트 픽스처·문서 예시에 실제 이메일, 전화번호, 정확 좌표, 질문·전사 원문, JWT·Refresh·FCM 토큰, 서명 URL, 비밀번호 재설정 코드를 넣지 않는다.
- 기존 Flyway 파일을 수정하지 않는다.
- 범위 밖 기능은 건드리지 않는다. 소비자 결제(140/152), 원스토어(145), 구BM(93), RAG 아파트 재임베딩(232~235, 폐기)이 해당한다. GPS 기록 상세(127)는 계약 참조만 한다.
- 안 쓰는 기능(금융·대출 입력 등)을 수집 대상으로 인벤토리에 적지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 팔로우 알림 닉네임 | A가 B를 팔로우해 B에게 `MEMBER_FOLLOWED` 알림(본문 `'A닉네임'님이…`)이 있고, A가 파기된다 | B의 해당 알림 행이 삭제된다(`actor_id=A AND type IN ('MEMBER_FOLLOWED','STUDY_APPLICATION_SUBMITTED')`) | 회원 단위 트랜잭션 롤백, 다음 시각 재시도 |
| 스터디 신청 알림·소개글 | A의 신청(`intro` 문자열)과 스터디장에게 간 신청 알림 | 알림은 삭제되고 `study_application.intro`는 NULL이 된다. 신청 행과 상태는 유지된다 | 위와 같음 |
| 보낸 쪽지, deleteContents=false | A가 B에게 보낸 `type='MESSAGE'` 알림 | Q3a 결정 전에는 변경하지 않는다. 제안안은 채팅과 같은 규칙으로, 남기고 발신자를 "탈퇴한 회원"으로 표시한다 | — |
| 보낸 쪽지, deleteContents=true | 위와 같음 | 제안안(Q3a)에서는 삭제한다 | 위와 같음 |
| 이미 COMPLETED 회원 | 확장 전 규칙으로 파기 완료된 회원 | 플래그를 켜기 전에 `retentioncheck`가 `COMPLETED` 건수를 출력한다. 0이면 진행하고, 1 이상이면 재파기 방식을 묻는다 | 스크립트가 실패하면 플래그를 켜지 않는다 |
| 원장 없는 탈퇴 회원 | `member.status='WITHDRAWN'`인데 원장이 없다(운영 3명, 2026-10-27) | Q5 결정에 따라 V83이 `PENDING` 원장을 backfill하면 스케줄러가 파기한다 | 결정 전에는 건수만 보고한다 |
| 저장소 삭제 실패 | 게이트웨이 5xx | 파일이 남고 다음 시각에 다시 고른다(기존 동작) | `fileId`만 로그에 남긴다 |
| STT 실패 음성 | `STT_AUDIO`가 `expires_at`(업로드 +24h)을 지났고 진행 중인 작업이 없다 | Q11 승인 시 만료 정리 작업이 게이트웨이로 지우고 `deleted_at`을 기록한다 | `PENDING`·`PROCESSING` 작업이 걸려 있으면 건너뛴다 |
| 백업 복원 | 파기 전 시점의 덤프로 복원 | 기한이 지난 `PENDING` 원장은 다음 실행에서 다시 파기된다. 백업 시점 이후 접수된 탈퇴는 Q1 절차로 다시 적용한다 | 복원 직후 `retentioncheck`로 건수를 확인한다 |
| AI 서명 URL 로그 | STT·사진 다운로드(`audio_store.py:69-75`, `photo_store.py:74-78`) | ai 로그에 `X-Amz-Signature`나 다운로드 URL이 없다 | — |
| 챗봇 검색어 로그 | 웹 검색 재작성 질의 | `chatbot_answer_service.py:294`가 질의 원문 대신 길이만 남긴다 | — |
| DB 제약 위반 로그 | 처리되지 않은 `DataIntegrityViolationException`(메시지에 `Key (email)=(…)` 포함) | backend 로그에는 예외 클래스와 SQLState만 남고 값은 없다. 응답은 기존 500 `INTERNAL_SERVER_ERROR` | — |
| 인벤토리 문서 | 124·172·221 담당자가 참조 | 자료마다 보존 기간·파기 트리거·처리 주체·백업 처리 칸이 있다. 미정 칸은 Q 번호를 가리킨다 | — |

</frozen-after-approval>

## Code Map

- `docs/privacy/DATA_RETENTION_INVENTORY.md` (신규) -- 인벤토리 정본과 계약 절(124/127/172/221 참조용), 미정 결정 표
- `docs/requirements/PM-010.md`, `docs/requirements/BM-INQUIRY-FOUNDATION.md`, `docs/GPS_LOCATION_DECLARATION.md`(4-3절), `docs/INF-007_OPERATIONS.md`(로그·백업 절), `docs/ERD.md`(머리 BM 문의 절) -- 인벤토리 링크와 "기간 정본은 인벤토리" 한 줄
- `backend/src/main/java/com/ssafy/ssabangpalbang/member/repository/MemberDataPurgeRepository.java` -- `deletePersonalData`(27~117행)에 actor 알림 삭제와 신청 소개글 NULL을 추가하고, `softDeleteContents`(122~176행)에 Q3 결정분을 추가
- `backend/src/main/java/com/ssafy/ssabangpalbang/member/controller/AccountDeletionPageController.java` -- 웹 삭제 안내 목록(201~204행, 232~235행)을 확장된 범위와 맞춤
- `backend/src/main/resources/db/migration/V83__add_member_purge_actor_index.sql` (신규) -- `notification(actor_id)` 인덱스, Q5 승인 시 원장 backfill
- `backend/src/main/java/com/ssafy/ssabangpalbang/global/error/GlobalExceptionHandler.java` -- 182행 `log.error(…, exception)`에서 `DataAccessException` 계열은 클래스와 SQLState만 남김
- `backend/src/main/java/com/ssafy/ssabangpalbang/chat/controller/ChatMessageExceptionHandler.java` -- 35행에 같은 규칙 적용
- `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/stt/service/SttAudioExpiryScheduler.java` (신규, Q11 승인 시) -- 만료된 `STT_AUDIO` 정리
- `docs/API.md` -- 회원 탈퇴 "처리 기준"(3276~3301행)에 확장 파기 항목, 남는 자료, 백업 문구 반영
- `ai/app/main.py` -- 32~35행 `logging.basicConfig` 뒤에 `httpx`·`httpcore` 로거를 WARNING으로 고정
- `ai/app/services/chatbot_answer_service.py` -- 294행 검색어 원문 로그를 길이 로그로 교체
- `infra/cd/ops/retentioncheck.sh` (신규) + `infra/cd/ops/Invoke-F104Ops.ps1`(단계 등록) + `infra/cd/ops/tests/stub_test.sh` -- 읽기 전용 보존 상태 점검
- `infra/scripts/prune-db-dumps.sh` (신규, Q1 승인 시) + `infra/scripts/tests/test_backup_restore_guards.py` -- 기간이 지난 덤프 정리
- `docs/review/BE-016_VERIFICATION.md` (신규) -- 실제 삭제·로그 검증 기록

## Contracts

- REST: 변경 없음. 탈퇴 API 요청·응답 필드는 그대로이고, `docs/API.md` 처리 기준 서술만 바뀐다.
- Kafka/내부 HTTP: 변경 없음.
- DB: `V83__add_member_purge_actor_index.sql` (번호는 병합 직전 다시 확인)
  - `CREATE INDEX idx_notification_actor_id ON notification (actor_id) WHERE actor_id IS NOT NULL;`
  - Q5가 backfill로 결정되면 같은 파일에 `INSERT INTO member_withdrawal (member_id, channel, delete_contents, status, requested_at, purge_scheduled_at) SELECT m.id, 'APP', FALSE, 'PENDING', COALESCE(m.deleted_at, m.updated_at), COALESCE(m.deleted_at, m.updated_at) + INTERVAL '14 days' FROM member m WHERE m.status='WITHDRAWN' AND NOT EXISTS (SELECT 1 FROM member_withdrawal w WHERE w.member_id=m.id);`를 넣는다. 기존 행은 바꾸지 않는다. 달러 인용 SQL이 없어 CD 마이그레이션 검토 규칙을 그대로 통과한다.
- 문서 계약(정본): `docs/privacy/DATA_RETENTION_INVENTORY.md`의 "5. 계약" 절. 열은 `자료 | 단계 | 보존 기간 | 파기 트리거 | 파기 방법 | 처리 주체 | 백업 처리 | 고지 위치`다.
  - 124(Dani): 수집 항목, 보유 기간, 파기 방법, 위탁·국외 이전(3절 외부 전송 표), "백업은 보존 기간 경과 시 소멸" 문구
  - 172(BE-040): 문의 원본은 미처리 30일 또는 목적 달성·취소·철회 시 삭제, 증빙은 Q8, 탈퇴 시 처리, 백업 처리. 172는 새 테이블을 만들 때 인벤토리 행 추가, 파기 경로, `retentioncheck` 건수를 같은 MR에 넣는다(6절 체크리스트).
  - 221(INF-007): 증빙 원본 30일, 접근 기록 1년, "DB 백업엔 메타데이터만, 원본은 저장소 수명주기"(PM-010 #10), 덤프 보존 Q1
  - 127(BE-032): 서버는 원좌표를 저장하지 않는다. `field_visit_start_request.request_fingerprint`(좌표 해시)만 저장한다. 확인자료 기간은 Q9
- 레이어별 맞출 곳
  - backend-dev: T3·T4·T5·T6
  - ai-dev: T7
  - docs: T1·T11
  - infra: T8·T9·T10
  - frontend-dev: 이번 범위 없음. 앱 탈퇴 안내 문구와 Mapbox 텔레메트리는 Deferred로 넘긴다.

## Tasks & Acceptance

**Execution:** (위에서부터 병합. T1은 단독으로 먼저 병합할 수 있다. T3·T6·T7·T8은 서로 독립이라 병렬로 진행한다.)

- [ ] [docs] T1 `docs/privacy/DATA_RETENTION_INVENTORY.md` (신규) -- 172·221이 기다리는 계약 문서다. 다음 내용으로 구성한다.
  - 1절 범위·단계 정의(core/gps/후속, 활성 판정 기준)
  - 2절 자료 인벤토리(Design Notes A표를 옮김)
  - 3절 외부 전송·수탁(A-5표)
  - 4절 로그·백업·캐시(A-3·A-4표)
  - 5절 계약(자료별 보존 기간·파기 트리거·처리 주체)
  - 6절 후속 기능 추가 체크리스트(새 테이블, 파기 경로, `retentioncheck` 건수, 고지)
  - 7절 미정 결정(Q1~Q12)
  
  PM-010·BM-INQUIRY-FOUNDATION·GPS_LOCATION_DECLARATION 4-3·INF-007_OPERATIONS·ERD 머리말에 링크 한 줄씩 추가한다. 코드는 바꾸지 않는다.
  - Acceptance: 인벤토리 모든 행에 저장 위치·근거 `file:line`·단계·활성·보존 기간(확정값 또는 `미정(Q#)`)·파기 트리거·처리 주체가 있다. 5절에 124/127/172/221 소절이 있다. "모든 백업에서 즉시 삭제" 표현은 0건이다.
  - 검증: `rg -n "모든 백업에서 즉시" docs/privacy` 0건. 문서에 나온 경로를 추출해 존재를 확인한다(`rg -o '\`(backend|ai|infra|frontend)/[^\`:]+' docs/privacy/DATA_RETENTION_INVENTORY.md | xargs ls`가 모두 성공). 리뷰어 수동 대조도 한다.
- [ ] [backend] T3 `MemberDataPurgeRepository.java` -- `deletePersonalData`에 다음을 추가한다.
  - (a) `DELETE FROM notification WHERE actor_id = ? AND type IN ('MEMBER_FOLLOWED','STUDY_APPLICATION_SUBMITTED')`
  - (b) `UPDATE study_application SET intro = NULL WHERE applicant_id = ?`
  
  `softDeleteContents`에는 Q3a 결정 시 `DELETE FROM notification WHERE actor_id = ? AND type = 'MESSAGE'`를 추가하고, Q3b 결정 시 post·post_comment·apartment_review 본문을 비운다. Q3c는 결정 전까지 보류한다. 같은 MR에서 `docs/API.md` 처리 기준과 `AccountDeletionPageController` 안내 목록을 맞춘다.
  - Acceptance: Given A의 팔로우 알림·신청 알림·신청 intro가 있다. When `purge(withdrawalId)`가 실행된다. Then B의 `MEMBER_FOLLOWED`·`STUDY_APPLICATION_SUBMITTED` 알림 0행, A의 `study_application.intro` IS NULL, 신청 `status`는 그대로다. A가 받은 다른 사람의 알림은 기존대로 삭제된다. B가 받은 `REPORT_COMPLETED` 등 actor 없는 알림은 그대로다.
  - 검증: `MemberWithdrawalPostgresTest`에 `purgeDeletesNotificationsWhoseBodyCarriesWithdrawnActorNickname`, `purgeClearsStudyApplicationIntroButKeepsStatus`를 추가한다(Q3a 승인 시 `purgeDeletesSentMessagesOnlyWhenDeleteContents`도 추가). 실행: `./gradlew test --tests '*MemberWithdrawalPostgresTest'`
- [ ] [backend] T4 `V83__add_member_purge_actor_index.sql` (신규) -- `notification(actor_id)` 부분 인덱스를 만든다. Q5가 backfill로 결정되면 원장 backfill INSERT를 추가한다.
  - Acceptance: Flyway가 빈 DB와 V82 상태 DB 모두에서 성공한다. backfill 결정 시 원장 없는 WITHDRAWN 회원이 0명이 되고, 기존 원장 행 수와 값은 그대로다.
  - 검증: `./gradlew test --tests '*Flyway*'` 또는 Testcontainers 기반 `MemberWithdrawalPostgresTest` 기동 성공. `infra/cd/sim/test_migration_review.py`에 V83을 넣어 검토 규칙 통과를 확인한다.
- [ ] [backend] T6 `GlobalExceptionHandler.java:182`, `ChatMessageExceptionHandler.java:35` -- `DataAccessException`(및 cause 체인의 `SQLException`)이면 `log.error("… type={} sqlState={}", class, sqlState)`로 바꾸고 스택 메시지 원문을 남기지 않는다. 그 밖의 예외는 기존대로 둔다.
  - Acceptance: Given 메시지에 `Key (email)=(user@example.test)`를 담은 `DataIntegrityViolationException`. When 처리기를 통과한다. Then 응답은 500 `INTERNAL_SERVER_ERROR`이고, 캡처 로그에 `user@example.test`가 없으며 `DataIntegrityViolationException`과 SQLState는 있다.
  - 검증: `GlobalExceptionHandlerLogTest`(신규, `OutputCaptureExtension`) `unexpectedDataAccessExceptionLogsTypeAndSqlStateOnly`, `ChatMessageExceptionHandlerLogTest` 같은 이름 패턴. 실행: `./gradlew test --tests '*ExceptionHandlerLogTest'`
- [ ] [backend] T5 `fieldvisit/stt/service/SttAudioExpiryScheduler.java` (신규, Q11 승인 시에만) -- 다음 조건의 파일을 `MediaService.delete`로 지운다. 기존 `SttAudioCleanupScheduler`와 같은 `@ConditionalOnExpression`을 쓴다.
  - `file_usage='STT_AUDIO' AND upload_status='COMPLETED' AND deleted_at IS NULL AND expires_at <= now()`
  - `stt_job.status IN ('PENDING','PROCESSING')`인 작업이 그 파일을 가리키지 않을 것
  - Acceptance: 만료된 FAILED 작업 음성은 삭제되고, `PROCESSING` 작업 음성은 남는다. 게이트웨이가 실패하면 다음 주기에 재시도한다.
  - 검증: `SttAudioExpirySchedulerTest` `deletesExpiredAudioOfFailedJob`, `skipsAudioOfActiveJob`
- [ ] [ai] T7 `ai/app/main.py:32-35`, `ai/app/services/chatbot_answer_service.py:294` -- `logging.getLogger("httpx").setLevel(WARNING)`과 `httpcore`도 같게 설정한다. `LOG_LEVEL`로 낮출 수 없게 고정한다. 검색어 로그는 `logger.info("Chatbot web search query length=%d", len(query))`로 바꾼다.
  - Acceptance: STT 다운로드 테스트에서 `X-Amz-Signature`나 다운로드 URL 문자열이 caplog에 없다. 챗봇 재작성 경로 caplog에 질문·질의 원문이 없다.
  - 검증: `ai/tests/test_logging_hygiene.py`(신규)에 `test_httpx_logger_is_warning_or_higher`, `test_audio_download_does_not_log_signed_url`, `test_chatbot_web_query_is_not_logged`를 둔다. 실행: `cd ai && pytest tests/test_logging_hygiene.py tests/test_chatbot_search_rewrite.py tests/test_media_gateway_audio_store.py`
- [ ] [infra] T8 `infra/cd/ops/retentioncheck.sh` (신규, 읽기 전용, 건수·설정값만 출력) -- 다음을 출력한다. `Invoke-F104Ops.ps1`에 단계를 등록하고 `stub_test.sh`에 케이스를 추가한다.
  - 파기 플래그 렌더값
  - `member_withdrawal` 상태별 건수(`COMPLETED` 포함)
  - 원장 없는 WITHDRAWN 수
  - T3 대상 행 수(탈퇴 대기 회원이 actor인 알림, intro 있는 신청)
  - 덤프 파일 목록·나이(일)
  - `docker inspect`의 LogConfig
  - `/etc/logrotate.d/nginx`의 rotate·주기
  - Postgres `log_statement`·`log_min_error_statement`
  - Kafka STT 토픽 `retention.ms`
  - Redis `appendonly`
  - Acceptance: 출력에 이메일·닉네임·좌표·토큰이 없다(`mask_samples.txt` 패턴으로 검사). 조회 하나가 실패하면 단계가 FAIL한다.
  - 검증: `bash infra/cd/ops/tests/stub_test.sh` 통과. 운영 실행 결과는 T11 문서에 건수로만 기록한다.
- [ ] [infra] T9 `infra/scripts/prune-db-dumps.sh` (신규, Q1 승인 시) + `docs/INF-007_OPERATIONS.md` "Backup retention·복원 후 재파기" 절 -- 승인된 일수를 넘긴 `$CFG/cd/db-auto-bootstrap-*/pre-migration.dump`, `$CFG/cd/ops-228/rehearsal-*/prod-*.dump`와 checksum 쌍을 지운다. 기본은 dry-run이고 `--apply`일 때만 삭제한다. 금지 경로 가드는 `backup-postgres.sh`를 재사용한다.
  - Acceptance: dry-run은 삭제 없이 목록만 낸다. N일 이내 파일과 최신 1개는 항상 남는다. 금지 경로를 주면 exit 1.
  - 검증: `python -m pytest infra/scripts/tests/test_backup_restore_guards.py -k prune`
- [ ] [infra] T10 운영 파기 활성화 절차 (Q6 승인 시, 사람이 실행) -- 선행 조건은 T3·T4 배포, `retentioncheck` 결과(COMPLETED=0 또는 Q 결정), 직전 백업, 계정 삭제 E2E(테스트 계정)다. 그다음 `envapply`로 `SSABANGPALBANG_MEMBER_PURGE_ENABLED=true`를 넣는다. 현재 `envapply`는 파기 플래그를 바꾸지 않으므로 플래그 전용 승인 단계 추가가 필요하다. 이 경우 `F104_CD_RECOVERY_STATUS.md` 8-1을 갱신한다.
  - Acceptance: 켠 뒤 첫 정각 실행에서 기한이 된 PENDING이 COMPLETED가 되고, 대상 회원의 인벤토리 "파기" 행 수가 0이다.
  - 검증: T11에 건수로 기록(수동)
- [ ] [docs] T11 `docs/review/BE-016_VERIFICATION.md` (신규) -- T3·T6·T7 테스트 결과, 로컬 E2E 결과, 운영 `retentioncheck` 결과(건수만)를 기록한다. 로컬 E2E는 테스트 계정으로 탈퇴 → 유예 시각을 당긴 DB로 파기 → 인벤토리 행별 0행 확인 순서로 한다. 로그 grep 결과는 Design Notes C표의 각 지점을 "제거됨/허용/남음"으로 판정한다.
  - Acceptance: C표 모든 행에 판정이 있다. 인수 조건 "실제 삭제/로그 검증"에 대응한다.
  - 검증: 리뷰어 수동 확인

**Acceptance Criteria:**
- Given 인벤토리 문서, when 172 담당자가 문의 원본 처리 규칙을 찾으면, then 5절 172 소절에 "미처리 30일, 목적 달성·취소·철회 시 삭제, 증빙 Q8, 탈퇴 시 처리, 백업은 Q1 기간 경과 시 소멸"이 있다.
- Given 탈퇴 회원 A가 B를 팔로우했고 C의 스터디에 소개글 "테스트 소개"로 신청했다, when 파기가 실행되면, then `notification` 중 `actor_id=A`이고 type이 `MEMBER_FOLLOWED`·`STUDY_APPLICATION_SUBMITTED`인 행이 0이고, A의 신청 `intro`가 NULL이다.
- Given ai 컨테이너 `LOG_LEVEL=DEBUG`, when STT 음성을 내려받으면, then 로그에 `X-Amz-Signature`가 0건이다.
- Given 처리되지 않은 DB 제약 위반, when 500으로 응답하면, then backend 로그에 위반 값 문자열이 0건이다.
- Given 운영 `retentioncheck`, when 실행하면, then 개인정보 값 없이 건수·설정값만 출력하고 조회가 하나라도 실패하면 FAIL로 끝난다.

## Spec Change Log

- 2026-10-29 초안. baseline은 지정 커밋 `91b2f3a`다. 로컬 `develop`이 `origin/develop`(`5423209`)보다 뒤에 있다. origin에는 V81(`add_checklist_item_selection_reason`), V82(`add_admin_audit_log_target`, 관리자 신고 대상 열람 감사), `infra/cd/ops/ragenable.sh`(챗봇 RAG 운영 활성화 절차)가 더 있다. 구현 착수 전에 origin/develop로 rebase해서 다음을 다시 확인한다. (1) 새 테이블 유무 (2) Flyway 번호 (3) RAG 활성 여부.

- 2026-10-29 승인. Ask First Q1~Q12 결정을 Boundaries "확정 결정"에 기록. baseline을 `origin/develop` `5423209`로 갱신(V81·V82는 컬럼 추가만, 새 테이블 없음 확인). 작업 브랜치 `feature/S15P31F104-55-data-retention`. T10은 절차 문서화까지로 축소(`envapply` 코드 변경 없음).

## Design Notes

### A. 데이터 인벤토리 (코드 근거, 2026-10-29)

활성 판정 기준은 운영 Compose 기본값(`infra/docker-compose.prod.yml`)과 `.env.prod.example`, 그리고 `docs/ops/F104_CD_RECOVERY_STATUS.md` 운영 확인 기록이다. 서버 실제 `.env.prod`와 다를 수 있는 항목은 "확인 필요"로 적고 T8이 확정한다. core 앱 빌드에서 진입점을 숨겨도 서버 API가 켜져 있으면 gps 빌드·구버전 앱으로 수집이 가능하므로 "활성(서버)"으로 본다.

#### A-1. DB (PostgreSQL `postgres-prod-data`)

| 자료 | 저장 위치(근거) | 단계 | 활성 | 현재 보존·삭제 동작 | 탈퇴 파기 시 |
|---|---|---|---|---|---|
| 계정(이메일·비밀번호 해시·닉네임·프로필 URL·연령대·동의 플래그) | `member` V1:34, `Member.anonymize()` `member/domain/Member.java:144` | core | on | 탈퇴 시 `status=WITHDRAWN`, 행 유지 | 익명화(이메일·닉네임 임의값, 해시·연령대·동의 NULL/false). 행·`created_at`은 남음 |
| 소셜 계정(provider·소셜 ID·이메일) | `social_account` V1:64 | core | on | 계정과 같이 유지 | 삭제 `MemberDataPurgeRepository.java:29` |
| 온보딩 선호(목적·가구·예산·관심 지역·우선순위) | `member_preference` V1:51 | gps(core는 온보딩 건너뜀, PLAY_CORE_SCOPE 5절②) | on(서버) | 유지 | 삭제 :33 |
| 관심 단지·관심 리포트 | `apartment_favorite` V1:151, `report_favorite` V1:353 | core / gps | on | 회원이 해제할 때까지 | 삭제 :37, :41 |
| 팔로우·차단 | `follow` V1:83, `member_block` V59 | 후속(UGC) | on | 유지 | 양방향 삭제 :45, :50 |
| 알림(수신) | `notification` V1:92 (`recipient_id`) | gps/후속 | on | **보존 상한 없음** | 삭제 :55 |
| 알림(본인이 actor). 팔로우·신청 본문에 닉네임이 들어감 | `MemberFollowService.java:206`, `StudyNotificationPortImpl.java:38` | 후속 | on | 상한 없음 | **남음(갭 G3)** |
| 쪽지(보낸 것) = `notification.type='MESSAGE'`, body=본문 | `MemberMessageWriter.java:31`, `Notification.java:23` | 후속 | on | 상한 없음 | **남음(갭 G4, Q3a)** |
| FCM 토큰·deviceId | `fcm_token` V1:74 | gps(core는 등록 안 함, PLAY_CORE 5절⑤) | `FCM_ENABLED` 확인 필요(compose 기본 false, example true) | 기기별 갱신. 로그아웃은 `DELETE /{deviceId}/fcm-token`. 무효 토큰 정리 없음 | 탈퇴 접수 즉시 삭제 `MemberWithdrawalService.java:113` + 파기 :59 |
| 탈퇴 원장 | `member_withdrawal` V41 | core | on | **보존 상한 없음(Q10)** | 유지(COMPLETED 기록) |
| 신고(신고자·대상·사유·설명·스냅샷) | `content_report` V57·V67 | 후속 | on | PM-010: 처리 후 1년, 스냅샷은 이의제기 종료 시 파기. **정리 작업 없음(G9)** | `reporter_id` NULL :64 |
| 챗봇 대화·메시지(질문 원문) | `chatbot_conversation`·`chatbot_message` V1:479·487 | 후속(AI) | AI `RAG_ENABLED` 확인 필요(example false, origin/develop `ragenable.sh`로 켜는 중) | **상한 없음(Q4)** | 삭제 :69, :77 |
| 챗봇 "내 위치" 좌표 | 요청 DTO `ChatbotMessageCreateRequest.java:31`(`validLocation()` 호출처 없음) | gps | on(수신만) | 저장·전달·로그 없음 | 해당 없음 |
| 임장 시작 위치 해시 | `field_visit_start_request.request_fingerprint` V11:10·23(`studyId\|lat %.7f\|lng` SHA-256, `FieldVisitStartFingerprint.java:19`) | gps | on | **상한 없음(Q4/Q9)**. 솔트 없는 해시라 재식별 가능한 위치 파생값으로 취급 | 삭제 :82 |
| 임장 경로 | `field_visit_route(.geometry)`·`_waypoint` V18·V19 | gps | on | 유지 | 남김. 단지 좌표 기반 공용 경로(`FieldVisitRouteService.java:125`), API.md 3298 |
| 임장 궤적(기기 FGS) | 기기 내부만(`GPS_LOCATION_DECLARATION.md` 1절 #5) | gps | on(앱) | 서버 전송 없음. 로그아웃 시 기기에서 삭제 | 해당 없음 |
| 현장 기록(메모·사진 ID·STT 상태) | `field_record` V1:300 | gps | on | 유지(리포트 근거) | `text_content` NULL + soft delete :102 |
| STT 전사 구간 | `field_record_transcript_segment` V52 | gps | on(`STT_ENABLED=true`) | 유지 | 삭제 :92 |
| STT·사진 작업 원장 | `stt_job`·`stt_job_attempt` V5, `photo_job` V45 | gps | STT on / 사진 작업 off(`PHOTO_JOB_ENABLED` 미전달) | 유지(ID·코드만) | 남김(API.md 3298) |
| 파일 메타(원본 파일명·S3 키) | `file_meta` V1:219 | gps/후속 | on(`MEDIA_GATEWAY_ENABLED=true`) | `STT_AUDIO`만 `expires_at`=+24h(`MediaMutationService.java:122`) | `original_name` NULL :113, 용도별 `expires_at` 당김 :116, :175 |
| 비식별 사본 메타 | `file_derivative` V43 | 후속 | off(`DEIDENTIFICATION_ENABLED` 미전달) | — | 파일 삭제 시 사본 먼저(`findFilesToErase` 정렬) |
| 채팅 | `chat_message` V1:235, `chat_read_status` V1:245 | 후속 | on | 유지 | deleteContents일 때만 본문 NULL :151. 읽음 상태는 남음 |
| 게시글·댓글·좋아요·첨부 | `post`·`post_comment`·`post_like`·`post_attachment` V1:365~404 | 후속 | on | 회원 삭제 시 soft delete(본문 유지) | deleteContents일 때 soft delete :126, :139. **본문은 DB에 남음(G5, Q3b)** |
| 스터디원 평가 | `member_review`·`member_review_tag` V28·V32 | 후속 | on | 유지 | 받은 것 삭제 :86, 쓴 것은 deleteContents일 때 :160 |
| 아파트 리뷰·작성 대기 | `apartment_review` V78, `apartment_review_pending` V68 | 후속 | on | 유지 | deleteContents일 때 `status=DELETED`(본문 유지) :165 |
| 스터디(제목·소개·목표)·공지·일정(모임 장소)·신청(소개글)·멤버 | `study`·`study_notice`·`schedule`·`study_application`·`study_member` V1:159~207 | gps | on | 유지 | 진행 중 스터디는 취소(`MemberDataPurgeService.java:75`). **본문·신청 intro는 남음(G6, Q3c·d)** |
| 리포트·근거·공개본·동의 | `report` V1:327, `report_evidence`, `report_publication(_consent/_photo_approval)` V79·V80 | 후속(AI) | 생성: `REPORT_KAFKA_ENABLED=false`(확인 필요) | 유지(스터디 공동 결과물) | 남김(고지됨) |
| RAG 문서(리포트 청크·임베딩) | `apartment_rag_document` V1:514(V35 384차원), AI `app/rag/db.py:62-110` | 후속(AI) | RAG 확인 필요 | 비가시 리포트는 검색 시 제외. 색인 CLI가 삭제(`_DELETE_INELIGIBLE_REPORT_DOCUMENTS`) | 남김(리포트와 동일). `_redact_personal_info` 적용 `report_documents.py:273` |
| AI 실행 이력 | `ai_execution_run/attempt/event` V47 | 후속 | on | 유지(코드·건수만, `AiExecutionWriter.java:252`) | 남김(`member_id` 익명화 회원) |
| 관리자 계정·감사 기록(login_id·IP) | `admin_account`·`admin_audit_log` V48(+origin V82 target) | 후속(운영) | on | PM-010: 1년. **정리 작업 없음(G9)** | 회원과 무관 |
| 사업자 계정(상호·사업자번호·담당자 이름·전화·이메일) | `business_account` V49·V50:13-16 | 후속(BM, 관리자 입력) | on(관리자 웹 221 미배포) | soft delete(V51). **기간 미정(Q7)** | 회원과 무관(`created_by_member_id`=관리자) |
| BM 광고 사진·분양·중개·파트너·매물 | V54~V60, V76·V77 | 후속(BM) | on(관리자) | `BmPhotoCleanupScheduler` 10분(사진 정리 의도) | 해당 없음(개인 회원 자료 아님) |
| BM 문의 | 테이블 없음(`inquiry/` 순수 모델, ERD.md 3~10) | 후속(172) | off(capabilities DISABLED) | — | 172가 생기면 인벤토리 6절 체크리스트 적용 |

#### A-2. 저장소·캐시·메시지

| 자료 | 위치(근거) | 단계 | 활성 | 보존·삭제 |
|---|---|---|---|---|
| 사진·음성·채팅 이미지·게시 첨부 원본 | S3(미디어 게이트웨이 Lambda, 저장소 밖), `MediaGatewayClient` | gps/후속 | on | 사용자 삭제 시 게이트웨이 삭제. 탈퇴 시 `MemberDataPurgeScheduler.eraseFiles` :50(100건/시). **STT 성공분만 정리 작업이 지움**(`SttResultHandler.java:88-97`). 실패·미요청 음성은 만료 후에도 남음(G7, Q11). pending 업로드 수명은 deferred-work 26행. S3 수명주기 규칙은 저장소에 없음(확인 필요) |
| Refresh Token | Redis `auth:refresh:{memberId}` `RefreshTokenStore.java:19`, TTL 30d(`application.yaml` jwt) | core | on | 로그아웃 revoke, 탈퇴 접수·파기 시 `revokeAll` |
| 비밀번호 재설정 코드·쿨다운·시도 | Redis `auth:password-reset:*:{email원문}` `PasswordResetCodeStore.java:21-24` | core | on | TTL(코드 10분). 키에 이메일 원문이 들어감(Deferred) |
| 소셜 가입 임시 토큰 | Redis `auth:social-signup:{sha256}` `SocialSignupTokenStore.java:19` | core | on | TTL |
| 웹 계정 삭제 OAuth state·확인 토큰 | Redis `account-deletion:*` `WebSocialAccountDeletionService.java:37-40` | core | on | 10분, `getAndDelete` |
| 공개 API 속도 제한(경로+IP) | Redis `rate-limit:public:{uri}:{ip}` `PublicEndpointRateLimitFilter.java:33,62` | core | on | 1분 |
| 신고 속도 제한 | Redis `rate-limit:content-report:{memberId}` | 후속 | on | 1시간 |
| 관리자 세션·로그인 실패 | Redis `admin:session:{sha256}`, `admin:login-failure:{loginId}` | 후속(운영) | on | idle/absolute TTL, 잠금 시간 |
| AI STT 결과 캐시(전사 원문 포함) | Redis `stt:attempt:{sttId}:{attemptNo}:result` `ai/app/config.py:218-222` TTL 604800s | gps | on | **7일 TTL. 탈퇴 파기와 무관하게 최대 7일 잔존** |
| AI 사진 작업 결과 캐시 | Redis `photo-job:attempt:*` `config.py:361-365` 7일 | 후속 | off | — |
| Redis 영속화 | `redis-server --appendonly` (`docker-compose.prod.yml` redis command) | 공통 | on | AOF로 디스크에 남음(위 TTL을 따름) |
| Kafka STT 요청·결과(objectKey, 전사 `textContent`) | `field-visit.stt.*.v1`(`application.yaml` stt.kafka), 토픽 retention 명시 없음 | gps | on | 브로커 기본값(일반적으로 7일, **확인 필요** T8) |
| Kafka 리포트 요청·DLT | `REPORT_KAFKA_RETENTION_MS` 604800000 | 후속 | off | 7일 |
| 홈 날씨 캐시(좌표 소수 3자리, 회원 무관) | Caffeine `HomeWeatherService.java:155-168` | gps | on | 메모리 15분~1시간 |
| 기기 저장(토큰·궤적) | 앱 SecureStore/모듈 상태 | core/gps | on | 로그아웃 시 궤적 삭제(GPS 문서 2절). 토큰은 deferred-work 2·6행 |

#### A-3. 서버·SDK 로그

| 로그 | 위치(근거) | 내용 | 보존 |
|---|---|---|---|
| app(Spring) stdout | `application-prod.yaml:87-90` INFO, `docker-compose.prod.yml:291-295` json-file | memberId·studyId 등 내부 ID, 예외 스택 | 10MB×5 크기 기준. **기간 미정(Q2)** |
| ai(FastAPI) stdout | `ai/app/main.py:32-35` INFO, compose :440-444 | httpx 요청 URL 포함(C표) | 같음 |
| nginx access/error | `infra/nginx/ssabangpalbang.conf:6-9,22-23` (`$uri`만, 쿼리 제외, `$remote_addr`·UA 포함) | IP·경로·UA | 호스트 logrotate. **저장소에 없음, 확인 필요(T8), 기간 Q2** |
| PostgreSQL 서버 로그 | 컨테이너 stdout | 오류 시 DETAIL에 값이 포함될 수 있음. `log_statement` 확인 필요 | 10MB×5 |
| 관리자 접근 기록 | `admin_audit_log` | login_id·IP·행위(+대상) | 1년(PM-010 #6) |
| CD/ops 로그 | `infra/cd/ops/*` `mask` | 마스킹 출력 | 호스트 |
| 앱 SDK | Mapbox(`@rnmapbox/maps` 10.3.5), expo-notifications(core 끔). 크래시·분석 SDK 없음(`frontend/package.json`) | Mapbox 텔레메트리 설정 코드 없음 | **확인 필요(Q12)** |

#### A-4. 백업

| 대상 | 위치(근거) | 현재 | 결정 |
|---|---|---|---|
| 배포 전 DB 덤프 | `$CFG/cd/db-auto-bootstrap-*/pre-migration.dump`, `$CFG/cd/ops-228/rehearsal-*/prod-*.dump` (`infra/cd/ops/envcheck.sh` 덤프 목록 출력) | 배포마다 생성, mode 600, **삭제 정책 없음**(`F104_CD_RECOVERY_STATUS.md` "덤프 보존 기간·삭제 정책 팀 결정") | Q1 |
| 수동 백업 도구 | `infra/scripts/backup-postgres.sh` | "daily, retain 7 days" 권고만. 스케줄러·자동 삭제 없음(`INF-007_OPERATIONS.md` Backup 절) | Q1 |
| S3 버전·복제 | 게이트웨이 Lambda 계정 설정(저장소 밖) | 확인 필요 | T8 범위 밖. 124에 "확인 필요"로 전달 |

#### A-5. 외부 전송(124 위탁·국외 이전 입력)

| 수신자 | 보내는 자료(근거) | 단계 | 활성 |
|---|---|---|---|
| Kakao·Naver OAuth | 인가 코드 → 소셜 ID·이메일 | core | on |
| SMTP(`MAIL_HOST`) | 이메일·재설정 코드 | core | on |
| AWS(S3·Lambda, ap-northeast-2) | 사진·음성·첨부 원본 | gps/후속 | on |
| OpenAI Whisper(`STT_PROVIDER=openai`, `.env.prod.example:176-178`) | 음성 원본 | gps | on |
| SSAFY GMS → Google Gemini(`GMS_GEMINI_ENDPOINT_URL` :45) | 체크리스트 개인화 입력, 챗봇 질문, 리포트 입력(현장 기록 텍스트) | 후속(AI) | 일부 on |
| Firebase FCM | 알림 제목·본문(채팅 미리보기 포함 `ChatMessagePushListener.java:112-120`), 토큰 | gps | 확인 필요 |
| Open-Meteo·Kakao 로컬·기상청 | 홈 위치 좌표(`HomeController.java:65-77`) | gps | on |
| Kakao 웹 검색(AI) | 재작성 질의 | 후속 | `WEB_SEARCH_PROVIDER=none`(example) |
| Mapbox | SDK 텔레메트리 | core | 확인 필요(Q12) |

### B. 갭 분석

| # | 갭 | 근거 | 조치 |
|---|---|---|---|
| G1 | 운영에서 파기 스케줄러가 꺼져 있다. 앱은 "14일 뒤 파기"를 고지한다 | `MemberDataPurgeScheduler.java:18-22`, compose :256, `F104_CD_RECOVERY_STATUS.md` 8-1·176 | T3·T4 후 T10(Q6) |
| G2 | 원장 없는 WITHDRAWN 회원 3명은 스케줄러가 처리하지 않는다 | `envcheck.sh:79`, 운영 확인 2026-10-27 | T4(Q5) |
| G3 | 탈퇴자 닉네임이 다른 회원의 알림 본문에 남는다 | `MemberFollowService.java:206`, `StudyNotificationPortImpl.java:38`, 파기는 `recipient_id`만 지움 :55 | T3 |
| G4 | 보낸 쪽지 본문이 deleteContents와 무관하게 남고, 고지에도 없다 | `MemberMessageWriter.java:31`, `settings.tsx:843-844` | T3(Q3a) + 고지 |
| G5 | 삭제 선택 시에도 게시글·댓글·리뷰 본문이 DB에 남는다(soft delete) | `MemberDataPurgeRepository.java:126-175` | Q3b |
| G6 | 스터디 신청 소개글, 스터디장 작성 본문이 남는다 | `study_application.intro` V1:184, `study` V1:159 | T3(intro), Q3c |
| G7 | STT 실패·미요청 음성이 24시간 만료 뒤에도 S3에 남는다. 만료 정리 작업이 없다 | `MediaMutationService.java:122`, 정리는 성공 시에만 `SttResultHandler.java:94` | T5(Q11) |
| G8 | 백업 덤프와 서버 로그의 보존 기간·삭제가 미정이다 | A-3·A-4 | Q1·Q2, T8·T9 |
| G9 | PM-010 확정 기간(신고 1년, 관리자 접근 1년)을 실행하는 정리 작업이 없다 | 스케줄러 목록(`@Scheduled` 9개)에 없음 | Deferred. 운영 시작(2026-07) 후 1년 도래 전 |
| G10 | 활성 회원의 챗봇 대화·알림·시작 위치 해시에 보존 상한이 없다 | A-1 | Q4. 결정 시 후속 Task |
| G11 | AI STT 결과 캐시(Redis 7일)와 Kafka STT 토픽에 전사 원문이 파기 후 최대 7일 남는다 | `config.py:222`, A-2 | 인벤토리에 "최대 7일 잔존" 고지(T1). 코드 변경 없음 |
| G12 | 무효 FCM 토큰 정리가 없다 | `FcmTokenService`에 UNREGISTERED 처리 없음 | Deferred |
| G13 | 백업 복원 시 백업 이후 접수된 탈퇴가 사라진다(원장이 DB 안에만 있음) | `member_withdrawal`만 원장 | Q1 절차(D절 메모) |

### C. 로그 노출 지점

| # | 위치 | 노출 | 판정·조치 |
|---|---|---|---|
| L1 | `ai/app/providers/audio_store.py:69-75`, `photo_store.py:74-78` + httpx INFO(`main.py:32-35`) | S3 **서명 다운로드 URL**(`X-Amz-Signature`) | 제거, T7 |
| L2 | `ai/app/providers/web_search_provider.py:136-140` + httpx INFO | Kakao 검색 `?query=`(질문 파생) | 제거, T7(현재 provider=none이라 잠재 노출) |
| L3 | `ai/app/services/chatbot_answer_service.py:294` | 챗봇 재작성 검색어(질문 원문 fallback, :336·:357) | 길이만, T7 |
| L4 | `backend/.../global/error/GlobalExceptionHandler.java:182`, `chat/controller/ChatMessageExceptionHandler.java:35` | 처리되지 않은 DB 예외 메시지(`Key (email)=(…)` 등 값) | 클래스·SQLState만, T6 |
| L5 | FCM 실패 로그 `ChatMessagePushListener.java:137`, `MemberFollowPushListener.java:56` 외 3곳 | deviceId + Firebase 예외 객체 | 허용(토큰은 없음, deviceId는 앱 설치 ID). T11에서 실제 메시지 확인 |
| L6 | `FcmTokenService.java:54,193` | FCM 토큰 | 마스킹됨(`FcmTokenMasker`), 허용 |
| L7 | `auth/email/LoggingEmailSender.java:19` | 이메일·재설정 코드 | `@Profile({"local","test"})`, 운영 제외. 허용 |
| L8 | `demoseed/DemoSeedService.java:143,145` | 시드 계정 이메일 | 데모 실행 전용. 허용 |
| L9 | `fieldvisit/distribution/VoiceDistributionService.java:94,97` | `exception.getMessage()` | 메시지가 고정 문구+HTTP 코드(`RestVoiceDistributionAiClient.java:28-37`). 허용 |
| L10 | `apartment/admin/AdminGeocodingService.java:81` | 관리자 주소 검색 예외 메시지 | 단지 주소(개인 아님). 허용 |
| L11 | nginx `ssabang_safe` | IP·UA·경로(쿼리 제외) | 허용. 기간 Q2 |
| L12 | Redis 키 `auth:password-reset:*:{email}` | 로그 아님. 키에 이메일 원문 | Deferred(해시 키) |
| L13 | 정확 좌표 | backend 로그 0건(홈·임장 시작·챗봇 모두 미기록, `HomeWeatherService.java:43`은 `basis`만) | 허용(현상 유지). T11에서 grep 재확인 |
| L14 | JWT·Refresh 토큰 | backend·ai 로그 0건 | 허용 |
| L15 | 질문·전사 원문(STT) | ai `kafka_stt.py`는 sttId·상태만, `stt_segments.py:38-47`은 건수만 | 허용 |

### D. Ask First 상세 (후보값·근거 확인 필요 여부)

| Q | 결정 | 후보 | 근거·확인 필요 | 막는 Task |
|---|---|---|---|---|
| Q1 | 덤프 보존 기간·정리 방식·복원 후 재파기 | 7일(INF-007 권고), 14일(유예와 동일) | 법정 의무 없음으로 보이나 124 고지 문구와 맞춰야 함. 복원 절차: 복원 후 `retentioncheck`, 기한 도래 PENDING 자동 재파기. 백업 이후 탈퇴는 앱 로그 `memberId` 탈퇴 접수 1줄을 남겨 재적용하는 안을 제안 | T9 |
| Q2 | app·ai·nginx 로그 보존 | 30일 / 90일 | 안전성 확보조치 기준 제8조의 접속기록 1년은 "개인정보취급자" 접속기록으로 `admin_audit_log`에 적용(PM-010). 일반 로그 기간은 **법령 재확인 필요(Dani)** | T8 출력 후 결정 |
| Q3 | 파기 범위 추가 (a)쪽지 (b)soft delete 본문 비움 (c)스터디장 본문 (d)신청 intro | (a) deleteContents일 때 삭제 (b) 비움, 신고 대응은 `content_report.snapshot`이 별도 보관 (c) 남김+고지 (d) 항상 NULL | 제품 결정 | T3 |
| Q4 | 활성 회원 자료 상한 | 챗봇 대화: 탈퇴 시까지 / 마지막 대화 후 1년. 알림 90일. 시작 위치 해시: 세션 종료 후 30일(멱등 목적 달성) | 제품 결정. 위치 해시는 127과 함께 | 후속 Task |
| Q5 | 원장 없는 탈퇴 3명 | V83 backfill(`requested_at`=deleted_at, 14일 후 파기) / 운영자 수동 | 비가역 | T4 |
| Q6 | 파기 플래그 활성 시점·승인자 | T3·T4 배포 + E2E 직후, 11/10 14:06 KST(가장 이른 기한) 전 | 운영 승인 | T10 |
| Q7 | 사업자 담당자 연락처 | 업체 삭제 시 즉시 비움 / 거래 발생 시 5년 | 전자상거래법 계약 기록 5년은 실제 거래(과금) 존재 시에만 해당 가능. **법적 확인 필요**. 현재 과금 미구현 | 인벤토리 기재만 |
| Q8 | 172 문의 증빙 | 1년 / 3년 | 동의 증빙 기간 법정 기준 **확인 필요**(BM-INQUIRY-FOUNDATION "미정") | 172 |
| Q9 | 127 위치 확인자료 | 6개월 | 위치정보법 제16조②(이용·제공사실 확인자료 자동 기록·보존). 적용 여부는 144(Dani) 결과에 따라 **확인 필요** | 127 |
| Q10 | 탈퇴 원장 보존 | 파기 완료 후 1년 / 영구(개인정보 없음) | 파기 이행 증빙 목적 | 인벤토리 |
| Q11 | 실패 STT 음성 24h 정리 | 만료 즉시 삭제 | 만료 후 재시도는 이미 거부(`SttRetryTransaction.java:149-150`) | T5 |
| Q12 | Mapbox 텔레메트리 | 끄기(`setTelemetryEnabled(false)`) / 선언 | Play 데이터 보안 선언 영향, FE·124 | Deferred(FE) |

## Verification

**Commands:**
- `cd backend && ./gradlew test --tests '*MemberWithdrawalPostgresTest' --tests '*MemberDataPurge*' --tests '*ExceptionHandlerLogTest'` -- 모두 통과. 기존 파기 테스트도 회귀 없음
- `cd backend && ./gradlew test` -- 전체 통과(V83 적용 포함)
- `cd ai && pytest tests/test_logging_hygiene.py tests/test_chatbot_search_rewrite.py tests/test_media_gateway_audio_store.py tests/test_media_gateway_photo_store.py` -- 통과
- `bash infra/cd/ops/tests/stub_test.sh` -- `retentioncheck` 케이스 통과, 마스킹 샘플 미노출
- `python -m pytest infra/cd/sim/test_migration_review.py infra/scripts/tests/test_backup_restore_guards.py` -- V83 검토 통과, prune 가드 통과(T9 시)
- `rg -n "모든 백업에서 즉시" docs` -- 0건
- `rg -n -i "logger\.(info|warning).*(question|query)\b" ai/app/services` -- 원문 인자 0건

**Manual checks (if no CLI):**
- 로컬 E2E: 테스트 계정 A로 팔로우·신청·쪽지·챗봇·임장 기록을 만든다. 탈퇴 후 DB에서 `purge_scheduled_at`을 과거로 당기고 `ssabangpalbang.member.purge.enabled=true`로 1회 실행한다. 인벤토리 "삭제" 행을 SQL로 확인해 0행인지 보고, 저장소 객체 삭제(게이트웨이 404)도 확인한다.
- 운영(승인 후): `Invoke-F104Ops -Step retentioncheck`를 실행한다. 출력은 건수만 T11에 옮긴다.
- 웹 `/account/delete` 안내 목록이 API.md 처리 기준과 같은 항목인지 대조한다.

## Deferred

- 앱 탈퇴 안내 문구(`frontend/app/(app)/settings.tsx:836-858`)를 T3·Q3 결정 범위(쪽지·신청 소개글)와 맞춘다. frontend-dev가 맡는다.
- core 지도 Mapbox 텔레메트리 끄기 또는 Play 데이터 보안 선언 반영(Q12). 근거는 `frontend/package.json` `@rnmapbox/maps` 10.3.5이며 텔레메트리 설정 코드가 없다.
- PM-010 확정 기간 정리 작업: `content_report` 처리 후 1년(처리 시각 컬럼이 없어 종결 상태의 `updated_at` 사용 또는 컬럼 추가), 스냅샷 이의제기 후 파기, `admin_audit_log` 1년 초과분. 운영 시작 후 1년이 아직 안 됐다.
- Q4 결정 시 챗봇 대화·알림·시작 위치 해시 보존 상한 정리 작업.
- 무효 FCM 토큰(UNREGISTERED) 삭제. 현재 `FcmTokenService`에는 다른 소유자 중복 정리만 있다.
- 비밀번호 재설정 Redis 키를 이메일 원문 대신 해시로 바꾼다(`PasswordResetCodeStore.java:106-114`).
- S3 버킷 수명주기·버전 관리와 pending 업로드 정리 확인(게이트웨이 Lambda 계정, deferred-work 26행과 합침).
- 탈퇴 회원 AI STT 결과 캐시·Kafka 토픽 즉시 삭제. 현재는 최대 7일 잔존을 고지하는 것으로 처리한다.
