# BE-044 검증 및 운영 연동 경계

## 2026-10-29 앱 게시 조회 마무리

사용자가 BE-044 마무리를 요청하여 내부 관리 slice에 남아 있던 원래 게시 인수 조건을 구현했다.
기준 develop99af87b를 기존176 브랜치에 반영한 b355358에서 시작했다. 아래 과거 내부 관리 기록과 구분한다.
새 API는 운영 기본 비활성이고 실제 광고 공개·운영 배포·DB 변경은 수행하지 않는다.

| 인수 조건 | 구현 및 검증 |
|---|---|
| 기본 외부 차단 | 서버 전용 설정 기본 false. 기존 앱 DISABLED/상세404, 사진도404. 요청 파라미터로 켤 수 없음 |
| 승인 현재 자료 게시 | 명시적 true 격리 테스트에서만 LIVE 목록·안전 상세. 현재=승인 revision/미삭제/활성 광고주/필수 자료·서울·근거·계약을 재확인 |
| 예약 시작/종료 | 서버 Clock 시작 포함/종료 제외를 목록과 상세에서 검증. 저장 APPROVED와 실제 제공을 분리 |
| 중지·복구·삭제 | 캠페인 중지/삭제/수정 및 업체 중지/삭제/유형 변경 시 목록·상세 차단. 복구는 기존 재제출·검수 필요 |
| 소재 버전 | 사진 적용 시 기존 승인 해제. 승인된 현재 사진 목록만 사용, 관리 진입 후 부적격 사진은 전체 비노출. 과거 자료 폴백 금지 |
| 사진 본문 | 검증된 사본만 JWT 경로로 제공. 저장소 I/O 전후 새 DB snapshot에서 캠페인/사진 stamp 확인, 크기/SHA256 일치 확인 |
| 정보 분리 | 공개 공급·가격의 출처/기준일, 정밀도 보존 가격 문자열. 내부 계약/사용권 증빙·개인 연락처·행위자·키는 제외 |
| 읽기 정합성 | JDBC allow-list projection 및 read-only REPEATABLE_READ. 저장소 I/O를 DB transaction 밖에서 수행. 조회는 감사/소재/상태를 변경하지 않음 |
| 기존 관리자 경계 | BE-071 쿠키/CSRF와 실제 admin ID·BM 권한 가드는 유지. 앱 JWT와 관리자 쿠키는 대체 불가 |

### 새 기능 TDD 기록

- 신규 `BmCampaignPublicationPostgresTest` 20건: 현재 disabled 코드에서15건 실패(LIVE 기대/실제DISABLED,200 기대/실제404), 기존 차단5건 통과. 구현 후20/20 통과(1분25초), fail/error/skip0.
- 기존 `BmCampaignFeedHttpTest`, `BmCampaignLifecycleHttpTest`, `CampaignLifecycleTest` 선택 회귀 통과(1분7초). 이후 기본 비활성 사진 경로의 DB 비조회 회귀1건을 추가했다.
- 저장소는 byte-preserving 가상 외부 I/O, Redis/JWT 파서는 기존 test fixture. 관리자 HTTP 로그인/쿠키/CSRF/DB/실제 사진 정제·적용 및 Flyway는 실제 코드 사용.
- 저장소 읽는 도중 DB에서 캠페인을 중지한 경우 사진404, 저장소 바이트가 같은 길이로 바뀐 경우503을 검증했다.
- 전체 기본 suite:473클래스/3,622건 =3,585통과+기존 조건부37skip,fail/error0,10분12초,exit0. 새 기본 비활성 사진 DB 비조회 회귀를 포함한 BmCampaignFeedHttpTest17건, 기존 HTTP생명주기5건·CampaignLifecycle4건 모두 통과.
- 관련 PostgreSQL9개 suite:91/91통과,fail/error/skip0,3분8초,exit0. 기존 업체/캠페인/피드/관리자 세션/권한/행위자이관/사진승인/사진HTTP71건과 신규 게시20건을 함께 실행했다.
- 기본/PG XML을 독립 집계해 Gradle exit0과 대조했다. 기본 test는 PostgreSQL·STT Kafka E2E·matching-eval 태그를 제외하며, 제외된 별도 테스트 전체를 검증했다는 뜻은 아니다. JVM CDS 경고는 실패가 아니며 실행 옵션을 변경하지 않았다.
- 최종 읽기 전용 독립 리뷰(99af87b..fece71a):Critical0/Important0/Minor1, **Ready to merge: Yes**. 리뷰어도 XML/로그 건수와 diff check를 독립 확인했다. 운영 코드 추가 수정·재리뷰는 없다.
- 비차단 후속 검증1건: 저장소 I/O 후 재검증에서 중지 경합 외에 시간 만료·업체 권한 변경·사진 교체 후 재승인 경합 사례를 매개변수화해 늘리면 회귀 감도를 더 높일 수 있다. 현재 구현의 오류·노출 결함은 발견되지 않았으므로 이번 범위에서 추가 개발하지 않는다.

