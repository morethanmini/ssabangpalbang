# BE-039 검증 기록

## 2026-10-26 MR !48 적용 버전 정정

현재 정본은 운영에 적용된 업체 V51과 STT V52다. 업체 V51 원본을 복구하고 중복 재배치본 V53을 제거한다.
이하 V53 기반 검증은 당시 브랜치의 역사 기록이며 현재 배포 버전 안내가 아니다. 현재 검증은 [MR-048_FLYWAY_V51_VERIFICATION.md](MR-048_FLYWAY_V51_VERIFICATION.md)를 따른다.

## 2026-10-24 실제 관리자 계정 통합 검증

본 절은 당시 관리자 계정 통합 결과다. 아래의 기존 기록은 이전 member 기반/미연결 slice 당시의 이력으로 보존한다.

- BE-071 실제 AdminPrincipal + admin_account ACTIVE/BM 권한 가드 연결. 앱 회원 없이 생성한 관리자 계정으로 업체/캠페인 관리 성공.
- 업체 새 경로 /api/v1/admin/bm/businesses. 구형 경로 거부. 응답 createdByAdminId/updatedByAdminId/legacyActorHistory로 전환.
- V55는 기존 member 생성/수정/삭제·소재·감사를 보존하고 신규 admin FK만 확장한다. 기존 V48~V54 SQL 변경 없음.
- 계정→BM 권한→업체→캠페인 잠금. 이미 로드한 계정/권한 캐시가 있어도 정지·권한 회수 DB 재검사로 거부.
- 실제 로그인 서비스/쿠키/세션 store/필터/CSRF/가드로 검증. Redis I/O만 시간·TTL 대역으로 대체하며 store.touch 고정 성공 목업을 사용하지 않음.
- 운영 계정/비밀값/권한/서버/DB는 변경하지 않음. 공개 광고 노출 false와 미정 정책 유지.

| 실행 | 결과 |
|---|---|
| Task1 신원·가드+기존 인증 | 26/26, skip/fail/error0 |
| 관련 business/advertising/admin 기본 suite | 134/134, skip/fail/error0 (새 세션 suite 추가 전) |
| 실제 쿠키·로그인 HTTP 수명 통합(H2) | 7/7, skip/fail/error0 |
| 전체 백엔드 | 409클래스, 2,974건 = 2,937통과 + 기존 조건부37skip, 실패/오류0; 5분8초 |
| PostgreSQL | 36/36 = 업체13+캠페인10+V54업그레이드1+권한/잠금5+실제로그인7, skip/fail/error0; 2분 |
| 공백·충돌 | git diff --check 통과, unresolved 파일 없음 |

명령(backend):

```powershell
.\\gradlew.bat test --console=plain
.\\gradlew.bat postgresTest --tests '*BmAdminAuthorizationPostgresTest' --tests '*BmAdminSessionPostgresTest' --tests '*BmActorMigrationPostgresTest' --tests '*AdminBusinessPostgresTest' --tests '*PresaleCampaignPostgresTest' --console=plain
```

증거: V54 전체 row 스냅샷/JSON/UUID/FK/version/시각 보존, actor XOR·FK·중복·삭제 제약,
legacy 수정 시 과거 member/소재/감사 보존+새 admin 감사, 동일 숫자 ID/UUID namespace 분리,
앱 토큰/가짜 actor/다른 권한/CSRF 거부, 실제 logout·idle30m·absolute8h 경계,
현재 권한 재검사·계정/권한 행 잠금(다른 connection의 회수는 55P03, commit 후 성공),
동시 생성/수정·검수·업체 중지/감사 실패 rollback, 승인 후 업체 유형 변경/삭제의 상세·목록 차단.
기존37skip은 RUN_LOCAL_INFRA_TESTS 환경 선택형이며 이번 신규 통합 suite에는 skip 없음.

