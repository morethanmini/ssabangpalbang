---
title: '알림함 1:1 쪽지의 차단 재확인·알림 숨김·쪽지 신고 대상 추가 (BE-034, 7일 제재는 110 연결 지점만)'
type: 'feature'
created: '2026-10-30'
status: 'approved'
baseline_commit: 'f9f4137'
jira: 'S15P31F104-147'
context:
  - '_workspace/2026-10-30-002-s15p31f104-147/00_input_request.md (Jira 원문, 이상민 댓글 2026-10-26)'
  - 'docs/requirements/PM-009.md (7일 소통 제한: 막는 쓰기 68행 쪽지, 거부 응답 87~91행, 저장 위치 118행)'
  - 'docs/requirements/PM-010.md (신고 역할 29행: COMMUNITY 관리자가 커뮤니티·채팅 신고·스냅샷 열람)'
  - 'docs/API.md 29232~ (쪽지 전송), 13901~ (알림 목록), 36684~ (콘텐츠 신고 접수), 37033~ (사용자 차단), 27974 (BE-035 채팅 차단 반영 선례)'
  - 'docs/review/spec-s15p31f104-221.md (CHECK 교체 대신 별도 테이블을 고른 Q6 선례, 62행)'
  - 'infra/cd/flyway_history_gate.py (classify, 47~49행 BLOCKED)'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 팔로잉 쪽지는 `notification`(type `MESSAGE`) 한 행으로 저장된다. 107에서 차단하면 양방향 팔로우를 끊어서 쪽지가 막히지만, 그 검사는 저장 트랜잭션 밖에서 한다(`MemberMessageService.java:72~79`). 그래서 검사와 저장 사이에 차단이 커밋되면 쪽지가 저장되고, 커밋 직후 FCM도 차단 여부를 다시 보지 않고 나간다(`MemberMessagePushListener.java:27~`). 차단한 사람이 전에 보낸 쪽지·팔로우 알림은 알림함과 안 읽은 수(홈 배지 포함)에 그대로 남는다. 쪽지는 신고 대상 종류(`ContentReportTargetType`)에 없어서 받은 사람이 신고할 수 없고, 관리자도 증거를 볼 수 없다. 남의 프로필 팔로잉 목록은 나를 차단한 회원에게 `canFollow=true`를 준다. 그 회원을 팔로우하면 403이 난다.

**Approach:** (1) 쪽지 저장 트랜잭션 안에서 팔로우 행을 공유 잠금(`FOR SHARE`)으로 다시 읽는다. 양방향 차단도 여기서 다시 확인하고, 쪽지·팔로우 FCM 리스너는 보내기 직전에 차단을 한 번 더 확인한다. (2) 알림 목록과 모든 안 읽은 수에서 **내가 차단한 회원**이 보낸 `MESSAGE`·`MEMBER_FOLLOWED` 알림을 조회 시점에 뺀다. 데이터는 바꾸지 않으므로 차단을 풀면 다시 보인다. (3) 신고 대상 `MESSAGE`를 추가해 받은 사람만 신고할 수 있게 한다. 쪽지 본문은 스냅샷으로 남고 `COMMUNITY` 관리자만 본다. (4) 프로필 팔로잉 목록의 `canFollow`·`canSendMessage`에 역방향 차단을 반영한다. 7일 소통 제한은 현재 데이터·검사기가 없어서 110(BE-025)이 만든다. 이번 작업은 쪽지 API에 넣을 위치와 순서만 확정한다(Q1).

## Boundaries & Constraints

**Always:**
- 107 결정을 유지한다. 차단하면 양방향 팔로우를 끊고, 해제해도 팔로우를 되살리지 않는다. 차단 중 팔로우는 `403 MEMBER_BLOCKED_RELATION`이다. 프로필 `canFollow`·`canSendMessage`는 어느 쪽이 차단해도 false이고, 상대가 나를 차단했다는 사실(`isBlocked`)은 드러내지 않는다.
- 쪽지 전송 오류 코드 순서는 지금과 같다. 입력 오류(400) → 발신자 탈퇴(`AUTH_MEMBER_WITHDRAWN`) → 본인(`MEMBER_MESSAGE_SELF_NOT_ALLOWED`) → **멱등 기존 결과(200 `MEMBER_MESSAGE_ALREADY_SENT`)** → 수신자 없음(404) → 팔로우 없음(403 `MEMBER_MESSAGE_FOLLOW_REQUIRED`) → 규칙 미동의(403 `UGC_RULES_AGREEMENT_REQUIRED`) → 저장. 저장 트랜잭션 안의 재확인이 실패하면 팔로우 행이 없을 때 `MEMBER_MESSAGE_FOLLOW_REQUIRED`, 팔로우는 있는데 차단이 있으면 `MEMBER_BLOCKED_RELATION`을 준다. 새 ErrorCode는 만들지 않는다.
- 같은 `clientMessageId` 재전송이 이미 저장된 쪽지를 다시 응답하는 것은 우회로 보지 않는다(Design Notes D1). 새 알림 행·새 이벤트·새 FCM이 생기지 않아야 한다.
- 알림 숨김은 조회 시점 필터다. 대상은 `type IN ('MESSAGE','MEMBER_FOLLOWED')`이면서 `actor_id`가 **로그인 회원이 차단한 회원 ID**인 행이다. 나를 차단한 회원이 보낸 알림, 스터디·리포트·임장·시스템 알림은 숨기지 않는다(BE-035 "차단당한 쪽·제3자 이력은 바뀌지 않는다"와 같은 기준). `actor_id IS NULL` 행은 항상 보인다.
- 숨김 기준 하나를 `GET /api/v1/notifications`의 `content`와 `unreadCount`, `PATCH /{id}/read`·`PATCH /read-all` 응답의 `unreadCount`, 홈 `unreadNotificationCount`에 똑같이 쓴다.
- 차단 목록이 비어도 쿼리가 깨지지 않아야 한다. JPQL `NOT IN`에 빈 컬렉션을 넘기지 않는다(D3).
- 쪽지 신고는 받은 사람(`recipient_id = 신고자`)만 할 수 있다. 피신고자는 `actor_id`, 스냅샷은 신고 당시 `body`다. 신고자 응답(`ContentReportResponse`)에 스냅샷을 넣지 않는다. 스냅샷은 관리자 신고 대상 상세(`COMMUNITY` 경로, 열람 감사 기록 `REPORT_TARGET_VIEWED`)에서만 보인다.
- Flyway는 `V89`다(2026-10-30 `origin/develop` f9f4137 최고 V88). 병합 직전에 다시 확인한다. 데이터 변경 SQL(INSERT/UPDATE/DELETE)은 쓰지 않는다. 제약 이름 `ck_content_report_target_type`은 유지한다(`Be033ErdV7ConstraintPostgresTest` 목록이 이름으로 검사한다).
- 7일 제재 테이블·서비스·ErrorCode는 만들지 않는다(Q1 추천 A). 110이 쪽지 API에 검사를 붙일 위치는 D5에 적는다.

