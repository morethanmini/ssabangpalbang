- source_spec: `docs/spec-automatic-token-reissue-protected-api.md`
  summary: 로그인 세션별로 TanStack Query의 회원·커뮤니티 캐시를 격리하거나 로그아웃 시 보호 캐시를 제거한다.
  evidence: 현재 회원 프로필 및 커뮤니티 query key에 sessionVersion 또는 회원 식별자가 없어, 로그아웃 후 다른 계정으로 로그인하면 staleTime 동안 이전 계정의 캐시가 재사용될 수 있다.

- source_spec: `docs/spec-automatic-token-reissue-protected-api.md`
  summary: Access Token과 Refresh Token을 원자적으로 저장하거나 부분 저장 실패를 복구한다.
  evidence: tokenStorage.save가 Access Token 저장 후 Refresh Token을 순차 저장하므로 두 번째 쓰기 실패 시 회전된 토큰 쌍이 불일치할 수 있다.

- source_spec: `docs/spec-post-like.md`
  summary: 게시글 상세 화면에 댓글 작성 API를 연결하고 프론트 입력 길이를 서버의 1000자 계약과 맞춘다.
  evidence: 동시 커밋된 댓글 API와 달리 상세 화면은 준비 중 알림만 표시하며 TextInput은 300자로 제한한다.

- source_spec: `docs/spec-post-like.md`
  summary: 댓글 콘텐츠의 HTML·제어 문자 처리 정책을 API 문서와 구현 사이에서 일치시키고 안전한 렌더링 경계를 검증한다.
  evidence: 현재 서비스는 HTML과 혼합된 FORMAT·CONTROL 문자를 그대로 저장하지만 문서는 HTML 이스케이프를 명시한다.

- source_spec: `docs/spec-post-like.md`
  summary: 댓글 생성 요청의 후행 JSON 토큰과 비활성 회원 오류 계약을 별도 댓글 기능 범위에서 검증한다.
  evidence: 커스텀 deserializer가 첫 객체 종료 시 반환하고 댓글 API 문서에는 서비스가 반환하는 MEMBER_NOT_FOUND 404가 빠져 있다.

- source_spec: `docs/spec-media-lambda-internal-token-auth.md`
  summary: `/media/upload/verify`를 재호출·동시 호출·Presigned PUT 재사용에도 안전한 멱등 승격 작업으로 보완한다.
  evidence: 현재 첫 성공 후 pending 객체를 삭제해 재호출이 404가 되며, 아직 유효한 PUT URL로 pending 객체를 다시 만든 뒤 같은 final key를 덮어쓸 수 있다.

- source_spec: `docs/spec-media-lambda-internal-token-auth.md`
  summary: pending 업로드의 최대 크기와 수명, 삭제 실패 복구를 S3 정책과 정리 작업으로 강제한다.
  evidence: Presigned PUT은 선언한 크기를 서명 조건으로 제한하지 않고, 완료하지 않거나 safeDelete가 실패한 pending 객체를 제거하는 수명 주기 규칙이 저장소에 없다.

- source_spec: `docs/spec-media-lambda-internal-token-auth.md`
  summary: 업로드 파일의 실제 형식을 magic bytes 또는 안전한 디코딩으로 검증한 뒤 최종 객체로 승격한다.
  evidence: 현재 HeadObject의 Content-Type과 크기만 검사하므로 허용 MIME 타입으로 위장한 임의 바이트를 최종 미디어로 저장할 수 있다.

- source_spec: `docs/spec-media-lambda-internal-token-auth.md`
  summary: 다운로드 URL 발급 전에 최종 S3 객체 존재를 확인하고 없는 객체를 Gateway 404로 매핑한다.
  evidence: 현재 관리 경로 형식만 통과하면 존재하지 않는 객체에도 Presigned GET URL을 발급해 실제 다운로드 시점까지 실패가 지연된다.

- source_spec: `docs/spec-media-lambda-internal-token-auth.md`
  summary: Media Lambda의 AWS SDK 의존성을 고정한 배포 번들과 네 경로 계약 테스트를 CI에 연결한다.
  evidence: 현재 소스에는 Lambda 전용 package manifest와 lockfile이 없고 인증 테스트도 Jenkins에서 자동 실행되지 않아 런타임 SDK 변경이나 S3 경로 회귀를 배포 전에 잡지 못한다.