### 구현 판단 및 검토 경계

- 기본 비활성 게이트와 관리자 적격성 판정을 분리했다. FE 활성 어댑터·운영 승인 없이는 공개하지 않는다. 관리자 READY만 보고 운영 노출로 오인하지 않도록 API 계약에 구분을 남겼다.
- JDBC 새 snapshot을 사용해 사진 I/O 후 JPA 요청 캐시를 재사용하지 않는다. 향후 관리자와 앱 조회의 상태·업체·소재 조건을 함께 유지해야 한다.
- 운영 설정·배포·실제 저장소 자격증명·실광고 활성화는 이 격리 테스트가 증명하지 않는다. 별도 운영 검증 전 기본 false 유지.
- FE LIVE/상세/인증 사진 어댑터·실기기 렌더링은 별도 연동 범위다. 기존 비활성 FE가 LIVE 응답을 자동으로 수용한다고 가정하지 않는다.
- 가격·빈도·보관·검수 책임 정책은 미정이며 null을 기본 정책으로 바꾸지 않는다. 정책 확정은 운영 공개 조건이지 이번 백엔드 코드의 임의 결정 사항이 아니다.
- 사진은 마지막 DB snapshot의 가용성을 보장한다. 그 이후 중지되거나 이미 네트워크로 전송된 바이트를 회수하는 강한 보장은 제공하지 않는다. I/O 후 재검증이라는 계약 경계를 유지한다.

### 완료 경계

BE-039(170)·FE-020(171)·BE-071(211)는2026-10-29 Jira에서 모두 Done 확인. 이번 코드는
등록·검수·상태/삭제·조건부 게시 조회라는 BE-044 원래 백엔드 범위를 완료하기 위한 변경이다.
프론트 전체 관리자 화면(FE-036), LIVE 응답/사진 표시 어댑터, 실계정 배포·운영 광고 계약과
출시 승인·가격/빈도·성과/과금은 별도 업무이며 백엔드 구현과 혼동하지 않는다.
운영 기본 false를 유지하므로 테스트 성공만으로 실제 광고는 노출되지 않는다. merge 전 Jira Done으로 앞당기지 않는다.
롤백은 기본 false 설정으로 차단하고 승인된 배포 절차를 따른다. schema/Flyway/보관 데이터 삭제·repair 없음.

## 2026-10-29 관리자 HTTP 상태 전이 재검증

기준: develop `c5775f7`, Jira S15P31F104-176. 기존 캠페인 구현을 재작성하지 않고
`BmCampaignLifecycleHttpTest` 5건을 추가했다. 운영 코드·API·DB 스키마·Flyway·가격/노출 정책 변경은 없다.
2026-10-29 사용자 푸시/MR 요청에 따라 이번 검증의 병합 단위를 [QA-015 / S15P31F104-270](../requirements/QA-015.md)으로 분리했다.
MR 자동 완료 대상은 신규 검증 Task만이며 BE-044는 In Progress를 유지한다.
아래의 10/24 기록은 당시 실행 이력이며 현재 완료 범위는 이 절을 기준으로 구분한다.