진행 중 판단: 테스트 고정 시계에서 동일 내용 PUT은 JPA dirty change가 없어 기존 version을 유지한다.
기존 정책은 유지하고 실제 변경 fixture로 version 충돌을 검증했다. 내부 메서드·컨트롤러 seam 테스트의
paired member/admin fixture는 과거 SQL 및 앱 principal 테스트용일 뿐 운영 매핑이 아니다.
실제 로그인 PostgreSQL suite는 앱 member를 만들지 않은 admin-only 계정으로 FK와 전체 흐름을 재검증한다.

남은 범위: 환경별 Flyway 사전점검·백업·담당자 배포·운영 HTTPS/CORS/실계정 확인,
관리자 웹 FE-036의 새 경로/DTO 연결, 공개 광고 피드/집계와 미정 가격·노출 운영 정책.
독립 최종 리뷰 결과는 후속 절에 기록한다. Draft/담당/SP/스프린트/Jira 상태/운영 배포는 임의 변경하지 않는다.

관리자 통합 독립 리뷰: Critical0/Important0, 내부 코드 병합 차단 없음. 판단·후속 Minor·운영 제외 범위는 [BE-044 검증 기록](BE-044_VERIFICATION.md)의 관리자 통합 최종 리뷰 절 참조.

아래는 이전 slice 이력이다.

기준 커밋: 220d7a6. 작업 브랜치: codex/S15P31F104-170-business-lifecycle.
설계: docs/superpowers/specs/2026-10-22-be039-business-lifecycle-design.md
계획: docs/superpowers/plans/2026-10-22-be039-business-lifecycle.md

## 진행

- 기존 worktree 재사용, 브랜치 Jira 키 반영 완료.
- 기본 Gradle 실행은 사용자 캐시 잠금 파일 접근 권한으로 실패. 승인된 권한으로 재실행 성공(기존 결과 캐시).
- Docker daemon 미가동 확인. docker desktop start --detach로 시작을 시도했지만 Linux engine pipe가 생기지 않아 연결 실패.
- Pre-flight: Task 1의 인증 port를 Task 2의 모든 서비스 작업이 사용. actor ID 입력 제거에 맞춰 기존 PostgreSQL 테스트도 수정.
- Ruling: 사용자가 설계 승인 후 구현 재개를 명시했으므로 해당 설계를 문서화하고 직접 실행. 상업 정책은 결정하지 않음.
- Task 1 RED: AdminBusinessSessionGateTest, 앱 JWT+DB 관리자 권한 요청이 403 대신 201 반환하여 실패 확인.
- Task 1 GREEN: 검증기 없는 운영 구성에서 차단 테스트 통과. 기존 CRUD와 별도로 테스트 빈을 사용.
- Task 2 RED: 신규 상태/삭제 API가 404/405로 5개 테스트 실패.
- Task 2 GREEN: 상태 전이·검증·삭제·롤백 테스트 통과.
- 노출 판정 RED: 실제 DB ACTIVE 미삭제 업체에 대한 true 기대가 false로 실패하는 것을 확인.
- 전체 회귀: `./gradlew.bat test --console=plain` BUILD SUCCESSFUL (8분 45초).
  JUnit XML 345개, 총 2,311건 중 2,274건 실행 성공·37건 skipped, 실패/오류 0건.
  이 실행 이후 독립 리뷰에 따른 테스트만 보강했으며 운영 코드 변경은 없다.
- 보강 후 최종 회귀: `./gradlew.bat test --tests '*AdminBusiness*' --tests '*BusinessAvailability*' --console=plain`
  BUILD SUCCESSFUL (1분 58초). 3개 테스트 클래스, 58건 모두 성공, 실패/오류/skipped 0건.
  AdminBusinessHttpTest 56건, AdminBusinessSessionGateTest 1건, BusinessAvailabilityTest 1건.
  추가한 PostgreSQL 경합 테스트도 compileTestJava를 통과했으나 실제 DB 실행 결과는 아니다.