**Ask First:** (추천안은 Design Notes D1~D7)
- Q1 **7일 제재 경계.** 현재 코드에 회원 제재 데이터·서비스·검사기가 없다(근거는 Design Notes "코드 조사"). 선택지는 셋이다. **A(추천):** 147에서는 제재를 만들지 않는다. PM-009:68이 쪽지 API를 110의 "막는 쓰기"에 넣었고 오류 코드 이름도 110이 정한다(PM-009:89). 147은 검사를 넣을 위치·순서(D5)만 확정하고, Jira 인수 조건 중 "제재 전송" 테스트는 110 머지 후 110 테스트로 확인한다. **B:** 147이 `moderation` 패키지에 빈 포트 인터페이스(항상 허용하는 기본 구현)를 만들고 110이 구현을 바꾼다. 이름·시그니처를 이상민과 먼저 합의해야 한다. **C:** 147이 최소 제재 테이블과 검사기를 만든다. 105·110 설계와 충돌하므로 추천하지 않는다.
- Q2 **쪽지 신고 대상 추가와 V89.** `MESSAGE`를 넣으려면 `ck_content_report_target_type` CHECK를 `DROP` 후 `ADD`로 바꿔야 한다. 이 형식은 CD 게이트 `classify`에서 `REVIEW_REQUIRED`(NON_ADDITIVE_STATEMENT)로 걸린다. 로컬 실행 결과는 초안 V89, V82, V78 모두 `['ALTER TABLE … DROP CONSTRAINT ck_…']`다. 같은 제약을 같은 방식으로 바꾼 V78과 V82는 운영에 적용됐다(BE-031.md:106 "V81→V82 … 운영 적용 성공"). 다만 `infra/cd/ops/deploy.sh:41~42`의 운영 배포 경로는 이 게이트가 막는다. 221은 같은 문제를 별도 테이블로 피했다(spec-s15p31f104-221.md:62). **추천: V89에서 CHECK를 교체하고 Dani에게 승인을 받는다(V78·V82와 같은 컨트롤러 자동 부트스트랩 경로).** 대안 1은 쪽지 신고를 이번 범위에서 빼고 Deferred로 두는 것이다. 이 경우 Jira "신고 증거 관리자 전용" 항목이 미완으로 남는다. 대안 2는 별도 `member_message_report` 테이블이다. 신고함·감사·보존 경로가 둘로 갈라지므로 추천하지 않는다.
- Q3 **알림 숨김 정책(이상민 메모).** **추천:** Always에 적은 조회 시점 필터를 쓴다(종류 `MESSAGE`·`MEMBER_FOLLOWED`, 내가 차단한 발신자, 해제하면 다시 보임, 데이터 변경 없음). `read-all`은 숨긴 행도 함께 읽음 처리한다(지금과 같다). 숨긴 알림을 ID로 직접 읽는 `PATCH /{id}/read`도 지금처럼 허용한다(D4). 대안은 차단할 때 해당 알림을 읽음 처리하거나 삭제하는 것이다. 되돌릴 수 없고 탈퇴 파기(55·230)와도 얽힌다.
- Q4 **프론트 범위와 담당.** (a) 차단·해제 성공 뒤 알림·홈 요약 캐시 무효화와 쪽지 화면의 `MEMBER_BLOCKED_RELATION` 처리는 꼭 필요하고 작다. **추천: 147에 포함.** (b) 알림함 `MESSAGE` 항목의 신고 진입점(`ContentReportSheet` 재사용)은 Q2를 A로 정할 때만 의미가 있다. **추천: 147에 포함하고 FE 담당을 지정한다.** 101(박효정, 진행 중)에 넣는 쪽을 원하면 T8을 101로 넘긴다.
- Q5 **다른 수신자에 같은 `clientMessageId`를 재사용하는 경우.** 멱등 키가 `member-message:{senderId}:{clientMessageId}`라 수신자가 빠져 있다. 지금은 B에게 보낸 쪽지의 결과(수신자 B 정보)를 C에게 보낸 요청에 200으로 돌려준다(`MemberMessageService.java:60~69`). 새 발송은 아니므로 우회는 아니다. **추천: 147에서 고친다.** 기존 행의 `recipientId`가 path `memberId`와 다르면 `400 COMMON_INVALID_REQUEST`, `data = {field: "clientMessageId", reason: "다른 회원에게 이미 사용한 clientMessageId입니다."}`를 준다. 새 ErrorCode는 만들지 않는다. 대안은 Deferred로 미루는 것이다.
- 구현 중 다음이 드러나면 멈추고 묻는다. 110 브랜치가 먼저 머지돼 `MemberMessageService`에 제재 검사가 이미 있을 때, 그리고 `origin/develop`에 V89가 이미 있을 때다.


**확정 결정 (2026-10-30, 담당자 mandy9766 승인):**
- Q1 → A. 147에서 제재 데이터·검사기를 만들지 않는다. `MemberMessageService`에서 멱등 경로 뒤, `ugcRulesAgreementService.requireAgreed` 앞에 110이 연결할 위치만 주석으로 표시한다. Jira "제재 전송" 인수 조건은 110 머지 후 확인.
- Q2 → **V89 포함.** `content_report` 대상 CHECK를 DROP/ADD로 교체해 `MESSAGE`를 추가한다(V78·V82와 같은 방식). Dani 사전 승인을 기다리지 않는다. 병합 직전 origin/develop 최고 번호를 다시 확인해 충돌 시 재번호한다. 데이터 변경 SQL은 쓰지 않는다.
- Q3 → 조회 시점 필터. 내가 차단한 발신자의 `MESSAGE`·`MEMBER_FOLLOWED`만 목록·모든 안 읽은 수(읽음/전체 읽음 응답, 홈)에서 제외. 데이터 변경 없음, 차단 해제 시 다시 보임.
- Q4 → (a) 차단·해제 뒤 알림·홈 캐시 무효화와 쪽지 화면 `MEMBER_BLOCKED_RELATION` 처리는 147(T7). (b) 알림함 쪽지 신고 진입점(T8)은 101(박효정)으로 넘긴다 — 147은 백엔드 신고 계약과 프론트 타입(`'MESSAGE'`)까지만, 화면 진입점은 만들지 않는다.
- Q5 → 147에서 수정. 같은 `clientMessageId`가 다른 수신자의 기존 쪽지면 400 `COMMON_INVALID_REQUEST`(field clientMessageId).