| 인수 기준 | 현재 검증 근거 | 범위·남은 조건 |
|---|---|---|
| 기간 경계 | 실제 관리자 로그인 후 HTTP 조회: 시작 직전 SCHEDULED, 시작 시각 READY, 종료 직전 READY, 종료 시각 EXPIRED | 시작 포함/종료 제외. 저장 상태 APPROVED와 시간 기반 적격성을 구분 |
| 소재 변경 | 승인 후 PUT 시 DRAFT·revision 증가·승인 해제, 과거 revision 보존, 오래된 version 재요청 409 | 사진 변경에 의한 승인 해제는 기존 PostgreSQL 사진 suite로 별도 검증 |
| 중지 후 재개 | SUSPENDED에서 직접 승인/검수 우회 409, 재제출 후 새 검수로만 승인 | 실패 시 감사 건수 불변 |
| 계약 만료 | 계약·캠페인 종료 시각의 승인 요청 400, 상태/version/승인 revision/감사 보존 | 신규 계약·가격 정책을 정한 것이 아님 |
| 논리 삭제 | 삭제 후 조회 404, 최초 생성 재시도 409, 캠페인·revision·감사 행 보존 | 운영 보관 기간은 여전히 팀 합의 필요 |
| 관리자 신원·트랜잭션·DB | 기존 PostgreSQL 8개 suite 71건 통과, 실패/오류/skip 0 | Flyway·FK·잠금/경합·감사 롤백·사진 HTTP/승인 해제 포함. 격리 DB 결과 |
| 외부 광고 차단 | 새 성공 응답에 externalDisplayEnabled=false 및 displayEligible=false 확인. 기존 피드 suite에서 앱 차단 계약 검증 | 실제 광고 송출·운영 공개 승인이 아님 |

### 실행 결과

- 변경 전 전체 기본 suite: 470클래스, 3,602건 = 3,565통과 + 기존 조건부37skip, 실패/오류0 (9분35초).
- 추가 HTTP suite: 최초 5/5 통과(41초), 독립 리뷰 보강 후 5/5 재통과(2분16초), 실패/오류/skip0. 기존 동작의 특성화 테스트이며 새 기능 RED→GREEN 구현으로 주장하지 않는다.
- PostgreSQL: 8클래스, 71/71 통과, 실패/오류/skip0 (5분35초).
- 변경 후 전체 기본 suite: 471클래스, 3,607건 = 3,570통과 + 기존 조건부37skip, 실패/오류0 (22분44초, exit0). 신규 HTTP 5건도 이 전체 실행에서 모두 통과했다.
- 최종 `git diff --check c5775f7..HEAD` 통과. 변경 파일은 신규 테스트·이 요구사항/검증 문서·승인된 계획서뿐이며 운영 코드/API/ERD/Flyway 변경 없음.

```powershell
# backend, Java 17 / Docker Desktop
.\gradlew.bat test --tests '*BmCampaignLifecycleHttpTest' --console=plain
.\gradlew.bat postgresTest --tests '*PresaleCampaignPostgresTest' --tests '*CampaignFeedPostgresTest' --tests '*AdminBusinessPostgresTest' --tests '*BmAdminSessionPostgresTest' --tests '*BmAdminAuthorizationPostgresTest' --tests '*BmActorMigrationPostgresTest' --tests '*BmPhotoApprovalPostgresTest' --tests '*AdminBmPhotoHttpPostgresTest' --console=plain
.\gradlew.bat test --info --console=plain
```

PostgreSQL 건수: 업체14 + 캠페인10 + 피드15 + 관리자 세션7 + 권한5 + actor 이관1 + 사진 승인13 + 사진 HTTP6.
새 HTTP suite는 실제 로그인·세션 store·쿠키/CSRF·필터·서비스·H2 영속성을 사용한다.
Redis I/O와 앱 JWT 파서는 기존 격리 fixture를 재사용하므로 운영 Redis transport·실제 HTTPS·실계정 검증을 대신하지 않는다.
기간 fixture는 20초 이내여서 30분 로그인 유휴 만료와 캠페인 기간 경계를 혼동하지 않는다.
기본 `test`는 설정상 PostgreSQL·STT Kafka E2E·matching-eval 태그를 제외한다. 이번 PostgreSQL 실행은 위 8개 suite만 별도 선택했다.
기존 조건부37skip을 성공 건수에 포함하지 않으며, 운영 인프라/STT 왕복/매칭 평가까지 모두 검증했다는 의미가 아니다.
실행 중 JVM CDS 경고(bootstrap classpath appended)가 있었으나 테스트 실패는 아니며 JVM 옵션을 우회 변경하지 않았다.