- `git diff --check` 통과. 로컬 변경만 유지했으며 commit/push/merge 및 Jira 완료 변경은 하지 않음.
- PostgreSQL 및 실제 BE-071 인증 E2E는 미검증이므로 운영 개방/전체 완료 아님.

## 독립 리뷰 및 후속 조치

- 독립 리뷰에서 확인된 운영 코드 결함 없음. 이는 실제 DB/E2E 통과를 의미하지 않는다.
- Important: delete-vs-create-retry, status-vs-profile-update 경합 검증 부족.
  두 관리자·래치·외부 트랜잭션으로 양쪽 선행 순서를 고정하는 PostgreSQL 테스트 4개 추가.
- Minor: 인증 검증기 부재/null/권한 회수 시 서비스 직접 호출 범위 부족.
  6개 서비스 진입점을 모두 검사하도록 보강하고 상태/삭제 HTTP 거부도 추가.
- Minor: API 문서의 회원 식별 근거를 앱 토큰에서 검증된 관리자 세션으로 정정.
- Ruling: 리뷰에서 제외한 BE-071 실제 로그인/세션/CSRF/CORS/E2E는 사용자 지정 의존 작업이므로 구현하지 않음.
  위험: 실제 연결 검증 전 운영 개방 불가.
- Ruling: 승인 책임자·가격·중복/이의제기 기간·결제/보관/복원 정책은 확정하지 않음.
  위험: 기술 구현만으로 사업 운영 승인 요건을 충족하지 않음.
- Ruling: 자동 만료·광고 실제 게시/후속 서비스 연동은 범위 밖이며 현재는 업체 필요조건 판정만 제공.
  위험: 후속 서비스가 조건을 사용하지 않으면 중지 업체를 노출할 수 있으므로 인계 문서에서 필수 연결로 명시.
- Ruling: 승인된 설계대로 프로필 변경은 상태 유지, 생성 UUID는 관리자별 범위.
  삭제보다 먼저 완료된 조회/재시도는 당시의 유효한 정보를 반환할 수 있으며 삭제 복원은 하지 않음.
  DB CHECK는 값/필수 메타데이터를 보장하고 전체 전이 그래프는 서비스에서 검사. 운영 DB 직접 수정 API는 없음.

## PostgreSQL 실행 결과 (2026-10-22 미검증 기록)

`./gradlew.bat postgresTest --tests '*AdminBusinessPostgresTest' --console=plain`

- BUILD FAILED: initializationError, Could not find a valid Docker environment.
- 테스트 컨테이너 생성 전에 실패했으므로 **DB 테스트 본문은 실행되지 않음**.
- V40 마이그레이션/실제 PostgreSQL 잠금/제약/FK/감사 롤백을 통과했다고 주장하지 않는다.
- Docker Linux engine 준비 후 위 명령을 다시 실행해야 한다. 운영 DB에서 대신 시험하지 않는다.

## 2026-10-23 재개 및 최신 develop 통합

- 사용자 지시에 따라 APK 빌드는 클라우드에서 계속하고, 대기 중 BE-039의 잔여 검증을 진행한다.
- 기존 변경을 로컬 `ca5d3aa`로 보존. 원격 push/merge 및 Jira 완료 변경 없음.
- Docker Linux engine 29.8.0 사용 가능 확인. 기존 브랜치 PostgreSQL 테스트 13건 모두 성공,
  실패/오류/skipped 0건. 테스트 컨테이너만 사용하고 운영 DB에는 접속하지 않았다.
- develop `6e12d2b`의 BE-017 접근 방어·회원 탈퇴·배치·사진·AI 이력 변경을 통합한다.
- Flyway 실제 classpath 해석 테스트가 중복 V38로 실패하여 번호 충돌을 재현했다.
  아직 공유되지 않은 BE-039의 V38/39/40을 V48/49/50으로 이동하고 기존 develop 마이그레이션은 보존했다.