- source_spec: `docs/spec-inf-006-nginx-https.md`
  summary: FastAPI와 커스텀 PostgreSQL 이미지에도 Build 단위 불변 태그와 호환 가능한 다중 서비스 복구 단위를 적용한다.
  evidence: INF-006은 Spring Boot Backend 이미지만 최근 성공 Build로 복구하도록 범위를 고정했지만 기존 Pipeline은 AI와 PostgreSQL 이미지도 함께 빌드하므로, 두 이미지가 변경되는 배포에는 별도의 버전 메타데이터와 호환성 검증이 필요하다.

- source_spec: `docs/review/spec-batch-ingest-schema.md`
  summary: 실거래 정리 SQL 실행부터 TransactionSyncJob 전체 재적재 완료까지 비거나 달라지는 화면·API를 docs/BATCH_INGEST.md 재적재 절차에 모두 적는다.
  evidence: 현재 절차 문서는 영향 화면을 일부만 적었다. apartment_transaction을 읽는 코드는 ApartmentService, ApartmentBoundsQueryRepository(지도 영역 조회), MemberFavoriteApartmentService에도 있어 정리~재적재 동안 이 기능들의 응답도 비거나 달라진다.

- source_spec: `docs/review/spec-ingest-gap-reprocess.md`
  summary: 수집 Job(TransactionSyncJob) 실행 중에는 관리자 재처리(207)를 막는다(advisory lock 등). 필요하면 재처리 호출 시 호출자 트랜잭션 진입을 거부하는 가드(DataSource 리소스 바인딩 확인)도 207 착수 때 정한다.
  evidence: 수집 Writer(apartment_transaction → ingest_gap)와 재처리(ingest_gap → apartment_transaction)의 잠금 순서가 반대라 동시에 돌면 교착이 나 한쪽이 롤백된다. 재처리 묶음이 REQUIRES_NEW라 호출자가 커밋하지 않은 수동 규칙은 보이지 않고 오류 없이 해결 0건이 된다.

- source_spec: `docs/review/spec-ingest-gap-reprocess.md`
  summary: 결손 재처리 실행 이력(운영 원장)과 RESOLVED/IGNORED 결손 보관 기간 정리를 정한다(163/164).
  evidence: 재처리 결과는 StepExecution과 로그에만 남고 task_type='GAP_REPROCESS'는 쓰이지 않는다. 마지막 Step은 같은 실행의 수집 결손을 제외하지만(161 라운드 2) 이전 실행의 PENDING 결손은 매 실행 retry_count를 갱신하므로, 결손이 수만 건이면 테이블 bloat·WAL 증가를 실측해야 한다.

- source_spec: `docs/review/spec-ingest-gap-reprocess.md`
  summary: 163 재실행·모니터링 정책이 재처리 Step 실패(transactionGapReprocessStep)를 수집 Partition 실패와 구분하게 한다.
  evidence: 재처리 Step만 실패해도 모든 Partition이 성공했는데 Job이 FAILED가 되므로, 구분하지 않으면 불필요하게 공공 API를 다시 호출한다.

- source_spec: `docs/review/spec-apartment-matcher.md`
  summary: 207 관리자 화면에서 수동 규칙 삭제는 ApartmentMatchRuleDeletionService를, 결손 재처리는 TransactionGapReprocessor를 호출하도록 연결한다(호출자 트랜잭션 밖, 규칙 커밋 후).
  evidence: 두 서비스는 161·D2에서 서비스 메서드만 만들었고 REST·화면이 없다. 규칙 삭제는 그 규칙으로 붙은 거래를 행 삭제 후 PENDING 결손으로 옮긴다.

- source_spec: `docs/review/spec-apartment-matcher.md`
  summary: 207에서 수동 등록하는 아파트에 legal_dong_code를 필수로 받거나, 재처리가 umdCd 없는 떼어낸 결손을 수동 규칙으로 처리할 수 있게 한다.
  evidence: 규칙 삭제로 떼어낸 결손 payload의 umdCd는 아파트 legal_dong_code에서 오는데 NULL 허용이다. 매처가 umdCd 형식 검사를 수동 규칙보다 먼저 해서, 같은 키 규칙을 다시 만들어도 재처리가 INVALID_FIELD로 남고 그 월을 다시 수집해야 풀린다.