### 독립 리뷰 및 보강

읽기 전용 독립 리뷰: Critical0 / Important1 / Minor0. 거부된 HTTP 쓰기에서 일부 필드·감사 건수만
확인하면 감사 없이 행 내용을 변경하는 회귀를 놓칠 수 있다는 검증 누락을 확인했다.
오래된 PUT·중지 상태의 직접 승인/검수·만료 검수·삭제된 생성 재요청 각각의 직전/직후에
해당 캠페인의 전체 row 및 정렬된 revision·audit row 스냅샷을 비교하도록 보강했다.
만료 사례는 시계 이동 후 스냅샷을 채취한다. 실제 운영 코드는 변경하지 않았다.

검증 감도 확인: 격리 H2의 row_version만 의도적으로 증가시키자 소재 변경 사례의 새 스냅샷 비교가 실패했다
(1건 실패, 2분16초). 주입 코드를 제거한 뒤 5/5 통과했다. 이는 테스트 누락 보완의 RED→GREEN 근거이며
운영 구현에 결함이 있었다는 의미는 아니다. 최종 소스에는 변경 주입 코드가 없고 두 번째 리뷰는 수행하지 않는다.
첫 전체 실행의 Executor -1/연결 종료는 위 보강을 위한 테스트 worker 중단 결과로 성공 건수에 포함하지 않는다.
보강 후 전체 실행의 exit0과 XML 471클래스/3,607건/실패0/오류0/skip37을 별도로 확인했다.
최종 리뷰 보강은 한 번의 수정·검증으로 종료했다. 현재 기록은 내부 검증의 완료 증빙이며 실제 광고 공개나 Jira 전체 완료의 증빙이 아니다.

### 완료 판단과 제외 범위

- 내부 등록·검수·상태/삭제·사진 변경 승인 해제의 회귀 근거를 보강한 작업이다. BE-044 전체를 Done 처리하지 않는다.
- BE-044 자체의 게시 잔여: 앱 목록은 CampaignFeedService.disabled()의 DISABLED/빈 items, 상세는 CampaignFeedController.detail()의 동일404다. 승인·계약·기간·지역에 맞는 광고의 안전한 목록/상세 정상 조회와 중지·변경·만료·삭제 후 비노출을 구현·통합 검증해야 한다. 설정만 켜면 게시되는 현재 구조가 아니다.
- FE-036 관리자 화면, FE-021/022 앱 지도·상세 UI, 성과 집계·과금은 별도 이슈의 완료 범위다. 이를 모두 BE-044 자체 잔여 개발로 합치거나 후행 UI Done을 BE-044의 선행 조건으로 만들지 않는다.
- 배포 환경의 실계정·BM 권한·HTTPS/CORS/Redis·환경별 Flyway 사전점검은 운영 개방 조건이다. 게시 경로를 테스트 환경에서 검증해 개발 완료를 판정하는 것과 실제 상업 광고의 운영 활성화는 분리한다.
- 공개 피드 활성화·실제 광고 게시·과금/계약 운영 검증은 수행하지 않았다. 관리자 미리보기를 앱 데이터로 전용하지 않는다.
- 가격·노출 개수/빈도·검수 책임·중복/이의제기/보관 기간은 기존 팀 합의 필요 상태 유지.
- API/ERD 계약이 바뀌지 않아 해당 정본은 수정하지 않는다. 운영 DB·계정·권한·서버·비밀값도 변경하지 않았다.

## 2026-10-26 MR !48 적용 버전 정정

현재 업체 정본은 운영 적용 원본 V51이고 STT는 V52, 캠페인은 V54다. MR !48은 업체 V51을 복구하고 중복 재배치된 V53을 제거한다.
이하 V53 안내와 당시 미확인 환경에 대한 설명은 과거 실행 이력이며 현재 배포 버전 안내가 아니다. 최신 검증은 [MR-048_FLYWAY_V51_VERIFICATION.md](MR-048_FLYWAY_V51_VERIFICATION.md)를 따른다.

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

기준일 2026-10-24, Jira S15P31F104-176. 승인된 범위: 분양/미분양 캠페인 내부 관리.
담당/5SP/S02 유지. 운영 인증 개방·공개 피드·과금·실배포·Jira Done은 수행하지 않는다.