**Never:**
- 쪽지 본문·발신자 닉네임·FCM 토큰을 로그에 남기지 않는다. 지금처럼 notificationId·recipientId·사유 코드만 남긴다.
- 기존 알림 행을 수정·삭제하지 않는다. 숨김은 조회 조건으로만 한다. 마이그레이션에 데이터 변경 SQL을 넣지 않는다.
- 상대가 나를 차단한 사실을 프로필·팔로잉 목록 응답 필드로 드러내지 않는다(`isBlocked`는 내가 차단했을 때만 true).
- 제재 테이블, 제재 ErrorCode, 관리자 제재 API를 만들지 않는다(105·110·113 이상민 범위).
- `admin/` 아래 파일은 수정하지 않는다(사용자 미커밋 작업. 관리자 웹에는 신고 대상 종류 라벨이 없어서 바꿀 곳도 없다).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 정상 전송 | A→B 팔로우, 차단 없음, 새 clientMessageId | 201 `MEMBER_MESSAGE_SEND_SUCCESS`, `notification` 1행, 커밋 뒤 FCM 1회(동의·토큰 있을 때) | — |
| 차단 뒤 전송(수신자 B가 A 차단) | 107로 팔로우 삭제됨 | 403 `MEMBER_MESSAGE_FOLLOW_REQUIRED`, 행 0, FCM 0 | 사전 검사에서 거부 |
| 차단 뒤 전송(발신자 A가 B 차단) | 같음 | 403 `MEMBER_MESSAGE_FOLLOW_REQUIRED` | 같음 |
| 사전 검사 통과 뒤 차단 커밋(경합) | 서비스의 팔로우 검사 통과 → 차단 트랜잭션이 팔로우 삭제 커밋 → writer 진입 | writer의 `FOR SHARE` 재조회가 빈 결과 → 403 `MEMBER_MESSAGE_FOLLOW_REQUIRED`, 행 0, 이벤트 0 | REQUIRES_NEW 롤백 |
| writer가 먼저 잠금 | writer가 팔로우 행을 `FOR SHARE`로 잠근 뒤 차단 요청 | 쪽지 커밋이 먼저 되고 차단의 DELETE는 그 뒤에 진행된다. 쪽지는 차단 전 발송으로 남는다 | — |
| 팔로우·차단 공존 이상 상태 | follow 행 있음 + member_block 있음(D6 경합) | writer 재확인에서 403 `MEMBER_BLOCKED_RELATION`, 행 0 | — |
| 중복 탭·재시도 | 같은 sender·같은 clientMessageId·같은 recipient | 200 `MEMBER_MESSAGE_ALREADY_SENT`, 기존 notificationId, 새 행·이벤트·FCM 0 | 동시 요청은 유니크 충돌 뒤 기존 결과 |
| 차단 뒤 같은 clientMessageId 재전송 | 차단 전에 저장된 쪽지 | 200 `MEMBER_MESSAGE_ALREADY_SENT`(기존 결과 재응답, 새 발송 없음) | D1 |
| 거부된 요청 재전송 | 차단으로 403을 받은 clientMessageId로 다시 보냄 | 다시 403(저장된 적이 없어 멱등 행이 없음) | — |
| 다른 수신자에 clientMessageId 재사용(Q5 추천) | A가 B에게 X 저장, A가 C에게 X로 요청 | 400 `COMMON_INVALID_REQUEST`, `data.field=clientMessageId` | 새 행 0 |
| 팔로우 해제 뒤 전송 | A가 B 언팔로우 | 403 `MEMBER_MESSAGE_FOLLOW_REQUIRED`(지금과 같음) | — |
| 푸시 지연 중 차단 | 쪽지 커밋 → 리스너 실행 전 어느 쪽이든 차단 커밋 | FCM 0회. 쪽지 행은 남는다. 받은 사람이 차단했다면 알림함에서 숨겨진다 | 리스너가 `existsEither` 확인 뒤 건너뜀 |
| 팔로우 알림 푸시 중 차단 | 팔로우 커밋 → 리스너 전 차단 | FCM 0회 | 같음 |
| 기존 알림 숨김 | B가 A를 차단, B의 알림함에 A의 MESSAGE 2건(1건 안 읽음)과 MEMBER_FOLLOWED 1건(안 읽음), 다른 알림 3건(1건 안 읽음) | B의 목록에는 3건, `unreadCount=1`, 홈 `unreadNotificationCount=1` | — |
| 나를 차단한 사람 | A가 B를 차단(B는 차단 안 함). B의 알림함에 A가 보낸 MESSAGE가 있음 | B에게는 그대로 보이고 카운트에도 포함 | — |
| 차단 목록 비어 있음 | 차단 0명 | 목록·카운트가 지금과 같다 | 빈 목록 처리(D3) |
| 차단 해제 | B가 A 차단을 해제 | 숨겼던 A의 MESSAGE·MEMBER_FOLLOWED가 다시 보인다. 읽음 상태는 그대로이고 팔로우는 복원되지 않는다. 프로필 `canSendMessage=false`, `canFollow=true` | — |
| 숨긴 알림 직접 읽음 | 숨긴 알림 ID로 `PATCH /{id}/read` | 200(지금처럼 허용), 응답 `unreadCount`는 숨김 기준 | D4 |
| 프로필 팔로잉 목록: 나를 차단한 회원 | 뷰어 V, 목록의 회원 Y가 V를 차단 | Y 항목 `canFollow=false`, `canSendMessage=false`, `isFollowing=false` | — |
| 프로필 팔로잉 목록: 내가 차단한 회원 | V가 Y를 차단 | 지금처럼 목록에서 빠진다(`MemberRepository.java:191~196`) | — |
| 쪽지 신고(Q2=추천) | B가 받은 MESSAGE id=81 신고 | 201, `target_type='MESSAGE'`, `target_owner_id=A`, `snapshot=본문` | — |
| 남의 쪽지 신고 | C가 B의 알림 id=81 신고 | 404 `CONTENT_REPORT_TARGET_NOT_FOUND` | 존재를 숨긴다 |
| MESSAGE가 아닌 알림 id 신고 | targetType=MESSAGE, id=스터디 알림 | 404 `CONTENT_REPORT_TARGET_NOT_FOUND` | — |
| 발신자가 파기된 쪽지 | 55·230으로 행이 삭제됨 | 새 신고는 404. 기존 신고 스냅샷은 남는다 | — |
| 관리자 열람 | COMMUNITY 관리자 `GET /api/v1/admin/community/reports/targets/MESSAGE/81` | 스냅샷·본문 표시, 감사 기록 1행 | REVIEW·AI_OPS 경로는 400 |
| 7일 제재 중 전송 | 110 머지 전 | 영향 없음(Q1 A) | 110이 D5 위치에 추가 |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/ssafy/ssabangpalbang/member/service/MemberMessageService.java` -- 멱등 조회 뒤 수신자 불일치 400(Q5). 검사 순서 주석과 110 제재 검사 자리(D5) 주석을 단다. writer 호출 인자는 그대로 둔다.
- `backend/src/main/java/com/ssafy/ssabangpalbang/member/service/MemberMessageWriter.java` -- REQUIRES_NEW 트랜잭션 안에서 `followRepository.findForShare`가 비면 `MEMBER_MESSAGE_FOLLOW_REQUIRED`, `memberBlockRepository.existsEither`가 참이면 `MEMBER_BLOCKED_RELATION`을 던지고, 통과해야 저장·이벤트 발행.
- `backend/src/main/java/com/ssafy/ssabangpalbang/member/repository/FollowRepository.java` -- `@Lock(PESSIMISTIC_READ)` 단건 조회 `findForShare(followerId, followingId)` 추가(PostgreSQL `FOR SHARE`).
- `backend/src/main/java/com/ssafy/ssabangpalbang/member/event/MemberMessagePushListener.java` -- 토큰 조회 전에 `memberBlockRepository.existsEither(recipientId, senderId)`면 건너뛴다.
- `backend/src/main/java/com/ssafy/ssabangpalbang/member/event/MemberFollowPushListener.java` -- 같은 재확인(recipientId, followerId).
- `backend/src/main/java/com/ssafy/ssabangpalbang/notification/service/NotificationVisibility.java` (신규) -- `List<Long> hiddenActorIds(Long memberId)`(빈 목록이면 센티널 `List.of(0L)`), `long countVisibleUnread(Long memberId)`.
- `backend/src/main/java/com/ssafy/ssabangpalbang/notification/repository/NotificationRepository.java` -- `findSnapshotPage`에 `hiddenActorIds` 조건 추가, `countVisibleUnread(recipientId, hiddenActorIds)` JPQL 추가. 기존 `countByRecipientIdAndIsReadFalse`는 남긴다(호출처는 0이 된다).
- `backend/src/main/java/com/ssafy/ssabangpalbang/notification/service/NotificationService.java` -- 99·171·194행 카운트를 `NotificationVisibility.countVisibleUnread`로, 68행 페이지 조회에 `hiddenActorIds` 전달.
- `backend/src/main/java/com/ssafy/ssabangpalbang/home/service/HomeCoreService.java` -- 64행 카운트를 `countVisibleUnread`로.
- `backend/src/main/java/com/ssafy/ssabangpalbang/member/repository/MemberRepository.java` -- `findPublicProfileFollowings`(215행) SELECT에 `blockedViewer` 열 추가: `EXISTS(SELECT 1 FROM member_block mb2 WHERE mb2.blocker_id = m.id AND mb2.blocked_id = :viewerId)`.
- `backend/src/main/java/com/ssafy/ssabangpalbang/member/repository/PublicProfileFollowingRow.java` -- `Boolean getBlockedViewer()` 추가.
- `backend/src/main/java/com/ssafy/ssabangpalbang/member/dto/response/PublicProfileFollowingResponse.java` -- 46·47행에 `&& !blockedViewer` 반영.
- `backend/src/main/java/com/ssafy/ssabangpalbang/moderation/domain/ContentReportTargetType.java` -- `MESSAGE` 추가(Q2).
- `backend/src/main/resources/db/migration/V89__add_content_report_message_target.sql` (신규) -- CHECK 교체(Q2).
- `backend/src/main/java/com/ssafy/ssabangpalbang/moderation/repository/ContentReportTargetReader.java` -- `case MESSAGE -> readMessage(targetId, reporterId)` 추가.
- `backend/src/main/java/com/ssafy/ssabangpalbang/moderation/service/AdminModerationQueryService.java` -- `permissionOf`(51행)에 `MESSAGE` → `COMMUNITY`.
- `backend/src/main/java/com/ssafy/ssabangpalbang/moderation/repository/AdminModerationQueryRepository.java` -- `contentSelect`(257행)에 `case MESSAGE` 추가(D7). `searchSpec`은 default로 남긴다(쪽지 검색 화면 없음).
- `frontend/src/features/member/memberBlock.ts` -- 차단 변경 뒤 무효화할 query key 목록 상수 `MEMBER_BLOCK_INVALIDATE_KEYS` 추가(Q4a).
- `frontend/app/(app)/member/[memberId].tsx` -- blockMutation onSuccess(403~407행)에서 위 상수로 무효화.
- `frontend/app/(app)/blocked-members.tsx` -- unblockMutation onSuccess(61~64행) 같은 처리(+ MY_BLOCKS).
- `frontend/src/features/member/api/message.ts` -- 66행 근처에 `MEMBER_BLOCKED_RELATION` 문구 추가.
- `frontend/app/(app)/message/[memberId].tsx` -- 112행 조건에 `MEMBER_BLOCKED_RELATION` 추가(전송 불가 처리).
- `frontend/src/features/contentReport/contentReport.ts` -- 타입 union에 `'MESSAGE'` 추가(Q4b).
- `frontend/src/features/notification/NotificationDropdown.tsx` -- `MESSAGE` 항목에 신고 진입(길게 누르기 또는 더보기) → `ContentReportSheet`(Q4b).
- `docs/API.md`, `docs/ERD.md`, `docs/privacy/DATA_RETENTION_INVENTORY.md` -- T9.

## Contracts

- REST `POST /api/v1/members/{memberId}/messages`
  - 성공 응답 필드는 그대로다.
  - 새로 나올 수 있는 응답: `403 MEMBER_BLOCKED_RELATION`(팔로우와 차단이 함께 있는 이상 상태에서만, 기존 코드). Q5 추천을 받으면 `400 COMMON_INVALID_REQUEST`(`data.field="clientMessageId"`)도 추가된다.
  - 문서상 "MVP 제외 범위: 사용자 차단과 신고"(API.md 29357행 "7. 현재 MVP 제외 범위")를 지우고 차단·신고 처리 기준을 적는다.
- REST `GET /api/v1/notifications`, `PATCH /api/v1/notifications/{id}/read`, `PATCH /api/v1/notifications/read-all`, `GET /api/v1/home`(`unreadNotificationCount`)
  - 필드는 바뀌지 않고 의미만 바뀐다. `content`·`unreadCount`·`unreadNotificationCount`가 "내가 차단한 회원이 보낸 `MESSAGE`·`MEMBER_FOLLOWED` 제외" 기준이 된다. `read-all`의 `updatedCount`는 숨긴 행도 센다(D4).
- REST `GET /api/v1/members/{memberId}?section=FOLLOWINGS`
  - `followings.content[].canFollow`·`canSendMessage`가 역방향 차단(목록 회원이 뷰어를 차단)일 때 false가 된다. 필드 추가는 없다.
- REST `POST /api/v1/content-reports` (Q2 추천 시)
  - `targetType`에 `MESSAGE` 추가. `targetId` = 받은 쪽지의 `notificationId`(알림 목록 `content[].notificationId`, 쪽지 전송 응답 `notificationId`와 같은 값).
  - 볼 수 있는 조건: `notification.type='MESSAGE' AND recipient_id = 신고자 AND actor_id IS NOT NULL`. 그 밖에는 404 `CONTENT_REPORT_TARGET_NOT_FOUND`. `targetPart`를 보내면 400(기존 규칙).
- REST 관리자 `GET /api/v1/admin/community/reports`(`targetType=MESSAGE` 필터)와 `GET /api/v1/admin/community/reports/targets/MESSAGE/{targetId}`: `MESSAGE`가 COMMUNITY 범위에 들어간다. review·ai-ops 경로에서 `MESSAGE`를 요청하면 400이다(기존 `requireInScope`).
- DB `V89__add_content_report_message_target.sql` (Q2 추천 시):
  ```sql
  -- BE-034(S15P31F104-147): 알림함에 저장된 1:1 쪽지(notification.type='MESSAGE')를 신고 대상에 더한다(V78과 같은 방식).
  ALTER TABLE content_report DROP CONSTRAINT ck_content_report_target_type;
  ALTER TABLE content_report ADD CONSTRAINT ck_content_report_target_type CHECK (target_type IN (
      'POST', 'COMMENT', 'CHAT_MESSAGE', 'MEMBER_REVIEW', 'AI_REPORT', 'CHATBOT_ANSWER', 'APARTMENT_REVIEW', 'MESSAGE'
  ));
  ```
  - 기존 행은 처리하지 않는다(넓히기만 한다). 롤백은 새 버전에서 CHECK를 되돌린다(`MESSAGE` 행이 있으면 먼저 처리해야 하므로 운영 판단이 필요하다).
  - CD 게이트: `classify` 결과 `REVIEW_REQUIRED`(DROP CONSTRAINT 1문장). V78·V82와 같다.
- Kafka/AI: 변경 없음. FCM 페이로드: 변경 없음(발송 여부만 바뀐다).
- 레이어별로 맞출 곳:
  - backend-dev: 위 전부. 오류 코드 문자열은 기존 enum 그대로 쓴다.
  - frontend-dev: 알림·홈 카운트는 서버 값을 그대로 쓰므로 계산 변경은 없다. 차단 변경 뒤 캐시 무효화, `MEMBER_BLOCKED_RELATION` 처리, (Q4b) `MESSAGE` 신고 진입을 맞춘다.
  - ai-dev: 없음.

## Tasks & Acceptance

**Execution:**
- [ ] T1 [backend] `FollowRepository.java`, `MemberMessageWriter.java` -- `findForShare` 추가(`@Lock(LockModeType.PESSIMISTIC_READ)` + `@Query("SELECT f FROM Follow f WHERE f.followerId = :followerId AND f.followingId = :followingId")`). writer `save()` 맨 앞에서 팔로우 재조회(없으면 `MEMBER_MESSAGE_FOLLOW_REQUIRED`) → `existsEither(senderId, recipientId)`(참이면 `MEMBER_BLOCKED_RELATION`) → 기존 저장·이벤트 순으로 처리한다. 생성자 의존성에 `FollowRepository`, `MemberBlockRepository`를 더한다.
- [ ] T2 [backend] `MemberMessageService.java` -- (Q5) `existing.getRecipientId()`가 `recipientId`와 다르면 400을 던진다(동시성 복구 경로 102~105행도 같은 검사). 검사 순서와 D1 근거를 클래스 주석으로 남긴다. `ugcRulesAgreementService.requireAgreed(senderId)` 바로 앞에 `// BE-025(110): 7일 소통 제한 검사 위치` 주석을 단다(Q1 A). 다른 동작은 바꾸지 않는다.
- [ ] T3 [backend] `MemberMessagePushListener.java`, `MemberFollowPushListener.java` -- `MemberBlockRepository`를 주입한다. `serviceNotificationAgreed`·`isReady` 검사 다음, 토큰 조회 전에 `existsEither`가 참이면 `log.info("… FCM을 건너뜁니다. notificationId={}, reason=blocked_relation")`만 남기고 return한다. 차단 조회 예외는 기존 `RuntimeException` catch가 받는다(푸시 실패가 요청을 깨지 않는다).
- [ ] T4 [backend] `NotificationVisibility.java`(신규), `NotificationRepository.java`, `NotificationService.java`, `HomeCoreService.java` -- `findSnapshotPage`에 `AND (n.actorId IS NULL OR n.type NOT IN ('MESSAGE','MEMBER_FOLLOWED') OR n.actorId NOT IN :hiddenActorIds)`를 넣는다. `countVisibleUnread`는 `SELECT COUNT(n) FROM Notification n WHERE n.recipientId = :recipientId AND n.isRead = false AND (같은 조건)`이다. 네 곳의 카운트 호출을 모두 바꾼다. 리포지토리는 `countVisibleUnread`를 쓰는 곳을 이 둘로만 제한하고, 서비스·홈은 `NotificationVisibility`만 거친다.
- [ ] T5 [backend] `MemberRepository.java`, `PublicProfileFollowingRow.java`, `PublicProfileFollowingResponse.java` -- 역방향 차단 열을 추가하고 `canFollow = !isMe && !isFollowing && !blockedViewer`, `canSendMessage = !isMe && isFollowing && !blockedViewer`로 바꾼다. countQuery는 그대로 둔다(목록에서 빼지 않는다. 숨기면 나를 차단한 사실이 드러난다).
- [ ] T6 [backend] (Q2) `ContentReportTargetType.java`, `V89__add_content_report_message_target.sql`, `ContentReportTargetReader.java`, `AdminModerationQueryService.java`, `AdminModerationQueryRepository.java` -- `MESSAGE`를 추가한다. `readMessage`는 `SELECT actor_id, body FROM notification WHERE id = :id AND type = 'MESSAGE' AND recipient_id = :reporterId AND actor_id IS NOT NULL`이고 `Target(actor_id, body)`를 돌려준다. `permissionOf`는 COMMUNITY, `contentSelect`는 D7을 따른다. switch식은 enum 전수라 컴파일러가 빠진 곳을 알려 준다.
- [ ] T7 [frontend] (Q4a) `memberBlock.ts`, `member/[memberId].tsx`, `blocked-members.tsx`, `api/message.ts`, `message/[memberId].tsx` -- `MEMBER_BLOCK_INVALIDATE_KEYS = [['member','me'], ['member','public-profile'], ['notifications'], ['home','summary']]`(prefix 무효화)를 만들어 차단·해제 성공 시 모두 무효화한다. 쪽지 화면은 `MEMBER_BLOCKED_RELATION`을 전송 불가로 처리하고 문구는 "이 회원에게는 쪽지를 보낼 수 없어요."로 한다.
- [ ] T8 [frontend] (Q4b, Q2=추천일 때만) `contentReport.ts`, `NotificationDropdown.tsx` -- `ContentReportTargetType`에 `'MESSAGE'`를 더한다(사람이 쓴 글이므로 사유는 `USER_CONTENT_REASONS`). `type === 'MESSAGE'` 항목에서 `{targetType:'MESSAGE', targetId: notificationId, targetPart: null}`로 `ContentReportSheet`를 연다. `CONTENT_REPORT_ENABLED`를 따른다.
- [ ] T9 [docs] `docs/API.md` -- 쪽지 전송(처리 기준에 "차단·저장 직전 재확인·푸시 재확인·Q5" 추가, 제외 범위 갱신, Exception에 `MEMBER_BLOCKED_RELATION` 추가), 알림 목록·읽음·전체 읽음·홈의 `unreadCount` 설명에 숨김 기준 추가, 콘텐츠 신고 `targetType`·볼 수 있는 조건에 `MESSAGE` 추가, 프로필 팔로잉 `canFollow`·`canSendMessage` 규칙을 고친다. `docs/ERD.md` -- V89 절과 1119행 CHECK 행. `docs/privacy/DATA_RETENTION_INVENTORY.md` -- content_report 스냅샷 대상에 쪽지 본문을 더하고 마이그레이션 목록에 V89를 넣는다.
- [ ] T10 [backend] (Q1) 제재 코드 없음. Q1이 B로 정해지면 이 줄을 "포트 인터페이스 + 항상 허용 기본 구현 + `MemberMessageService` 호출"로 바꾼다(이상민과 이름 합의 후).