- source_spec: `docs/review/spec-batch-ingest-verification.md`
  summary: 실측 리허설 전에 로컬 DB 복제본의 flyway_schema_history에서 다른 브랜치가 쓴 V38~V40을 확인하고 정렬 방법을 사용자와 정한다(Ask First).
  evidence: 로컬 DB에 같은 번호의 다른 마이그레이션이 있으면 Flyway validate가 실패하거나 같은 이름 테이블 생성이 실패한다. 164 AC4(실측 리허설)는 157~163 머지와 이 정렬 후 진행한다.

- source_spec: `docs/review/spec-s15p31f104-149.md`
  summary: 스터디원 평가 숨김·복구 관리자 조치 API와 감사 action, 작성자 통지는 105/113에서 `UPDATE member_review SET status`로 붙인다(재계산 작업 불필요). 신고자·피평가자 처리 통지에는 작성자를 넣지 않는다.
  evidence: `member_review.status`를 바꾸는 코드가 없고, post·apartment_review의 HIDDEN도 같은 상태다. 113 대상 목록에 스터디원 평가가 없다.

- source_spec: `docs/review/spec-s15p31f104-149.md`
  summary: 스터디원 평가 본문(`content`)도 저장 전 자동 점검(BE-028 `CommunityTextModerationService`)을 거치게 할지 정한다.
  evidence: `MemberReviewService.createReview`에 텍스트 점검 호출이 없다. 게시글·댓글·채팅·아파트 리뷰 서비스만 호출한다.

- source_spec: `docs/review/spec-s15p31f104-149.md`
  summary: 관리자 신고 상세 `content`에 스터디원 평가의 현재 태그·좋아요를 보여 준다.
  evidence: `AdminModerationQueryRepository.contentSelect`의 `MEMBER_REVIEW`가 `content`·`rating`만 읽는다. 신고 당시 값은 스냅샷으로 보완된다.

- source_spec: `docs/review/spec-s15p31f104-149.md`
  summary: 2인 스터디처럼 구조상 피평가자가 작성자를 추론할 수 있는 경우의 익명성 한계를 안내하거나 막을지 정한다.
  evidence: 평가 자격이 "같은 스터디 활성 멤버"뿐이라 멤버가 2명이면 작성자가 하나로 정해진다.

- source_spec: `docs/review/spec-s15p31f104-149.md`
  summary: `Be033ErdV7ConstraintPostgresTest` 매니페스트에 V89·V93~V97 테이블 제약을 등록한다(149 범위 밖).
  evidence: 매니페스트 일치 테스트가 503b19b 기준선부터 실패한다(미등록 제약 67개, 12개 테이블: bm_inquiry*, business_*, service_metric_*, field_photo_draft*, photo_job 등. billing V97로 더 늘어남). 149의 `ck_member_review_status`는 등록돼 일치한다.

- source_spec: `docs/review/spec-s15p31f104-98.md`
  summary: 운영 점검 U1~U5를 실행하고 결과 키를 `docs/review/INF-002_VERIFICATION.md`에 반영한 뒤(T10) 98 Jira 댓글을 게시한다. 순서는 U1 snapshot → U2 retentioncheck → U3 rehearsal(-RehearsalFresh) → U5 정기 백업(보존 스크립트 재설치 포함) → U4 알림.
  evidence: core 체크리스트 C1~C7에 PASS가 없다(운영 실측 전). Claude는 운영 SSH·DB 접근이 금지돼 사용자 실행이 필요하다.

- source_spec: `docs/review/spec-s15p31f104-98.md`
  summary: 장애 알림 채널·수신자(Q1), 가동 주 담당 실명(Q6), 운영 DB 복원 승인자(제안: 사고 이슈 담당 + Dani 확인, 실행 EC2 권한자)를 확정한다.
  evidence: Runbook·장부에 "미정" 또는 "제안, 사용자 확인 대기"로 남아 있다. U4 알림 설치는 채널이 정해져야 한다.