## 관리자 통합 독립 최종 리뷰 (2026-10-24)

검토 범위 origin/develop 0522482..adfc56e 전체. 읽기 전용 fresh-context 리뷰, XML 재집계 및 clean HEAD 확인.
Critical0 / Important0. 승인된 내부 관리·관리자 신원 통합 코드의 병합 차단 결함 없음.
공개 광고 출시/운영 배포 승인은 아님. 이전 승인 후 업체 유형 변경/삭제 회귀 누락은 이번 2건 테스트로 해소.

후속 Minor: 캠페인 목록 N+1. 페이지당 revision/업체를 일괄 조회하고 쿼리 수 회귀 테스트를 추가한다.
현재 최대100개 캠페인에서 최대200개 추가 조회 및 관리자/BM 권한 잠금 유지 시간이 늘어날 수 있다.
이번 내부 관리 범위에서는 병합 차단이 아니며 최적화를 새 기능에 섞지 않고 후속으로 남긴다.

### 구현 중 판단

1. 기존 controller/service 단위 seam 테스트의 paired member/admin ID fixture는 과거 SQL·앱 principal 회귀용으로 유지.
   실제 로그인 PostgreSQL suite는 member 없는 독립 admin을 검증한다. 운영 ID 매핑으로 복사하면 잘못된 귀속 위험이 있어 금지.
2. 동일 내용·동일 시각의 no-op PUT은 기존 JPA version 유지 동작을 변경하지 않음. 실제 변경 fixture로 오래된 version409를 검증.
   no-op도 버전 증가가 필요해지면 별도 API 정책/테스트 변경이 필요하다.
3. 같은 실제 로그인 7건을 PostgreSQL에서도 재사용하여 FK·admin-only 신원을 추가 검증. 테스트 실행 시간이 늘지만 운영 기능 범위는 늘지 않음.

### 검토 제외 항목에 대한 최종 판단

- 공개 광고 피드·지도 어댑터·집계·숨김/신고: 현재 내부 관리 API와 별개. 외부 노출 false 유지가 맞으며 후속 구현 전에는 앱에 실제 광고가 나오지 않는다.
- 가격·과금·노출 빈도·교차 검수 책임·보관/중복/이의제기 기간: 팀 합의 필요 유지. 자동값/청구를 넣지 않았으므로 수익 운영은 별도 합의·검증 필요.
- 업로드·파일 발급·원격 fetch·DNS 실주소/공식성 검증: 수동 참조와 사람 검수 범위 유지. 자료의 실재/권리/주장 진위는 담당자가 확인해야 함.
- 과거 revision/감사 조회 API·FE-036 화면 연결: 보존/원자성은 검증했으나 새 조회/화면 구현은 제외. 실제 관리자는 해당 후속 UI/API 연결이 필요.
- 운영 HTTPS/CORS·실제 Redis transport·실계정·권한·배포: 격리 테스트가 운영 검증을 대신하지 않음. 담당자 배포 후 실환경 확인 전 운영 사용 가능으로 보증하지 않음.
- 과거 업체 V51/V52·STT V51 적용 DB: 환경별 이력 미확인. 각 이력/체크섬 점검 후 이관하며 잘못된 적용은 Flyway 실패 위험. 자동 repair/초기화 금지.
- 병합·배포·Jira Done: 사용자 승인 범위는 코드 push/MR 갱신까지. Draft/현재 상태를 유지하므로 후속 릴리스 판단은 팀이 수행.

## 구현 (이전 내부 slice 기록)

- 초안 생성/목록/상세, 소재 전체 교체, 검토 제출/보완/중지/만료, 검수 승인/보완, 논리 삭제.
- 업체 FK, 생성 멱등성, 불변 소재 버전, 현재 업체 상태 재확인, 변경+감사 원자성.
- 현재 row version과 소재 revision의 이중 검증. 소재 수정 시 과거 승인 해제.
- 서버 시계의 시작 포함/종료 제외, 계약·근거·서울 코드 검증.
- 실제 외부 노출 플래그는 항상 false. 관리자 API 응답을 일반 앱 피드에 사용하지 않는다.

## 검증 명령과 근거