**Acceptance Criteria:**
- T1 `MemberMessageWriterTest`
  - `저장_직전_팔로우가_없으면_403을_던지고_저장하지_않는다`: `findForShare` 빈 결과 → `MEMBER_MESSAGE_FOLLOW_REQUIRED`, `saveAndFlush`·`publishEvent` 0회.
  - `저장_직전_차단이_있으면_403을_던지고_저장하지_않는다`: 팔로우 있음 + `existsEither=true` → `MEMBER_BLOCKED_RELATION`, 저장 0회.
  - 기존 `알림_저장에_성공하면_커밋후_FCM용_이벤트를_발행한다`는 팔로우 있음·차단 없음으로 통과.
- T1 `MemberMessageBlockPostgresTest`(신규, Testcontainers)
  - `사전_검사_뒤_차단이_커밋되면_쪽지가_저장되지_않는다`: A→B 팔로우 저장 → `MemberBlockService.block(B, A)` 커밋 → `MemberMessageWriter.save(A, B, …)` 직접 호출 → 403 `MEMBER_MESSAGE_FOLLOW_REQUIRED`, `notification` 행 수 변화 0.
  - `팔로우_잠금을_잡은_쪽지가_먼저_커밋되고_차단은_뒤에_진행된다`: 별도 트랜잭션에서 `findForShare`로 잠금 유지 중 다른 스레드의 `block(B, A)`가 쪽지 커밋 전까지 완료되지 않음(타임아웃 2초 안에 미완료 확인 → 커밋 후 완료). 구현이 불안정하면 이 테스트는 생략하고 이유를 Spec Change Log에 적는다.