- source_spec: `docs/review/spec-s15p31f104-98.md`
  summary: 복원본 대상 앱 기동 스모크, 다른 호스트·스토리지 백업 사본(Q10), Redis·Kafka 백업 범위, 운영 nginx 로그 `$uri` 형식 전환, PostgreSQL 컨테이너 로그 회전, 전역 로그 마스킹 컨버터, INF-006 §6·§8 본문 재작성, `restore-postgres-isolated.sh` 사후 확인 전 테이블 확대를 검토한다.
  evidence: 스펙 Deferred 목록. 현재 리허설은 스키마·행 수 수준만 확인하고, 덤프는 모두 같은 EC2 디스크에 있다.

- source_spec: `docs/review/spec-s15p31f104-98.md`
  summary: 정기 덤프만 생기고 마이그레이션·리허설이 없으면 마지막 복원 검증본이 30일을 넘어 보호되는 점을 BE-031 사용자 안내 문구와 맞춘다(Q4 주 1회 리허설이 지켜지면 해소).
  evidence: `f104-backup-retention`은 복원 검증본만 KEEP하고 `daily-backup-*`는 검증본이 아니다. 검증본이 하나도 없으면 아무것도 지우지 않는다.

- source_spec: `docs/review/spec-s15p31f104-98.md`
  summary: 알림 판정의 남은 한계를 보완한다 — 수동 재시도 배포(`f104-auto-deploy-retry-<TS>.service`) 중에는 health 보류가 적용되지 않고, 웹훅 전송 실패 중 회복된 짧은 장애는 알림이 가지 않으며, pg_dump는 끝났지만 `pg_restore --list`가 실패한 리허설 덤프도 최신 백업으로 센다.
  evidence: `infra/cd/ops/deploy.sh:120`, `infra/monitoring/f104-health-alert`(SEND_FAILED만 기록, `.sha256` 기준).

- source_spec: `docs/review/spec-s15p31f104-98.md`
  summary: T6 로그 점검 허용 목록을 파일+토큰보다 좁은 단위(행 또는 호출)로 바꾸고, 푸시 리스너가 예외 객체 전체를 남기는 로그와 `toString()` 경유 노출을 점검한다.
  evidence: 푸시 리스너 6개 파일은 `token`이 통째로 허용돼 같은 파일의 새 토큰 원문 로그를 잡지 못한다. 정적 점검은 예외 메시지·`toString()` 내용을 볼 수 없다(BE-016 L5와 같은 항목).

- source_spec: `docs/review/spec-s15p31f104-127.md`
  summary: 홈 날씨가 Open-Meteo·Kakao 로컬에 보내는 좌표를 캐시 키와 같은 소수 3자리로 줄인다.
  evidence: `HomeWeatherService.java:36-39`, `KakaoRegionClient.java:66-67`이 전체 정밀도 좌표를 외부로 보낸다(원장에는 HOME_WEATHER/USE로 기록됨).

- source_spec: `docs/review/spec-s15p31f104-127.md`
  summary: 챗봇이 서버에서 쓰지 않는 위치를 앱이 보내면서 "내 위치 기준" 라벨을 보여 주는 문제를 정리한다(보내지 않거나 문구 수정, FE-001/125).
  evidence: `ChatbotAskRequest.validLocation()` 호출처 없음, `chatbotLocation.ts:86-87`. 원장에는 CHATBOT_LOCATION/RECEIVED_UNUSED로 기록됨.

- source_spec: `docs/review/spec-s15p31f104-127.md`
  summary: 임장 사진 서버 저장본에 EXIF GPS가 없는지 실기기로 확인하고, 미사용 위치 코드(`NextVisitCompass.tsx`, `getWalkingRoute.ts`, `map.tsx` 고정 `nearbyOrigin`)를 정리한다.
  evidence: `fieldPhotoUpload.ts:15-18` 재인코딩에만 의존하고 확인 기록이 없다.

- source_spec: `docs/review/spec-s15p31f104-127.md`
  summary: Mapbox SDK 텔레메트리 처리(끄기 또는 데이터 보안 선언)를 정한다(인벤토리 Q12).
  evidence: gps 빌드는 위치 권한이 있어 텔레메트리에 위치가 포함될 수 있다.

- source_spec: `docs/review/spec-s15p31f104-127.md`
  summary: 위치 동의 서버 강제(`403 LOCATION_CONSENT_REQUIRED`)를 125 앱 배포 시점에 켜고, 관리자 웹 원장 조회 화면과 본인 열람 화면(125)을 붙인다.
  evidence: Q5=A(기록만), Q7=B(API만)로 이번 범위에서 제외.