- 기존 BE-039를 시험 적용한 별도 DB가 있다면 이관 검토가 필요하다. flyway repair, checksum 변경,
  운영 DB 초기화는 수행하지 않는다.
- 최신 develop 통합 후 회귀 결과는 아래에 추가한다. 기존 13건 성공은 통합 후 성공을 대체하지 않는다.

### 통합 후 확인 결과

- `gradlew.bat test --tests '*AdminBusiness*' --tests '*BusinessAvailability*' --tests '*BusinessMigrationVersionTest' --console=plain`
  성공. HTTP 56건, verifier 부재 차단 1건, 노출 조건 1건, Flyway 해석 1건: 총 59건, 실패/오류/skipped 0건.
- `gradlew.bat postgresTest --tests '*AdminBusinessPostgresTest' --console=plain`
  성공. 13건, 실패/오류/skipped 0건. 실제 V48/V49→V50 이관, 감사 롤백,
  생성 중복·수정 경합·삭제/생성 재시도·삭제/수정 양방향 순서 검증 포함.
- 독립 읽기 전용 리뷰에서 확인된 Critical/Important/Minor 결함 없음.
- 리뷰 제외 범위에 대한 판단: BE-071 세션/CSRF/CORS/회수 E2E는 담당 연동 작업으로 남기고 운영 차단 유지.
  외부 광고/매물 소비자 노출 연동 및 미정 상업 정책은 후속 범위이며 이 코드만으로 게시하지 않는다.
  구 BE-039 버전을 적용한 별도 실험 DB는 이관 검토 전 그대로 보존한다. 테스트 결과는 직접 확인한다.
- 전체 `gradlew.bat test --console=plain` BUILD SUCCESSFUL (3분 47초).
  JUnit XML 387개, 총 2,693건 중 2,656건 성공, 37건 skipped, 실패/오류 0건.
  skipped는 기존 로컬 인프라 연결·repository 등의 선택형 통합 테스트이며 성공 건수에 넣지 않는다.
  별도 PostgreSQL 13건도 성공했으나 모든 PostgreSQL suite를 실행한 결과는 아니다.
- `git diff --check` 통과. develop의 기존 SQL은 변경 없이 보존하고 V48/V49/V50만 추가한다.
- BE-071 실제 세션/CSRF/CORS/회수 E2E는 아직 수행하지 않았으며, 운영 코드는 verifier 부재 시 계속 차단한다.

## MR 게시 전 최종 확인 (2026-10-23)

- develop `de6b1b2`의 공개 리포트 개인정보 가림 변경을 로컬 통합했다.
  검증 코드 기준 커밋: `5fcbf0f` (이 절 추가는 문서만 변경).
- 통합 전 전체 suite 강제 재실행도 성공했으며, 위 최신 코드 기준으로 전체 suite를 다시 실행했다.
- `gradlew.bat test --console=plain`: BUILD SUCCESSFUL (7분 47초).
  390개 JUnit XML, 총 2,823건 중 2,786건 성공, 기존 선택형 통합 테스트 37건 skipped, 실패/오류 0건.
- `gradlew.bat postgresTest --tests '*AdminBusinessPostgresTest' --rerun --console=plain`:
  최신 코드 기준 13건 성공, 실패/오류/skipped 0건.
- `git diff origin/develop...HEAD --check` 통과. 변경 파일에서 환경변수 파일·인증서·APK/AAB는 제외됐고
  제한된 비밀키 패턴 검사에서 일치 항목 없음. 기존 개발 브랜치를 덮어쓰는 force push는 사용하지 않는다.
- MR 범위는 BE-039이며 APK 빌드 설정 브랜치는 별도 유지. BE-071 운영 인증 연동 전 차단과 미정 정책은 유지한다.