- T2 `MemberMessageServiceTest`
  - `차단_뒤_같은_clientMessageId로_재전송하면_기존_결과를_반환하고_새로_저장하지_않는다`: 기존 행 있음 + 팔로우 없음 → 200 `MESSAGE_ALREADY_SENT`, writer 0회, follow·block 조회 0회.
  - `다른_수신자에게_같은_clientMessageId를_쓰면_400을_던진다`(Q5): 기존 행 recipient=B, 요청 recipient=C → `INVALID_INPUT_VALUE`, `data.field="clientMessageId"`.
  - 기존 `같은_clientMessageId를_재전송하면_기존_결과를_반환한다`, `동시_중복_저장은_유일성_제약_후_기존_결과로_복구한다` 유지.
- T3 `MemberMessagePushListenerTest`, `MemberFollowPushListenerTest`
  - `차단_관계면_토큰을_조회하지_않고_FCM을_보내지_않는다`: `existsEither=true` → `findAllByMemberId` 0회, `sendNotification` 0회.
  - `차단_조회가_실패해도_예외를_밖으로_던지지_않는다`: `existsEither`가 RuntimeException → 리스너가 정상 종료하고 경고 로그 1건.
- T4 `NotificationRepositoryTest`(H2) + `NotificationInsertPostgresIntegrationTest` 또는 신규 `NotificationVisibilityPostgresTest`
  - `차단한_발신자의_쪽지와_팔로우_알림을_목록과_미읽음_수에서_뺀다`: Matrix "기존 알림 숨김" 데이터 → `findSnapshotPage` 3건, `countVisibleUnread=1`.
  - `차단_목록이_비면_기존_결과와_같다`: 센티널 `[0]` → 6건, 카운트가 `countByRecipientIdAndIsReadFalse`와 같다(H2·Postgres 둘 다).
  - `actor가_없는_알림과_스터디_알림은_차단과_무관하게_보인다`: `actor_id NULL` 시스템 알림 1건, 차단한 회원이 actor인 `STUDY_APPLICATION_SUBMITTED` 1건 → 둘 다 보임.