- source_spec: `docs/review/spec-s15p31f104-127.md`
  summary: 탈퇴 안내 "정해진 보존 기간 동안 남았다가 지워져요"와 파기 스케줄러 기본 꺼짐의 차이를 개인정보처리방침(124)·동의 화면(125)에서 "보존 기간 미정(144 결과 전)"으로 맞추고, 144 결과에 따라 보존 기간과 파기 플래그를 확정한다.
  evidence: `AccountDeletionPageController.java:59`, `settings.tsx:866-874`, `ssabangpalbang.location-ledger.purge.enabled` 기본 false.

- source_spec: `docs/review/spec-s15p31f104-127.md`
  summary: 리뷰 MINOR — 임장 시작·아파트 검색 Swagger `@ApiResponses`에 503 `LOCATION_LEDGER_UNAVAILABLE` 추가, `viewer-admin-ids`를 문자열로 받아 직접 파싱해 바인딩 실패 로그에 값이 남지 않게 한다.
  evidence: `FieldVisitController.java:223-300`, `ApartmentController.java:118-123`, `LocationLedgerProperties.java:12`(Set<Long> 바인딩 실패 시 Spring이 값 원문 출력).

- source_spec: `docs/review/spec-s15p31f104-127.md`
  summary: 원장 REQUIRES_NEW 기록이 요청당 커넥션 2개를 점유하는 점을 동시 임장 시작·주변 검색 부하에서 확인하고, 필요하면 풀 크기나 기록 방식을 조정한다. 관리자 원장 열람 기록(`location_ledger_view_audit`, V103) 1년 정리 작업도 함께 둔다.
  evidence: `LocationUsageRecorder.java:45-46,61`, 운영 Hikari 풀 10·대기 30s(`application-prod.yaml:20-21`).

- source_spec: `docs/review/spec-geo-candidate-recommend.md`
  summary: 거리 추천 정렬에서 1m 미만 차이 후보를 동률로 묶은 뒤 동 번호 일치 건수로 순서를 정하도록 정렬 기준을 맞춘다.
  evidence: GapRecommendationRanker는 반올림한 정수 m로 먼저 정렬하므로 55.4m(동 번호 일치 0)와 55.6m(117건)는 둘 다 distanceTied=true인데도 거리만으로 순서가 정해진다.

- source_spec: `docs/review/spec-geo-candidate-recommend.md`
  summary: PENDING 실거래 결손의 aptSeq 조회(payload->>'aptSeq')에 인덱스를 둘지 검토한다.
  evidence: AptSeqGeocodeRepository.findPendingGaps와 기존 AdminTransactionGapRepository가 PENDING TRANSACTION 결손 약 4.2만 행의 JSONB를 상태·유형 인덱스 앞부분으로만 걸러 훑는다.

- source_spec: `docs/review/spec-geo-candidate-recommend.md`
  summary: 거리 추천 후보의 address·dongName을 API.md와 관리자 웹 타입에서 nullable로 표기한다.
  evidence: apartment.address·dong_name은 NOT NULL이 아니지만 docs/API.md 필드표와 admin/src/api/transactionGaps.ts 타입은 non-null로 적혀 있다(화면은 이미 null을 처리).

- source_spec: `docs/review/spec-geo-candidate-recommend.md`
  summary: Be033ErdV7ConstraintPostgresTest 제약 매니페스트에 BM·사진 기능 테이블 제약을 추가한다.
  evidence: V83·V89·V93~V95·V97(field_photo_draft, business_performance, bm_billing 등 18개 테이블) 제약 104개가 실제 스키마에만 있어 제약 목록 일치 테스트가 실패한다(geo-candidate-recommend 검증 중 확인, 이번 변경과 무관).

- source_spec: `docs/ops/INF-006_ACCOUNT_KEY_OWNERSHIP.md`
  summary: 운영 비밀값(내부 토큰·DB·Redis 비밀번호·외부 키)을 범용으로 교체하는 ops 단계를 만든다(CD 락, 파일 백업, 짝 서비스 동시 f104-compose 재생성, 실패 시 복원, 보호 환경변수 기준 갱신).
  evidence: 현재 envapply.sh는 SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL·PUBLIC_BASE_URL 두 키만 다루고 app만 재생성하며, GMS_KEY는 lib.sh PROTECTED_ENV라 교체 뒤 watch가 PROTECTED_SETTINGS_CHANGED로 실패한다. 그래서 INF-006 3-4는 수동 절차로 적었다.