Windows Java17 / Gradle / Docker Testcontainers PostgreSQL(pgvector) 환경.
테스트 데이터베이스만 생성/변경. 운영은 별도의 읽기 전용 Flyway SELECT만 수행.

| 단계 | 결과 |
|---|---|
| Task1 모델/자료 검증 | CampaignValidationTest 24 + CampaignLifecycleTest 4 통과 |
| Task2 서비스 | PresaleCampaignServiceTest 10 통과 |
| Task2 PostgreSQL | PresaleCampaignPostgresTest 6 통과 (skip 없음) |
| Task3 HTTP/실제 관리자 체인 | AdminPresaleCampaignHttpTest 6 + CampaignSessionGateTest 3 통과 |
| 전체 백엔드 | 406클래스, 2,961건 = 2,924 통과 + 기존 선택형 37 skip, 실패/오류 0 (4분32초) |
| PostgreSQL 통합 | 기존 업체 13 + 캠페인 6 = 19 통과, skip/실패/오류 0 (1분17초) |
| 변경 파일 공백/충돌 | git diff --check 통과, 충돌 파일 없음 |

```powershell
cd backend
.\gradlew.bat test --console=plain
.\gradlew.bat postgresTest --tests '*AdminBusinessPostgresTest' --tests '*PresaleCampaignPostgresTest' --console=plain
```

검증 내용:
- 최초 201/동일 요청 200, 최초 입력과 다른 업체/자료 409, 수정 후 재시도는 현재 자료 반환.
- 삭제 후 조회/변경 404, 생성 재시도 409; 캠페인/소재/감사는 보존.
- 검수 revision/version 경합, 승인 확인 항목/근거 필수, 단순 APPROVED 상태 전환 거부.
- 승인 후 소재 변경 시 새 버전/DRAFT/승인 해제.
- 비광고주·중지·유형 변경·삭제 업체 차단 및 현재 적격성 갱신.
- PostgreSQL 유일/FK/상태/버전/사유 제약, 감사 저장 실패 시 생성/소재/검수/상태/삭제 전체 롤백.
- 동시 생성 1 campaign/1 revision/1 audit, 수정과 검수 한 건만 승리, 업체 중지 커밋 후 검수 거부.
- 앱 토큰/임의 actor 헤더/다른 관리자 권한 거부. 실제 BM 관리자 세션+CSRF가 있어도 운영 actor adapter 없으면 403.
- 공개 상담처와 내부 업체 연락처 분리, 외부 노출 비활성 유지.

TDD 기록: Task1 생산 타입 부재 RED→28 GREEN, Task2 서비스/DTO 부재 RED→서비스10/PG6 GREEN,
Task3 미등록 경로 404 RED→HTTP/권한9 GREEN. 전체 회귀에서 테스트 고정 Clock 설정이 기본 앱에 유입되는 문제를 발견.
기본 앱과 광고 테스트 컨텍스트를 함께 재현한 뒤 campaign-test 전용 프로필로 격리하여 20건 GREEN 및 전체 회귀 GREEN을 확인했다.
운영 bean override 허용이나 인증 우회로 문제를 숨기지 않는다.

기존 37 skip은 RUN_LOCAL_INFRA_TESTS 조건의 소셜 가입/토큰/커뮤니티/홈/회원/FCM/리포트/스터디 및
LocalInfrastructureConnectionTest다. 이번 캠페인 47건 및 별도 PostgreSQL 19건에는 skip이 없다.

## 마이그레이션

- 최신 develop 0522482 통합. MR !35의 STT V52는 팀원 SQL 그대로 유지.
- 이전 업체 생명주기 V51을 V53으로 이동(실행 SQL 변경 없음), 캠페인 신규 V54.
- 10/24 운영 Flyway를 BEGIN READ ONLY에서 재확인: 최신 V37. 운영 DB/이력/컨테이너/설정 변경 없음.
- 별도 개발/테스트 DB에 과거 업체 V51/V52 또는 STT V51이 적용됐으면 개별 이관 검토 필요.
  자동 repair/DB 초기화/이력 수정 없음.

## 별도 통합·팀 합의 필요

1. BE-071의 독립 admin_account와 member 기반 AdminAccessService/감사 FK를 실제 운영 주체로 연결.
   같은 숫자의 ID를 동일인으로 간주하지 않음. 연결 전 모든 관리자 캠페인 동작은 차단.