- T4 `NotificationServiceTest`, `HomeCoreServiceTest`
  - `목록_읽음_전체읽음_응답의_unreadCount는_숨김_기준이다`: 세 응답 모두 `NotificationVisibility.countVisibleUnread` 값.
  - `홈_미읽음_알림_수는_숨김_기준이다`.
- T5 `MemberServiceTest` 또는 `MemberPublicProfileRepositoryLocalIntegrationTest`
  - `나를_차단한_회원은_팔로잉_목록에서_팔로우와_쪽지가_불가로_보인다`: Y가 V 차단 → V가 X 프로필 팔로잉 조회 → Y 항목 `canFollow=false`, `canSendMessage=false`, 목록 크기는 그대로.
- T6 `ContentReportServiceTest`·`ContentReportPostgresTest`·`AdminModerationQueryServiceTest`·`AdminModerationPostgresTest`
  - `받은_쪽지를_신고하면_발신자와_본문_스냅샷이_남는다`: 201, `target_owner_id=A`, `snapshot="원문"`.
  - `남이_받은_쪽지나_쪽지가_아닌_알림은_404다`.
  - `쪽지_신고는_커뮤니티_신고함에만_보이고_상세에서_본문과_감사기록이_남는다`: community 경로 inbox에 1건, review 경로 `targetType=MESSAGE` 400, 상세 `content.body`=원문, `admin_audit_log` 1행.
  - Flyway: 빈 DB와 V88 상태 DB 모두에서 V89 성공. `Be033ErdV7ConstraintPostgresTest` 그대로 통과.
- T7 `frontend/src/features/member/memberBlock.test.mjs`
  - `차단_변경_뒤_알림과_홈_요약도_다시_받는다`: `MEMBER_BLOCK_INVALIDATE_KEYS`에 `['notifications']`, `['home','summary']`가 들어 있다.