- source_spec: `docs/ops/INF-006_ACCOUNT_KEY_OWNERSHIP.md`
  summary: 운영 compose app environment에 KMA_WEATHER_ALERT_SERVICE_KEY를 연결할지 정하고, 연결하면 .env.prod.example에도 추가한다.
  evidence: application.yaml은 ${KMA_WEATHER_ALERT_SERVICE_KEY:}를 읽지만 infra/docker-compose.prod.yml app environment에는 이 키가 없어 .env.prod에 넣어도 컨테이너에 전달되지 않는다(로컬 infra/.env.example에만 있음).

- source_spec: `docs/ops/INF-006_ACCOUNT_KEY_OWNERSHIP.md`
  summary: 운영 SMTP를 설정한다(제공자·발신 계정 결정 → `.env.prod` `MAIL_*` → app 재생성). 비밀번호 재설정 코드 메일(BE-002)이 지금 운영에서 발송되지 않는다.
  evidence: 2026-11-09 운영 app 컨테이너의 MAIL_HOST·MAIL_USERNAME·MAIL_PASSWORD가 모두 빈 값이고 `.env.prod`에도 MAIL_* 키가 없다. `SmtpEmailSender`는 `spring.mail.host`가 있을 때만 등록돼 운영은 `NoOpEmailSender`로 동작한다(INF-006 문서 A11·R9).

- source_spec: `docs/ops/INF-006_ACCOUNT_KEY_OWNERSHIP.md`
  summary: 운영 `.env.prod`의 KAKAO_CLIENT_SECRET·KAKAO_REST_API_KEY·NAVER_CLIENT_ID·NAVER_CLIENT_SECRET 사본을 정리한다(실제 적용 값은 oauth.override.yml). 지우거나 "override가 정본" 주석을 단다.
  evidence: 2026-11-09 두 파일 모두에 같은 키 이름이 있고 oauth.override.yml 쪽이 리터럴 값이라 컨테이너에는 override 값이 들어간다. `.env.prod`만 고치면 반영되지 않아 교체 실수 위험이 있다(값 일치 여부는 확인하지 않음, INF-006 문서 2-2·R11).

- source_spec: `docs/review/spec-s15p31f104-98.md`
  summary: S15P31F104-98 core 완료 뒤 남은 범위 — gps·후속 기능별 운영 회귀(장부 4-2절 F표의 임장·미디어·리포트·광고·문의·매물·사업자 행을 운영 활성 시점마다 채움), 계약/청구 운영 활성 시 기록(174).
  evidence: 2026-11-09 사용자 결정으로 98은 core 기준 완료. 저장소 회귀는 로컬 138/138 PASS(Jenkins Linux NOT_VERIFIED)이고 운영 회귀 기록은 없다(`docs/review/INF-002_VERIFICATION.md` 2-1 AC2·4-3절).

- source_spec: `docs/review/spec-s15p31f104-98.md`
  summary: 운영 postgres 컨테이너에 로그 크기 제한(`logging: json-file max-size/max-file`)을 둔다. compose 변경 + postgres 재생성(DB 재시작)이라 유지보수 창에 Dani가 실행한다.
  evidence: 2026-11-09 `docker inspect` 결과 postgres·restore-check·jenkins만 `json-file {}`(제한 없음), 나머지 앱 컨테이너는 10m×5. postgres 로그 2주 216,135 bytes(장부 E21).

- source_spec: `docs/review/spec-s15p31f104-98.md`
  summary: 운영 서버의 격리 복원 잔여물 `ssabang-f104-restore-check` 컨테이너와 볼륨 `ssabang-f104-restore-check-pgdata`를 Dani 확인 뒤 지운다(운영 데이터 사본).
  evidence: 2026-10-22 01:28Z 생성, `--network none`, 2026-11-09까지 2주째 실행 중. 98 완료 댓글에서 Dani에게 확인 요청(장부 4-3절).