## MR !29 충돌 수정 — BE-071 병합 이후 (2026-10-23)

- 원인: develop `c0ba8c2`의 ERD 소개 문장 동시 수정 및 V48 관리자 계정 SQL과 BE-039 V48 중복.
- RED 재현: 실제 Flyway 리소스 해석에서 `Found more than one migration with version 48` 확인.
  BE-039 HTTP 테스트도 admin.service 전체 스캔으로 새 AdminAuthService가 유입되어
  AdminSessionStore 빈 누락으로 실패했다.
- 수정: ERD 양쪽 설명을 보존하고 develop V48 SQL은 유지. BE-039만 V49/V50/V51로 이동하고
  이관 테스트의 기준 버전을 맞췄다. HTTP 테스트 구성은 AdminAccessService만 명시적으로 import하여
  업체 테스트에 별도 인증 서비스/부트스트랩을 끌어들이지 않는다. 운영 보안 설정은 변경하지 않았다.
- 범위 판단: 실제 BE-071은 member와 분리된 admin_account 및 `/api/v1/admin/bm/**`를 사용한다.
  앱 회원 기반 감사 FK/기존 경로를 임의 매핑하지 않으며, verifier 미연결과 경로 차단을 유지한다.
  실제 인증 연결은 후속 작업으로 계약 문서에 차이를 명시한다.
- 기존 BE-039 번호를 적용한 별도 DB는 이관 검토 대상이다. repair·체크섬 수정·운영 DB 초기화 없음.
- 충돌 수정 후 검증 결과:
  - `gradlew.bat test --tests '*AdminBusiness*' --tests '*BusinessAvailability*' --tests '*BusinessMigrationVersionTest' --tests '*AdminSecurityPolicyTest' --console=plain`:
    BUILD SUCCESSFUL. 5개 클래스, 68건 성공, 실패/오류/skipped 0건.
  - `gradlew.bat postgresTest --tests '*AdminBusinessPostgresTest' --console=plain`:
    BUILD SUCCESSFUL. 13건 성공, 실패/오류/skipped 0건. V49/V50→V51 이관 및 동시성/롤백 회귀 포함.
  - `gradlew.bat test --console=plain`: BUILD SUCCESSFUL (6분 49초).
    JUnit XML 394개, 총 2,845건 중 2,808건 성공, 기존 선택형 통합 테스트 37건 skipped, 실패/오류 0건.
    별도 PostgreSQL 13건은 이 전체 suite 수에 포함되지 않는다.
  - `git diff --cached --check` 통과 및 미해결 Git 충돌 파일 없음.
    develop V48 SQL의 Git blob 일치를 확인했으며 기존 develop 마이그레이션 변경 없음.
- 위 검증은 BE-071 실제 세션과 업체 API의 인증 연결 완료를 뜻하지 않는다. 기존 차단은 유지한다.

## BE-044 착수 시 develop V51 중복 확인 (2026-10-23)

- 최신 develop에 STT `V51__add_field_record_transcript_segment.sql`과 업체 생명주기 V51이 함께 들어왔다.
  실제 Flyway 리소스 해석 테스트가 `Found more than one migration with version 51`로 실패함을 재현했다.
- 사용자 확인 호스트키를 고정하고 운영 PostgreSQL의 `flyway_schema_history`만 조회했다.
  `transaction_read_only=on`, 최신 적용 rank/version은 37, V48/V49/V50/V51 조회 결과 0건이다.
  DB 변경, Flyway repair/이력 변경, 배포, 컨테이너 재생성, 환경변수 출력은 수행하지 않았다.
- STT V51은 그대로 두고 아직 운영에 적용되지 않은 업체 V51을 V52로 이동한다.
  실행 SQL은 유지하고 버전 주석만 변경한다. 현재 문서/이관 검증 기준을 함께 맞춘다.