- T8 `frontend/src/features/contentReport/contentReport.test.mjs`
  - `쪽지는_사람이_쓴_글_사유_7종을_쓴다`: `contentReportReasons('MESSAGE').length === 7`.
- 통합 인수(Jira): "차단 전송/팔로우 해제/중복 탭/푸시 지연/기존 알림/차단 해제" 행이 위 테스트로 모두 덮인다. "제재 전송"은 Q1 A면 110 테스트로 확인한다.

## Spec Change Log

- 2026-10-30 초안. baseline `origin/develop` f9f4137(HEAD와 같음).

- 2026-10-30 승인. Q1 A, Q2 V89 포함(사전 승인 없이, 번호만 재확인), Q3 조회 필터, Q4 (a) 147 / (b) 101로 이관, Q5 400.

## Design Notes

**코드 조사(2026-10-30, f9f4137)**
- 쪽지 전송 흐름은 `MemberMessageService.send`(트랜잭션 없음) → 입력 검증 → 발신자 활성 → 본인 → **멱등 조회(60~69행)** → 수신자 활성(71행) → 팔로우 검사(72~79행) → UGC 동의(81행) → `MemberMessageWriter.save`(REQUIRES_NEW, `saveAndFlush` + 이벤트 발행) 순서다. 차단을 직접 검사하는 곳은 없고, 107이 팔로우를 지우는 것으로 막힌다(`MemberBlockService.java:38~40`).
- FCM은 `@TransactionalEventListener(AFTER_COMMIT)`이고 `@Async`가 없다. writer 트랜잭션이 커밋된 직후 같은 요청 스레드에서 동기로 실행된다(`MemberMessagePushListener.java:27`, `MemberFollowPushListener.java:22`). 차단·제재 재확인은 없다.
- 멱등 기존 결과는 이벤트를 발행하지 않는다(`existingResult`, 109~123행). 따라서 재전송으로 FCM이 다시 나가지 않는다.
- 프로필 `canFollow`·`canSendMessage`는 양방향 차단을 반영한다(`MemberPublicProfileResponse.java:58·74·75`). `GET /members/me/followings`의 `canSendMessage`는 상수 true다(`MemberFollowingResponse.java:33`). 차단하면 팔로우가 지워져 목록에서 빠지므로 정상 상태에서는 일치한다(D6 경합 제외). 남의 프로필 팔로잉 목록(`PublicProfileFollowingResponse.java:46~47`)은 차단을 보지 않는다. 내가 차단한 회원은 쿼리에서 빠지지만(`MemberRepository.java:191~196`), 나를 차단한 회원은 `canFollow=true`로 남는다. **이 불일치를 T5에서 고친다.**
- 알림 목록 `findSnapshotPage`와 `countByRecipientIdAndIsReadFalse`에는 차단 조건이 없다. 카운트 호출처는 `NotificationService.java:99·171·194`, `HomeCoreService.java:64` 네 곳이다.
- 7일 제재: backend main 전체에서 `sanction|restrict|suspend`를 찾았지만 회원 제재는 0건이다(광고·중개 `SUSPENDED` 상태만 있다). `MemberStatus`는 `ACTIVE`·`WITHDRAWN`뿐이다. `origin`에 105·110 브랜치가 없고 develop 로그에도 BE-022·BE-025 커밋이 없다. `docs/API.md:27974`(BE-035)도 "7일 소통 제한(BE-025·026)은 이번 범위가 아니다"라고 적었다.
- 신고: `ContentReportTargetType`에 `MESSAGE`·`NOTIFICATION`이 없다. DB CHECK는 V57에서 만들고 V78에서 `APARTMENT_REVIEW`를 더하며 교체했다. 스냅샷은 관리자 대상 상세(`AdminModerationQueryService.targetDetail`, 감사 기록)에서만 보이고, 신고자 응답 `ContentReportResponse`에는 snapshot 필드가 없다.
- 관리자 웹(`admin/src`)에는 신고 대상 종류 문자열이 없다(`CHAT_MESSAGE`·`MEMBER_REVIEW`로 grep해 0건). 관리자 웹은 바꾸지 않는다.
- 프론트: 알림함 배지는 서버 `unreadCount`를 쓰고(`NotificationButton.tsx:78`), 프로필·팔로잉 버튼은 서버 `canFollow`·`canSendMessage`를 쓴다(`member/[memberId].tsx:256·294·692`, `my.tsx:1347`). 계산 변경은 필요 없다. 다만 알림 쿼리가 `refetchOnMount:false`(`useNotifications.ts:24`)이고, 차단 성공 뒤에는 회원 쿼리만 무효화한다(`member/[memberId].tsx:404~407`). 그래서 차단 직후 알림함에 숨겨야 할 항목이 남는다(T7).

**D1 멱등 재응답은 우회가 아니다.** 근거: (1) 기존 결과 경로는 새 행·새 이벤트·새 FCM을 만들지 않는다(109~123행). 상대에게 전달되는 것이 없다. (2) 응답 내용(수신자 ID·닉네임·notificationId·sentAt)은 발신자가 처음 보낼 때 이미 받은 값이다. (3) PM-009:91 "같은 요청을 다시 보내도 결과는 같다", API.md UGC 작성 검사 "존재·권한·입력 검사를 모두 통과한 뒤 저장 직전에 확인"과 같은 원칙이다. 처음에 거부된 요청은 저장되지 않아 멱등 행이 없으므로 재전송해도 다시 검사를 받는다. 남는 결함은 수신자가 키에 없다는 점이다(Q5).

**D2 저장 직전 재확인은 잠금으로 직렬화한다.** 차단은 같은 트랜잭션에서 `member_block` INSERT와 follow DELETE를 함께 한다(`MemberBlockService.java:38~40`). writer가 follow 행을 `FOR SHARE`로 읽으면 두 경우로 나뉜다. (a) 차단이 먼저 DELETE한 경우 writer는 그 커밋을 기다리고, 행이 사라졌으니 빈 결과를 받아 거부한다. (b) writer가 먼저 잠근 경우 차단의 DELETE가 쪽지 커밋을 기다린다. 어느 쪽이든 결과는 "차단 전 발송" 또는 "거부"뿐이다. `existsEither` 재확인은 D6의 이상 상태를 막는 방어다. 잠금은 행 하나이고 쪽지 저장 트랜잭션이 짧아서 대기 비용은 무시할 수 있다.