2. 운영 계정으로 BM 권한·CSRF·회수/정지 및 감사 행위자 E2E 검증 후에만 관리자 API 개방.
3. FE-021 공개 광고 피드/Mapbox 서버 어댑터 및 가시성 집계 연동은 후속 범위.
4. 가격/예산 운영 기준, 검수 책임자/교차 검토, 노출 수/간격/재노출/숨김,
   중복/이의제기/보관 기간은 팀 합의 필요. 코드가 기본값을 확정하지 않음.

## 독립 리뷰 (2026-10-24)

범위: 0522482..1cdb904 전체, 계획/설계/Ruling/저장된 XML 재집계.
Critical 0 / Important 0. 내부 관리 slice 병합 가능, BE-044 전체/운영 개방은 아직 불가.
리뷰어는 작업 트리/HEAD/DB를 수정하거나 테스트를 재실행하지 않았다.

후속 Minor (이번 수정 범위에 포함하지 않음):
1. 목록 N+1: 페이지의 revision·업체를 일괄 조회하고 쿼리 수 회귀 테스트 추가.
   현재 100개 페이지에 최대 200개의 추가 조회 가능, 관리자 회원 잠금 유지 시간에 영향.
2. 승인 후 업체 유형 변경/삭제를 직접 검증하는 상세·목록 테스트 추가.
   현재 구현의 current active/type/deleted 검사 결함은 없지만 승인 이후 조합을 더 직접 보호할 필요.

## 구현 중 판단과 제외 범위

- ErrorCode를 모델 단계에서 먼저 추가: 상태 모델이 일관된 409를 사용하도록 함. 기존 API 오류 동작 변경 없음.
- 공식 랜딩은 공개 DNS 이름만 허용: IP/로컬 주소 우회 방지. 정상 IP-only 공식 URL도 DNS 이름으로 바꿔야 함.
- 중복 V51 해소 과정에서 업체 파일을 임시 V52로 옮겼다가 팀원 STT V52 예약에 맞춰 최종 V53으로 정리.
  현재 STT V52/업체 V53/캠페인 V54. 과거 버전을 이미 적용한 별도 DB는 개별 이관 검토가 필요.
- BE-071 실제 admin_account ID를 member ID로 매핑하지 않음. 인증/FK 통합 전 관리 API는 운영에서 계속 차단됨.
- 캠페인 엔티티 로딩 전에 businessId 스칼라를 조회하여 잠금 대기 중 stale JPA snapshot 방지.
  변경당 FK 조회가 하나 추가되는 비용은 있으나 편집·검수 경합을 안전하게 처리.
- 삭제/중지 업체의 기존 캠페인도 정리 가능: 조회·편집·중지·삭제는 허용, 제출/승인은 현재 활성 광고주만 허용.
  향후 삭제 업체 편집까지 금지하는 정책을 정하면 해당 동작은 더 제한해야 함.

리뷰가 제외한 항목에 대한 최종 판단:
- 운영 인증·감사 FK·정상 세션 E2E는 별도 통합: 미연결 차단이 이번 기대 동작. 운영 이용 전 후속 작업 필요.
- 공개 광고 피드·지도 어댑터·집계·숨김/신고는 후속 기능: 외부 노출은 false 유지, 앱에서 실제 광고가 생기지 않음.
- 업로드·파일 발급·원격 fetch·DNS 실주소 확인은 제외: 수동 근거 참조만 저장, 공식성/진위는 사람 검수. 파일 제공은 별도 필요.
- 과금·노출 운영값·검수 책임자·보관/중복/이의제기 기간은 미정: 자동 청구/가격 기본값 없음, 팀 합의와 별도 검증 필요.
- 과거 revision/감사 조회 API·관리자 UI는 승인된 7개 API 밖: 이력은 저장/보존되지만 별도 조회 화면/API 필요.
- 과거 V51/V52 적용 DB의 배포 안전성은 미확인: 운영 V37만 확인했으므로 각 환경별 Flyway 이력 검토 전 적용 금지.
- 배포·병합·Jira Done은 미수행: 사용자 승인 범위는 현재 브랜치 푸시와 MR 생성까지, 운영 반영은 별도 절차.
