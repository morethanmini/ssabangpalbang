# BE-016 검증 기록 (S15P31F104-55)

- 스펙: [spec-s15p31f104-55.md](spec-s15p31f104-55.md) T11. 보존 정본: [DATA_RETENTION_INVENTORY.md](../privacy/DATA_RETENTION_INVENTORY.md)
- 기준: 브랜치 `feature/S15P31F104-55-data-retention`(base `5423209`), 2026-10-29 수정 라운드1까지의 작업 트리. 커밋 전.
- 판정 표기: `PASS`(실행해 통과), `FAIL`, `미실행`(이번에 돌리지 않음), `NOT_VERIFIED`(운영에서만 확인 가능, 아직 안 함).
- 개인정보 원칙: 운영 결과는 건수만 적는다. 이메일·닉네임·좌표·토큰·서명 URL을 적지 않는다.

## 1. 자동 테스트

### 1-1. backend

| 범위 | 명령(`cd backend`) | 결과 | 출처 |
| --- | --- | --- | --- |
| 전체 단위 테스트(라운드0) | `./gradlew test` | PASS: 3631개, 실패 0, 건너뜀 37 | qa-runner |
| 전체 Postgres 테스트(라운드0) | `./gradlew postgresTest` | 789개 중 8개 실패. 8개 모두 `CommentCreate/Delete/UpdatePostgresIntegrationTest`(`CommunityTextModerationService` 빈 없음). base `5423209`에서도 같은 8개가 실패 → **기존 결함, BE-016 무관**. V85·`MemberWithdrawalPostgresTest` 실패 없음 | qa-runner |
| 라운드1 관련 단위 테스트 | `./gradlew test --tests 'com.ssafy.ssabangpalbang.member.*' --tests 'com.ssafy.ssabangpalbang.auth.*' --tests '*ExceptionHandlerLogTest' --tests '*SttAudioExpirySchedulerTest'` | PASS: 63 클래스 491개, 실패 0, 건너뜀 14 | backend-dev 라운드1 |
| 라운드1 Postgres | `./gradlew postgresTest --tests '*MemberWithdrawalPostgresTest' --tests '*MemberPurgeActorIndexMigrationPostgresTest' --tests '*ApartmentReviewPostgresTest'` | PASS: 28개(14 + 2 + 12) | backend-dev 라운드1 |
| 라운드1 이후 전체 `test`·`postgresTest` | — | 미실행(라운드1은 member 패키지와 docs만 바뀜) | — |
| V85 CD 게이트 분류 | `flyway_history_gate.py` 로컬 TSV | PASS: `FLYWAY_GATE=PASS`, V85=ADDITIVE | qa-runner, backend-dev |
| `infra/cd/sim/test_migration_review.py` | `python -m pytest` | 미실행(로컬 pytest 없음, 서버 원본이 없으면 skip되는 구조) | backend-dev |

주요 테스트 이름(스펙 T3~T6 대응):

| Task | 테스트 | 결과 |
| --- | --- | --- |
| T3 | `MemberWithdrawalPostgresTest.purgeDeletesNotificationsWhoseBodyCarriesWithdrawnActorNickname`, `purgeClearsStudyApplicationIntroButKeepsStatus`, `purgeDeletesSentMessagesOnlyWhenDeleteContents`, `purgeClearsPostCommentAndReviewBodiesOnlyWhenDeleteContents`(제목 `PURGED_POST_TITLE` 포함) | PASS |
| T4 | `MemberPurgeActorIndexMigrationPostgresTest`(빈 DB, V84 상태 DB 모두 행 불변·인덱스 정의) | PASS |
| T5 | `SttAudioExpirySchedulerTest.deletesExpiredAudioOfFailedJob`, `skipsAudioOfActiveJob`, `retriesOnNextRunWhenGatewayFails` | PASS |
| T6 | `GlobalExceptionHandlerLogTest.unexpectedDataAccessExceptionLogsTypeAndSqlStateOnly` 외 2, `ChatMessageExceptionHandlerLogTest` 1 | PASS |
| 결정4 | `MemberDataPurgeSchedulerTest.파기와_파일_삭제가_실패해도_ID와_예외_클래스만_로그에_남긴다` | PASS |
| 탈퇴 접수 로그 | `MemberWithdrawalServiceTest.탈퇴_접수는_앱과_웹_모두_회원ID_원장ID_채널만_로그에_남긴다`, `MemberWithdrawalPostgresTest.withdrawalAcceptanceLogsIdsAndChannelAfterCommitWithoutPersonalData` | PASS |
| 고지 | `AccountDeletionPageControllerTest`(두 화면 같은 문구, 발신자 표현, 백업 문구) | PASS(10/10) |