**D3 빈 차단 목록.** JPQL `NOT IN`에 빈 컬렉션을 넘기면 Hibernate·DB에 따라 `in ()` 문법 오류가 나거나 뜻이 바뀔 수 있다. 그래서 `NotificationVisibility.hiddenActorIds`는 비면 `List.of(0L)`을 돌려준다(회원 ID는 BIGSERIAL로 1부터 시작한다). `n.actorId IS NULL OR …`를 앞에 두는 이유는 `NULL NOT IN (...)`이 UNKNOWN이 되어 행이 빠지기 때문이다(`PostQueryRepository.java:367` 주석과 같은 함정). member_block에 JPA 엔티티가 없어서 JPQL에서 `NOT EXISTS` 서브쿼리를 쓸 수 없고, 그래서 목록 방식을 쓴다. 차단 수는 회원당 작다고 본다. 많아지면 native 쿼리로 바꾸는 것을 Deferred로 둔다.

**D4 읽음 처리.** `read-all`은 숨긴 행도 읽음 처리한다. 이렇게 하면 "모두 읽음 뒤 배지 0"이 차단 상태와 상관없이 성립하고, 쿼리도 바꿀 필요가 없다. 해제하면 숨겼던 항목이 읽음 상태로 다시 나타난다. 단건 읽음은 본인 알림이므로 숨김과 상관없이 허용한다. 오래된 푸시 탭으로 숨긴 알림 ID가 들어와도 프로필 화면이 차단 상태를 보여 준다.

**D5 110(BE-025)에 넘길 연결 지점.** 쪽지 API의 제재 검사는 `MemberMessageService`의 `ugcRulesAgreementService.requireAgreed(senderId)` 바로 앞, 팔로우 검사 뒤에 둔다. 멱등 기존 결과 경로보다 뒤라서, 제재 전에 저장된 쪽지의 재전송은 200 재응답이다(D1, PM-009:91). 저장 트랜잭션 안의 재확인과 FCM 재확인에는 제재를 넣지 않는다. PM-009:31은 "제재는 이미 쓴 글을 자동으로 숨기지 않는다"이므로, 저장이 끝난 쪽지의 푸시는 제재와 무관하다. 이 내용을 Jira 110에 댓글로 남길 것을 권한다.

**D6 팔로우·차단 동시 요청 경합(107 기존 동작).** `MemberFollowService.follow`는 `existsEither`를 검사한 뒤 별도 트랜잭션에서 follow를 INSERT한다. 그 사이에 차단이 커밋되면 차단과 팔로우가 함께 남을 수 있다. 147은 쪽지(T1)와 푸시(T3)만 막는다. 팔로잉 목록의 `canSendMessage`가 true로 보일 수 있는 문제는 Deferred다.

**D7 관리자 쪽지 원문 SELECT.** `findContent`는 `contentSelect(type) + " WHERE t.id = :id"` 형태다(151~152행). 그래서 종류 조건을 파생 테이블로 넣는다.
```sql
SELECT t.id, t.actor_id AS author_id, m.nickname AS author_nickname, NULL::TEXT AS title,
       t.body AS body, NULL::BIGINT AS parent_id, NULL::TEXT AS category,
       NULL::NUMERIC AS rating, NULL::TEXT AS raw_state,
       NULL::TIMESTAMPTZ AS deleted_at, t.sent_at AS created_at
FROM (SELECT * FROM notification WHERE type = 'MESSAGE') t
LEFT JOIN member m ON m.id = t.actor_id
```
수신자 ID는 노출하지 않는다(신고자 행에 이미 있다). 발신자가 파기돼 행이 사라지면 `content`는 null이고 신고 스냅샷만 남는다. 다른 종류에서 원문이 삭제된 경우와 같다.

## Verification

**Commands:**
- `cd backend && ./gradlew test --tests "*MemberMessage*" --tests "*MemberFollowPushListener*" --tests "*Notification*" --tests "*HomeCoreService*" --tests "*ContentReport*" --tests "*AdminModeration*" --tests "*MemberServiceTest" --tests "*MemberBlock*" --tests "*Be033ErdV7ConstraintPostgresTest"` -- 모두 통과(Postgres 테스트는 Docker 필요).
- `cd backend && ./gradlew test` -- 전체 회귀 통과.
- `python -I infra/cd/flyway_history_gate.py --history <V88까지 이력 TSV> --migrations backend/src/main/resources/db/migration` -- `PENDING_MIGRATION=89:V89__add_content_report_message_target.sql:REVIEW_REQUIRED`, `NON_ADDITIVE_STATEMENT=89:ALTER TABLE content_report DROP CONSTRAINT ck_content_report_target_type`. Q2 승인(Dani) 기록과 함께 MR에 첨부한다.
- `cd frontend && npm run test:member-block && npm run test:content-report && npx tsc --noEmit && npm run lint` -- 통과.

**Manual checks (if no CLI):**
- 로컬 앱에서 B가 A를 차단한 뒤 알림 벨 배지와 목록에서 A의 쪽지·팔로우 알림이 바로 사라지는지 본다. 홈 배지 숫자가 같은지, 차단을 풀면 다시 보이는지도 확인한다.
- A 계정 쪽지 화면이 열린 상태에서 B가 차단한 뒤 전송하면 전송 불가 안내가 나오는지 본다.
- (Q2·Q4b) 알림함 쪽지 항목에서 신고 → 관리자 커뮤니티 신고함에 `MESSAGE` 1건이 생기고, 상세에서 본문이 보이는지 확인한다.

## Deferred

- source_spec: `docs/review/spec-s15p31f104-147.md`
  summary: 팔로우와 차단을 동시에 요청하면 차단과 팔로우가 함께 남을 수 있어 팔로잉 목록의 canSendMessage가 true로 보일 수 있다.
  evidence: `MemberFollowService.follow`가 `existsEither` 검사(74~76행)와 별도 트랜잭션 INSERT 사이에 잠금이 없다. `MemberBlockService.block`은 INSERT 후 DELETE라서 아직 없는 follow는 지우지 못한다.
- source_spec: `docs/review/spec-s15p31f104-147.md`
  summary: 쪽지 API 7일 소통 제한 검사(D5 위치)는 110(BE-025)에서 붙인다.
  evidence: 회원 제재 테이블·서비스·ErrorCode가 코드에 없다(PM-009:89 오류 코드 이름은 BE-025가 정한다).
- source_spec: `docs/review/spec-s15p31f104-147.md`
  summary: 차단 수가 많은 회원은 알림 숨김 목록 바인딩이 커지므로 native NOT EXISTS 쿼리로 바꾼다.
  evidence: `member_block`에 JPA 엔티티가 없어 JPQL `findSnapshotPage`는 ID 목록 바인딩을 쓴다(D3).
- source_spec: `docs/review/spec-s15p31f104-147.md`
  summary: 쪽지 FCM 발송 결과를 `notification.send_status`·`fail_reason`에 기록한다(API.md 쪽지 6절 "기록할 수 있다").
  evidence: 리스너는 로그만 남기고 V1 `send_status` 열을 쓰지 않는다.
- (Q2 대안 1을 고를 때) 쪽지 신고 대상 `MESSAGE` 추가와 V89는 별도 이슈로 옮긴다.