- 다른 개발/시험 DB에 업체 구 V51을 적용했을 가능성까지 부정하지 않는다. 해당 환경은 별도 적용 이력을
  확인해야 하며 자동 repair나 운영 DB 변경으로 해결하지 않는다. 기존 관리자 인증 차단과 PM-018 미정 정책 유지.
- 수정 후 검증 결과:
  - `gradlew.bat test --tests '*BusinessMigrationVersionTest' --tests '*AdminBusiness*' --tests '*BusinessAvailability*' --console=plain`: BUILD SUCCESSFUL, 관련 59건 성공.
  - `gradlew.bat postgresTest --tests '*AdminBusinessPostgresTest' --console=plain`: BUILD SUCCESSFUL, 13건 성공, 실패/오류/skipped 0건.
  - `gradlew.bat test --console=plain`: BUILD SUCCESSFUL (9분 53초). JUnit XML 395개,
    총 2,874건 중 2,837건 성공, 기존 선택형 테스트 37건 skipped, 실패/오류 0건.
  - V51 STT SQL 유지, 업체 V52의 실행 SQL은 이전과 동일(버전 주석만 변경), `git diff --check` 통과.
  - 이 결과는 로컬/격리 DB 검증이며 운영 적용·BE-071 실제 인증 연결 완료가 아니다.

## 열린 MR !35의 V52 예약 반영 (2026-10-23)

- 사용자 지적에 따라 F104의 열린 MR 목록과 !35의 실제 소스 커밋 `827f5d7`을 확인했다.
  !35는 STT `V51__add_field_record_transcript_segment.sql`을 V52로 이름만 변경한다.
  변경 전후 STT SQL의 Git blob이 동일하며, 확인 당시 최신 develop `99f194f`와 유일한 열린 MR에 V53/V54는 없다.
- 임시 업체 V52를 `V53__business_lifecycle_and_soft_delete.sql`로 옮겼다. 버전 주석 외 실행 SQL은 동일하다.
  STT 파일과 팀원의 MR은 변경하지 않았다. !35의 STT 이름 변경을 반영한 통합 파일 목록에도 중복 버전이 없다.
  아직 작성 전인 BE-044 캠페인 마이그레이션 계획은 V54로 조정하며 작성 직전에 다시 대조한다.
- RED: 실제 Flyway 리소스 해석 테스트를 V53 예약 계약으로 바꾼 뒤, 변경 전에는 V53 부재로 실패함을 확인했다.
- GREEN: `gradlew.bat test --tests '*BusinessMigrationVersionTest' --tests '*AdminBusiness*' --tests '*BusinessAvailability*' --tests '*CampaignValidationTest' --tests '*CampaignLifecycleTest' --console=plain`
  BUILD SUCCESSFUL. 87건 성공, 실패/오류/skipped 0건.
- `gradlew.bat postgresTest --tests '*AdminBusinessPostgresTest' --console=plain`:
  BUILD SUCCESSFUL (3분 31초). V53 신규 적용 및 V49/V50 업그레이드, 이력 보존·감사 롤백·동시성 포함 13건 성공,
  실패/오류/skipped 0건. 운영 DB가 아닌 격리 Testcontainers PostgreSQL에서 실행했다.
- `gradlew.bat test --console=plain`: BUILD SUCCESSFUL (8분 35초). 397개 JUnit XML,
  총 2,902건 중 2,865건 성공, 기존 선택형 통합 테스트 37건 skipped, 실패/오류 0건.
  별도 PostgreSQL 13건은 이 전체 suite 수에 포함되지 않는다. `git diff --cached --check`도 통과했다.
- 이번 변경은 운영 접속·배포·Flyway repair·이력 변경을 수행하지 않는다.
  이전 업체 V51/V52 또는 STT V51을 이미 적용한 다른 DB는 별도 이관 검토 대상이며 자동 복구하지 않는다.
  BE-071 인증 차단 및 PM-018 미정 정책은 그대로 유지한다.