### 1-2. ai

| 명령(`cd ai`) | 결과 | 출처 |
| --- | --- | --- |
| `pytest tests/test_logging_hygiene.py tests/test_chatbot_search_rewrite.py tests/test_media_gateway_audio_store.py tests/test_media_gateway_photo_store.py` | PASS: 19개 | ai-dev, qa-runner |
| 전체 `pytest` | 1030 passed, 2 failed, 13 skipped. 실패 2건 `test_report_evidence.py`는 변경 전에도 실패(로컬 체크아웃 경로에 "P3"가 들어 있어 걸린다는 ai-dev 분석, qa는 원인 미검증) | ai-dev, qa-runner |

### 1-3. infra

| 명령 | 결과 |
| --- | --- |
| `PYTHON=python bash infra/cd/ops/tests/stub_test.sh` | PASS: 75개(라운드1 sudo 거부·실제 부재 3개, 라운드2 덤프 30일·`f104-backup-retention` cron·로그 2개 추가) |
| `python -m unittest test_backup_restore_guards`(`infra/scripts/tests`) | PASS: develop 원본 그대로(BE-016 변경 없음, 덤프 정리는 S15P31F104-230 `f104-backup-retention`). pytest는 로컬에 없어 미실행 |

## 2. 로그 노출 지점 판정 (스펙 Design Notes C표)

| # | 위치 | 판정 | 근거 |
| --- | --- | --- | --- |
| L1 | ai `audio_store.py`·`photo_store.py` + httpx INFO | **제거됨** | `main.py`가 `httpx`·`httpcore`를 WARNING으로 고정(`LOG_LEVEL`로 못 낮춤). `test_audio_download_does_not_log_signed_url`, `test_photo_download_does_not_log_signed_url` PASS(고정 전 대조에서는 `X-Amz-Signature`가 찍힘). 운영 컨테이너 확인은 3절 NOT_VERIFIED |
| L2 | ai `web_search_provider.py` + httpx INFO | **제거됨** | httpx 고정으로 `?query=` 요청 URL이 남지 않음. `test_chatbot_web_query_is_not_logged`가 실제 Kakao provider + MockTransport로 확인. 운영은 `WEB_SEARCH_PROVIDER=none`(잠재 노출이었음) |
| L3 | ai `chatbot_answer_service.py` 검색어 로그 | **제거됨** | `"Chatbot web search query length=%d"`로 교체. 같은 테스트 PASS |
| L4 | backend 전역·채팅 예외 처리기 | **제거됨** | `DatabaseFailureLogging`으로 클래스·SQLState만. T6 테스트 PASS. 파기 스케줄러 `purgeSafely`에도 적용(결정4, 테스트 PASS). 그 밖의 경로에서 직접 남기는 예외 로그에는 적용되지 않음 |
| L5 | FCM 실패 로그(`ChatMessagePushListener` 등) | **허용** | 메시지는 messageId·recipientId·deviceId와 고정 사유. 예외 객체(Firebase)도 함께 넘겨 스택이 남는다. 토큰은 인자에 없음(코드 확인). Firebase 예외 메시지 실제 내용은 미확인(운영 로그 필요) |
| L6 | `FcmTokenService` 토큰 로그 | **허용** | `FcmTokenMasker`로 마스킹(스펙 분석, 이번에 코드 재확인 안 함) |
| L7 | `LoggingEmailSender` 이메일·코드 | **허용** | `@Profile({"local","test"})`, 운영 제외(스펙 분석) |
| L8 | `DemoSeedService` 시드 이메일 | **허용** | 데모 실행 전용(스펙 분석) |
| L9 | `VoiceDistributionService` 예외 메시지 | **허용** | 고정 문구 + HTTP 코드(스펙 분석) |
| L10 | `AdminGeocodingService` 예외 메시지 | **허용** | 단지 주소, 개인정보 아님(스펙 분석) |
| L11 | nginx `ssabang_safe` | **허용** | IP·UA·경로(쿼리 제외). 보존은 30일 잠정 목표(Q2), logrotate 운영 확인은 3절 |
| L12 | Redis 키 `auth:password-reset:*:{email}` | **남음** | 로그 아님. 키에 이메일 원문이 들어감. Deferred(해시 키) |
| L13 | 정확 좌표 | **허용** | `rg -i "log\.(trace\|debug\|info\|warn\|error)\(.*(latitude\|longitude\|\blat\b\|\blng\b\|coordinate)" backend/src/main/java` 0건(2026-10-29) |
| L14 | JWT·Refresh 토큰 | **허용** | `rg -i "log\.(trace\|debug\|info\|warn\|error)\(.*(accessToken\|refreshToken\|jwt\|bearer)" backend/src/main/java` 0건. ai는 ai-dev grep에서 0건 |
| L15 | 질문·전사 원문(STT) | **허용** | ai `kafka_stt.py`는 sttId·상태, `stt_segments.py`는 건수만(ai-dev 전수 확인) |

## 3. 운영 확인 (사람이 실행, 건수만)

| 항목 | 방법 | 결과 |
| --- | --- | --- |
| `retentioncheck` 사전 실행 | `Invoke-F104Ops -Step retentioncheck` | NOT_VERIFIED |
| ai 서명 URL 로그 0건 | 새 ai 이미지 배포 뒤 `LOG_LEVEL=DEBUG`에서 STT 1건 → `docker logs <ai> \| grep -c X-Amz-Signature` = 0 | NOT_VERIFIED |
| 원장 없는 탈퇴 회원 backfill | F104_CD_RECOVERY_STATUS.md 8-1-1 5단계, 대상 수·INSERT 행 수 | NOT_VERIFIED(승인 전) |
| 파기 플래그 상태 | `retentioncheck`의 `CONTAINER SSABANGPALBANG_MEMBER_PURGE_ENABLED`. BE-031.md 기록상 2026-10-28 `true` | NOT_VERIFIED(BE-016에서 운영 재확인 안 함) |
| BE-016 배포 뒤 첫 파기 실행 | 8-1-1 "켜는 단계"의 확인 값(`ACTOR_NOTIFICATIONS_COMPLETED=0` 등) | NOT_VERIFIED |
| 덤프 30일 정리 | `retentioncheck`의 `RETENTION_CRON`·`RETENTION_LAST_RUN`·`DUMPS_OLDER_THAN_30D`(운영 적용 기록은 BE-031.md 백업 절) | NOT_VERIFIED(BE-016에서 실행 안 함) |
| FCM 실패 로그 실제 메시지(L5) | 운영 app 로그에서 실패 줄의 예외 메시지 확인 | NOT_VERIFIED |

## 4. 로컬 E2E (스펙 Manual checks)

테스트 계정으로 팔로우·신청·쪽지·챗봇·임장 기록 생성 → 탈퇴 → `purge_scheduled_at`을 과거로 당긴 DB에서
`ssabangpalbang.member.purge.enabled=true`로 1회 실행 → 인벤토리 "삭제" 행 0행, 게이트웨이 원본 404 확인.

- 결과: **미실행.** 같은 범위의 DB 동작은 1-1절 Postgres 테스트(Testcontainers)가 확인했고, 게이트웨이 원본 삭제는 mock 기반 단위 테스트까지만 확인했다.
- 웹 `/account/delete` 안내와 API.md 처리 기준 대조: `AccountDeletionPageControllerTest`로 문구 일치 확인. 수동 화면 대조는 미실행.

## 5. 범위 밖으로 남긴 것

- `Comment*PostgresIntegrationTest` 8건 기존 실패(base에서도 실패).
- 앱 `settings.tsx` 탈퇴 안내 문구(Deferred, frontend).
- 웹 안내에 임장 시작 위치 해시 파기가 빠져 있음(기존).
- 신고 기록 1년·관리자 접근 기록 1년 정리 작업(G9, Deferred).
- 덤프 정리 정기 실행(timer), 로그 회전 기간 설정(Q2 확정 뒤).
