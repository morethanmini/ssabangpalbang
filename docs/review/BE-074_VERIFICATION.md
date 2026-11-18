# BE-074 검증 기록

## 2026-11-06 MR !239 최종 develop·V106 통합 (현행)

- V105 통합본 `bdb5d6ad` 푸시 직후, 원격 develop이 `5b32a8b7`까지 진행됐음을 확인했다. 체크리스트 항목 추가·관리자 지도·신고/회원 제재를 정상 merge했다. ERD 매니페스트의 본인확인·기존 누락 보완과 새 신고/제재 정의를 모두 유지하여 해당 파일의2개 충돌 블록을 해결했다.
- 먼저 병합된 `V105__create_moderation_decision_member_sanction.sql` blob `580d46c0f1cfb410945baa69816524d40aece0ea`을 보존하고 이 MR의 미병합 본인확인 SQL만 **V106**으로 옮겼다. DDL은 그대로이며 선행 순서 주석만 갱신했다. 기존 V1~V105 변경·운영 이력 수정·repair·배포·실인증 활성화 없음. 아래 V104/V105 본인확인 기록은 중간 단계다.
- F104 열린 MR4개에서 다른 V106 예약은 없었으며 Jira217 댓글310256으로 사용 번호를 공유했다. 최신 업그레이드 회귀는 V105→V106이며 기존 이력/checksum/회원 자료의 전체 일치 조건을 유지한다. 회원 파기에는 본인확인 요청·위치 동의·새 제재 기록 삭제를 모두 유지한다.
- 최신 확장 PostgreSQL 회귀는 **69건 중68 PASS/1실패/오류·skip0(5m08s)**. 본인확인16·위치 원장13·회원 탈퇴16·좌표 캐시12·ERD 제약5, 합계62건은 모두 통과했다. 추가로 포함한 새 `ModerationDecisionPostgresTest`는7건 중6통과/1실패다. 실패는330행 `first.active()` 기대true/실제false이며 제재 서비스·해당 테스트는 develop 원본과 동일하다. 본인확인 수정의 실패로 돌리거나 전체 PG 성공으로 표현하지 않는다. Java Instant/DB timestamp 정밀도 경계와의 관련성은 추가 확인 대상이며 제재 정책/구현을 이 MR에서 변경하지 않았다.
- 최신 개인정보 정적 검사는 **15 findings/1 failure**: develop에서 새로 들어온 `ModerationPushListener.java:39 token`이다. 실제 인자는 `token.getDeviceId()`지만 기존 allowlist에 이 새 경로가 없다. 일반 검사 예외를 자동 추가하지 않았으며 해당 원본 코드도 변경하지 않았다. 이 실패와 제재 PG 실패는 병합 검토 시 별도 확인해야 한다. 비밀값 실제 노출 여부의 메모리 대조와 이 정적 식별자 검사를 혼동하지 않는다.
- V106 SHA-256 `EE5ECD67A16B200DB160A592C591932676EFC8C4E5845352F4B633C45F2722B0`. 기존 SQL/운영 DB/스키마 이력 변경 없음. 테스트 실패를 숨기거나 Jira를 Done 처리하지 않는다.
- V106·신고/제재 통합본의 일반 backend `test --no-daemon --console=plain`: **4107건 중4067 PASS/실패0/오류0/기존 조건부 local 인프라40skip, BUILD SUCCESSFUL(13m25s)**. JUnit XML534개 모두11/06 10:48 KST에 새로 작성됐다. 위 PG69건·개인정보 정적 검사는 별도이며 이 일반 test 성공이 두 검사 실패를 해소하지 않는다. 실인증·운영 배포·MR 병합은 실행하지 않았다.
- 마지막 develop `a36cab0c`의 관리자 지도·사진 계약 문서 변경도 정상 merge했다. 전후 backend 트리 `ebae963a566de93045e930567e3e96cbed5d25cb`, infra 트리 `f0e693e63da378fd25c6c676646a30d409dbd83f`가 각각 동일함을 Git object로 확인했다. 따라서 위 테스트 대상 backend/infra 코드가 마지막 통합에서도 바뀌지 않았다. 관리자 소스는 target 그대로이며 관리자 UI/빌드 검증을 별도로 수행했다고 주장하지 않는다.

## 2026-11-06 MR !239 중간 develop·V105 통합 (3a93d87b 기준)

- 1차 통합 후 원격 develop에 `3a93d87b`(미매칭 거리 추천)가 추가되어 같은 브랜치에 정상 merge했다. 새 develop의 `V104__create_apt_seq_geocode.sql`을 그대로 보존하고, 아직 이 MR에만 있는 미병합 본인확인 마이그레이션을 **V105**로 옮겼다. DDL은 같고 선행 순서 주석만 갱신했다. 아래 과거 V104 본인확인 기록은 당시 단계이며 현행 번호는 V105다.
- 격리 PostgreSQL에서 `Found more than one migration with version 104`를1건/1실패(1m31s)로 재현한 뒤 번호를 조정했다. 업그레이드 회귀도 기존 V104→V105로 맞추고 이전 이력/checksum/회원 자료 일치 검증을 유지했다. F104 열린 MR3개를 확인했으며 당시 다른 V105 예약은 없었다.
- 확장 PG 검사는62건 중61통과/1실패(1m57s): 기존 ERD 제약 매니페스트에 새 본인확인2FK·1UNIQUE·11CHECK뿐 아니라 기존 V83/V89 사진 초안·V93~V97 통계/문의/청구 원장 정의도 누락돼 정확한 전체 비교가 실패했다. 본인확인만 추가한 재실행도 같은1건이 실패(1m56s)하여, 해당 기존 SQL을 읽고 누락 FK·CASCADE·UNIQUE·CHECK 이름과 정의를 명시적으로 보완했다. 기존 전체 일치·정의 검사/DB 제약을 완화하거나 테이블을 제외하지 않았다. photo_job 단계 검사도 기존3단계를 모두 요구하도록 강화했다.
- 기존 V103 blob `db884a9643d08b75391126060f844813876ad533`, 기존 V104 blob `0db1e0aa78ba852a3f1b7ae5a771c3a8857fda02`은 develop과 동일하다. develop 대비 SQL 변경은 신규V105 하나뿐이며 SHA-256은 `AE8DD953E9B71A8C67A6DA319A13242F123E010DF0AF2212E912729C67B97207`이다. 운영 적용 SQL 재작성·repair·배포·기능 활성화 없음.
- Linux Ops 회귀 **89 PASS/0fail, 컨테이너 종료0**. 모든 외부 명령은 stub이며 운영 작업이 아니다. 두 develop 통합 사이 infra 변경은 없고, 기존 dump 제외·위치 원장 보존 검사도 함께 유지한다.
- 최종 V105 통합본의 실제 격리 PostgreSQL 회귀 **62 PASS/실패·오류·skip0(2m12s)**: 본인확인16, 위치 원장13, 회원 탈퇴16, 미매칭 좌표 캐시12, ERD 제약5. V104→V105 업그레이드의 기존 이력/checksum/회원 자료 보존을 확인했다. 개인정보 소스 검사1 PASS(기존 allowlist14/실패0), 변경46파일의 실제 PortOne 비밀값 메모리 대조 일치0. 외부 제공자는 합성 포트이며 실인증·운영 배포 증거가 아니다.
- 같은 최종 통합 소스의 전체 backend `test --no-daemon --console=plain`: **4097건 중4057 PASS/실패0/오류0/기존 조건부 local 인프라40skip, BUILD SUCCESSFUL(8m29s)**. JUnit XML532개 모두11/06 10:22 KST에 새로 작성됐다. 이 일반 test 수치에 별도 postgres/STT Kafka E2E/matching-eval은 포함하지 않는다. Git blob 기반 migration guard는 통합 커밋 생성 후 실행하며 결과는 MR에도 남긴다. 원격 CI·리뷰·병합은 별도 조건이다.

## 2026-11-06 MR !239 1차 develop 충돌 해결 (d2a991de 기준, 후속 결과는 위 절)

- 기존 source `a3f940f2`에 develop `d2a991de`를 정상 merge했다. !226의 위치정보 원장(V103)과 채팅 차단 개선을 보존했다. `ErrorCode.java`는 본인확인·위치 원장 오류 코드를 모두, `API.md`는 두 API 명세를 모두 유지하여 충돌을 해결했다. 회원 파기에도 본인확인 요청과 위치 동의 삭제가 함께 남는다.
- 첫 본인확인 PG 회귀는16건 중1실패: 업그레이드 픽스처가 V102에서 시작하면서 최신 develop의 V103까지 신규 이력으로 세어 기존 이력 보존 비교가 실패했다. 픽스처 기준만 V103으로 올렸으며 기존 checksum/회원 자료 보존 검증은 유지했다. SQL 내용·번호·운영 Flyway 이력은 변경하지 않았다.
- 수정 후 실제 격리 PostgreSQL 회귀 **45 PASS/실패·오류·skip0(2m48s)**: 본인확인16, 위치 원장13, 회원 탈퇴16. V103→V104 업그레이드 및 기존 이력/checksum/회원 자료 보존을 포함한다. 외부 본인확인 제공자는 합성 포트이며 실제 사람의 인증 성공 증거가 아니다.
- 같은 통합 소스의 전체 backend `test --no-daemon --console=plain`: **4054건 중4014 PASS/실패0/오류0/기존 조건부 local 인프라40skip, BUILD SUCCESSFUL(8m32s)**. JUnit XML527개 모두11/06 09:56 KST에 새로 작성됐다. 별도 postgres/STT Kafka E2E/matching-eval 태그를 이 일반 test 수치에 포함하지 않는다.
- develop 대비 SQL 변경은 새V104 하나뿐이다. V103 blob `db884a9643d08b75391126060f844813876ad533`은 develop과 동일하며 V104 SHA-256은 `CD4E94BA32D18E47912AAD701774B54DAA02E610D43485587EEB8265BEBD49D3`로 이전 푸시와 같다. repair·운영 DB 변경·실인증/광고/개인정보 수집 활성화 없음.
- 개인정보 소스 검사1 PASS(기존 allowlist14/실패0). 기존 개발/출시 구분과 기본 비활성·승인 게이트는 유지한다. 원격 CI·사람 리뷰·develop 병합 전에는 Jira In Progress를 유지하며, 과거 head의 pipeline 결과를 새 통합본의 통과 증거로 사용하지 않는다.

재현 명령: `./backend/gradlew.bat -p ./backend postgresTest --tests '*IdentityVerificationFlowPostgresTest' --tests '*LocationUsageLedgerPostgresTest' --tests '*MemberWithdrawalPostgresTest' --no-daemon --console=plain`.

## 2026-11-06 MR 준비: 개발 완료와 출시 조건 분리

- 사용자 요청에 따라 BE-074의 서버 개발 Done과 실제 서비스 출시를 구분한다. BE-075/218과 FE-038/219는 후행 작업이므로 그 전체 완료를 BE-074에 역으로 요구하지 않는다.11/05 기록의 외부 조건 때문에 In Progress를 유지한 판단은 역사 기록이며, 현재 판정은 [BE-074 현행 완료 기준](../requirements/BE-074.md)을 따른다.
- 실제 계약·채널·동의/처리방침·실인증·운영 백업/키·배포·수집 활성화는 미실행/미검증이다. 개발 Done 또는 MR 병합이 이 출시 조건을 충족시키지 않으며 기본 비활성·승인 게이트를 유지한다.
- 최신 develop `0eabeb89`(공개 리포트 비식별 사진 변경)를 정상 merge `a6e14c9b`로 반영했다. 기존 SQL은 수정하지 않았으며 신규V104만 포함한다. V103은 열린 위치 원장 MR !226에 예약돼 있어 **!226 → 본 MR** 병합/적용 순서를 조율한다. 다른 담당자의 SQL 복제·강제 푸시·운영 DB 변경 없음.
- 통합본의 전체 backend `test --no-daemon --console=plain`: **4002건 중3962 PASS/실패0/오류0/기존 조건부 local 인프라40skip**, BUILD SUCCESSFUL(14m27s). JUnit XML519개는11/06 09:21 KST에 새로 작성됐다. 별도 postgres/STT Kafka E2E/matching-eval을 이 일반 test 수치에 포함하지 않는다.
- 별도 `postgresTest --tests '*IdentityVerificationFlowPostgresTest'`: **16 PASS/실패·오류·skip0(1m44s)**. 실제 격리 PostgreSQL/Flyway/락/덤프 복원을 사용하며 외부 제공자만 합성 포트다.11/05 수치를 새 통합본의 결과로 재사용하지 않았다.
- 개인정보 소스 검사1 PASS(기존 allowlist14/실패0), 변경 파일·MR 본문46파일 실제 비밀값 메모리 대조/일치0. 로컬 migration guard PASS(기준0eabeb89, 통합a6e14c9b); 최종 문서 커밋 뒤 동일 SQL을 재확인한다. V104 SHA-256 `CD4E94BA32D18E47912AAD701774B54DAA02E610D43485587EEB8265BEBD49D3`. 기존 적용 SQL/이력 수정 없음.
- 문서/권한 경계 정리 외 추가 기능·신규 티켓·SP 중복은 없다. MR 생성 이후 현재 head CI/flyway-guard·사람 리뷰·develop 병합을 확인하기 전에는 Jira In Progress를 유지한다. 원격 CI 통과를 로컬 결과로 대신 주장하지 않는다.

## 2026-11-05 후속: 영속 요청·실명 수명주기 구현 (로컬 검증 완료, 운영 비활성)

- 사용자 승인: 잔여 BE-074 전부 진행, TTL10분/1신청1회/미연결 만료 파기 확정. 기존 티켓/SP/배정 유지. 최신 develop365f54a5를66212034에서 정상 통합. 운영 설정/배포/실사용자 인증 없음.
- Task1 단위/경계: 기존126 + 새13 =139 PASS/fail0/skip0 (53s). 미구현 Settings/provider compile RED 후 구현. 테스트 도우미의 AssertJ 호출·합성 Base64 오류는 원인을 확인해 고쳤으며 검증을 완화하지 않았다. 기존 metadata 포트/Attempt 및 기본 비활성 HTTP는 유지했다.
- Task2 HTTP/회원 파기 회귀:153 PASS/fail0/skip0 (1m11s). JWT/관리자 분리·CSRF·위조 필드 거부·no-store·비활성 새 경로404를 검증. 기존 loopback 취소 픽스처의1MB remainder는 Windows 버퍼에 전부 들어갈 수 있어 선언 크기를32MiB로 강화했고,3초 반환/실제 취소 관측 조건은 유지했다.
- Task2 실제 격리 PostgreSQL:10 PASS/fail0/skip0 (1m49s). V102→V104와 기존 이력/회원 보존, 회원 바인딩/단일 열린 요청,2인스턴스 소비 경합, 호출자 rollback, 외부 조회 중 취소/정확한 만료, 잘못된 참조/TEST 소비 거부, 지정 심사/감사 저장 실패 비공개, 최초 확정30일/읽기 경계 즉시 파기, API-off cleanup, 회원 파기 후 감사 보존을 확인했다. 제공자는 테스트 포트로 대체했으며 실사용자 PortOne 성공 증거가 아니다.
- PG RED9건 중4건 실패에서 실제 CHECK의 NULL/UNKNOWN 허용을 재현해 V104에 IS NOT NULL 보완. 나머지는 Spring MANDATORY 예외 타입, Mockito 재-stubbing의 시각 변경 부작용, 기한 조회가 먼저 파기한 뒤의 cleanup 수치 기대값을 고쳤다. API-off 무조회 파기 테스트를 별도로 추가해 의미를 보존했다.
- 실행 중 상세 로그는 이 계획의 `.superpowers/sdd/2026-11-05-identity-verification-flow/` 임시 공간에 보관했고 최종 정리 대상이다. 영구 검증 기록은 본 문서·커밋·아래 재현 명령, 현재 JUnit XML이다. 기존 SQL 수정·repair·운영 DB 변경 없음. V103 위치 원장 브랜치 예약과 운영 적용 순서는 별도 확인 필요.
- Task3 HTTP/회원 파기 회귀154 PASS/fail0/skip0(1m29s), 실제 격리 PostgreSQL11 PASS/fail0/skip0(1m45s). 실제 pg_dump/pg_restore로 요청 데이터0건·감사1건·스키마 보존을 확인했다. 활성에는 backup-exclusion-verified=true가 추가로 필요하며 cleanup 주기 상한은1분이다. 앞선154/153/139는 같은 대상의 발전 단계로 중복 합산하지 않는다.
- 수동 백업24 PASS(39.707s), 일일 백업 Linux stub15 PASS, 개인정보 로그 검사1 PASS(기존 allowlist14/fail0), 실제 시크릿 메모리 대조44파일/검출false, 로컬 migration guard PASS(기준365f54a5, 새V104만). 당시 미완료 검증은 아래 최종 결과로 갱신했다. 저장소 밖 운영 조건은 아래와 같이 미확인 상태이며 Jira In Progress를 유지한다.

### 최종 독립 리뷰 수정 (동일 작업, 두 번째 리뷰 없음)

- 읽기 전용 reviewer가365f54a5..b50ce4aa를 검토했고, 파일/외부 설정 변경·테스트 독립 재실행은 하지 않았다. Critical0/Important4는 주 실행자가 소스와 실패로 확인한 뒤 한 번의 수정 라운드로 처리했다.
- 만료 미소비 VERIFIED의 관리자 조회: CHECK 위반500·파기/감사 rollback을 실제 PG/HTTP에서 재현. EXPIRED 전환+파기+DENIED를 같은 트랜잭션으로 바꿔404/이름NULL/감사1건을 검증했다.
- REVIEW 없는 인증 관리자: 보안 체인에서403이 먼저 나가 감사0건인 문제를 재현. 이 이름조회1경로만 세션·CSRF 뒤 서비스의 REVIEW+지정자 검사를 사용하여403과 감사1건을 함께 검증했다. 다른 관리자 경로는 기존 권한 체인을 유지한다.
- 제공자 일시 장애:429/5xx/timeout이 terminal FAILED로 고착되는 문제를 재현. richer provider의 일반 조회불가 예외·PENDING/503·명시 재시도/만료를 검증하고 기존 metadata FAILED 계약은 유지했다. 자동 재시도·실제 제공자 요청은 추가하지 않았다.
- 설정 기간:9분/1일처럼 합의보다 짧은 값을 받아 조기 파기하는 문제를 별도 RED로 확인. 요청은 정확히10분, 심사 확정 보존은 정확히30일만 허용한다. cleanup만1분 이하로 조정 가능하다.
- RED: 제공자/설정16건 중5실패(34s), 기간 분리5건 중2실패(38s), PG/HTTP3건 모두실패(1m21s,500/감사0/503없음). 수정 후 본인확인·회원 파기·관리자 보안 **172 PASS/fail0/skip0(1m53s)**, 실제 PG **16 PASS/fail0/error0/skip0(1m14s)**. 외부 조회 중 회원 탈퇴와 두 완료의 동시 종료도 직접 PG 테스트로 추가했다.
- Linux 운영 스크립트 stub는87 PASS/0fail. 새 dump 제외 RED 외에 드러난 기존 Windows 전용 파일모드 기대값·동일 timestamp 픽스처만 플랫폼별/명시 시각으로 고쳤다. 운영 watch/migreview 보안 규칙을 완화하지 않았다. 중단한 Windows 중복 stub 실행(exit-1)은 증거로 쓰지 않는다.
- 리뷰 수정 후 개인정보 검사1 PASS(기존 allowlist14/0fail), 실제 시크릿45파일 대조/검출false. 수정 전 전체 회귀는3993건 중3953 PASS/기존40skip/0fail(8m56s)이지만 수정 후 전체 수치를 대신하지 않는다.
- 후순위 Minor: 정확한 만료 시각에 cancel을 먼저 호출하면 CANCELLED, status를 먼저 호출하면 EXPIRED가 될 수 있다. 둘 다 이름은 파기되며 이번 수정 라운드에서는 상태 라벨 일관성만 보류했다.
- 리뷰 판단 경계: 실제 인물/LIVE 성공·계약/비용/처리방침·외부 CD/기존 백업/운영 키·실제 BE-075 호출자/배지/복원 후 재인증·V103 선행/운영 배포는 권한·증거 밖이다. 로컬 합성 통과로 대체하지 않고 활성 게이트/담당 계약을 유지한다. 테스트 수치는 주 실행자의 실행 증거이지 reviewer의 두 번째 독립 실행이 아니다.

### 최종 결과 (2026-11-05 17:45 KST)

- 소스는 `07d24885`와 동일. Java17/Windows/Gradle8.14.3에서 `test --no-daemon --console=plain` **BUILD SUCCESSFUL(9m33s)**. 새 JUnit XML519개(모두17:45 작성): 총4000건 중 **3960 PASS/실패0/오류0/기존 조건부 local 인프라40skip**. 일반 `test`에서 제외한 postgres/STT Kafka E2E/matching-eval을 실행했다고 주장하지 않는다. 위172건은 이 전체의 부분집합이다.
- 별도 `postgresTest --tests '*IdentityVerificationFlowPostgresTest'`: **16 PASS/실패·오류·skip0(1m14s)**. Docker의 실제 격리 PostgreSQL·Flyway·락·덤프/복원을 사용했지만 외부 본인확인 제공자는 합성 포트다.
- `migration_guard.py --base origin/develop --head HEAD`는 소스07d24885/기준365f54a5에서 PASS. SQL diff는 신규V104 한 파일뿐이다. 기존 SQL·Flyway 이력·운영 서버 수정 없음.
- 문서: API/ERD/BE-074/PM-025/개인정보 보존 인벤토리/BE-075 호출·복원 계약 일치. Jira 설명의 확정 정책을 갱신하고 In Progress/jaemyungp47/5SP/기존 스프린트58954 유지를 재조회했다. 원격 push/MR/운영 배포는 이번 단계에서 실행하지 않았다.
- 코드의 로컬 개발·합성 검증을 마친 것이며 실제 인증·거주 배지 출시 또는 전체 이슈 Done 증거는 아니다. PortOne 실제 성공, LIVE 계약/채널·동의/처리방침, 실제218 소비자, 운영 키·모든 백업 경로의 제외 확인이 남는다. 활성 게이트는 기본false다.

재현 명령(저장소 루트, Java17·Docker 준비):

```powershell
./backend/gradlew.bat -p ./backend test --no-daemon --console=plain
./backend/gradlew.bat -p ./backend postgresTest --tests '*IdentityVerificationFlowPostgresTest' --no-daemon --console=plain
python infra/cd/migration_guard.py --repo . --base origin/develop --head HEAD
python infra/scripts/tests/test_log_privacy_scan.py LogPrivacyScanTest.test_head_sources_pass_with_allowlist -q
python -m unittest discover -s infra/scripts/tests -p test_backup_restore_guards.py
```

백업 shell 테스트는 Linux에서 `bash infra/backup/f104-daily-backup.test.sh`, `bash infra/cd/ops/tests/stub_test.sh`. 두 실행 모두 모든 외부 명령을 stub 처리한 검증이며 운영 접속·실제 배포가 아니다. Windows backup helper 테스트는 Git Bash가 PATH의 bash보다 먼저 선택돼야 한다.

## 2026-11-05 PortOne TEST 조회 어댑터

- 최신 develop14242ce2 정상 통합65581af2, 설계/계획 e15a1373. 기존 원격 착수f2e26252 재사용, Jira217 In Progress 재확인. 새 Task/SP·중복 착수 커밋·운영 배포 없음.
- 실제 시크릿은 이 PC Windows 자격증명 저장소에만 보관. 별도 읽기 전용 연결 점검에서 임의 미존재 ID에 무인증401 / 인증404 `IDENTITY_VERIFICATION_NOT_FOUND`. 실제 본인인증·기존 내역/개인정보 조회·결제 요청 없음. 이 점검을 검증된 성명·개인 인증 성공 증거로 표현하지 않는다.
- 기존 identity 기준선: Attempt38 + capabilities20 = **58건 통과, 실패/skip0** (Gradle5m37s). 기존 코드/테스트를 바꾸지 않았다.
- TDD RED: 새 어댑터 미존재로 compileTestJava의 cannot find symbol 실패(1m12s). 첫 구현에서 RestClient가 IOException을 runtime 예외로 감싸는 API 경계를 반영해 불필요한 checked catch를 수정했다. GREEN/전체 회귀 최종 수치는 아래 실행 증거에 기록한다.
- 코드 범위: TEST/INICIS_UNIFIED/지정 channel key/V2/id 바인딩, JSON 중복/trailing·64KiB, 오류/타임아웃, 안전한 참조/설정, 기존 Attempt 통합 및 실제 loopback redirect 비추종.
- 운영 bean/인증 완료 HTTP·DB·회원/배지·실명 수집/저장·미정 TTL/재사용 기본값·ERD/Flyway 변경 없음. API 명세·요구사항에서 TEST 내부 메타데이터와 전체 미완료 조건을 구분한다.
- 최초 GREEN: 새 어댑터62 + 기존58 = **120/120 PASS**, fail/skip0 (2m29s). 로그 `.superpowers/sdd/2026-11-05-portone-test-lookup/green.log`.
- 독립 read-only 리뷰는 테스트를 재실행하지 않았다. Important2건: Spring6.2.19 `JdkClientHttpResponse.close()`의 본문 drain과 `HttpHeaders.getContentType()`의 첫 헤더만 읽는 동작. 주 실행자가 설치된 jar의 javap 결과로 두 동작을 확인했다. 실제 factory+loopback의 지연/과대 응답 취소4건, 충돌 Content-Type2건을 추가해 RED→GREEN으로 보완했다.
- Minor(후순위): 설계/계획의 "자동 재시도 없음"은 애플리케이션 수준이다. JDK17 자체의 멱등 GET 연결 복구/재시도까지 없다고 보장하지 않는다. JVM 전역 설정은 바꾸지 않는다. 요구사항의 정확한 애플리케이션 수준 표현을 우선한다.
- 리뷰 판단 경계: 실제 사람의 성공 호환성은 미검증(실제 테스트 필요), 계약/동의/식별정보 수명주기/회원·거주·배지 연결은 비출시(후속 구현 필요), 영속 TTL/재사용/분산 replay는 미정(전체 완료 아님), 운영 배포/설정·외부 wire log는 미점검(별도 출시 검증), 테스트 건수는 주 실행자의 실제 실행 증거(리뷰어 독립 실행 수치 아님)다.
- 리뷰 회귀 RED:6건 중5건 실패(본문 지연4건 TimeoutException, JSON-first 중복 Content-Type1건 잘못 성공), HTML-first1건은 기존에도 거부. 두 Important를 한 번의 수정으로 보완해 최종 identity **126/126 PASS**, fail/skip0 (1m37s): 기존58 + 어댑터68. 실제 factory의 거부 응답을3초 안에 반환하고 서버의 후속 쓰기에 연결 취소가 관측되는지까지 확인했다.
- 리뷰 전 전체 회귀는 두 보완을 우선하기 위해 자체 테스트 워커만 대조 후 중단했다(10m32s/exit-1). 통과 증거로 쓰지 않는다. 수정 후 `full-final.log`의 완주 결과만 최종 전체 회귀로 기록한다.
- 최종 전체 회귀: Java17 / Windows / Gradle8.14.3, `backend/gradlew.bat test --no-daemon --console=plain` **BUILD SUCCESSFUL (18m55s)**. 새로 작성된 JUnit XML512개: 전체3,960건 중 **3,920 PASS, 실패/오류0, 기존 조건부 로컬 인프라40 skip**. 위 identity126건은 이 전체 수치의 부분집합이며 중복 합산하지 않는다. 기본 test에서 제외하는 postgres / stt-kafka-e2e / matching-eval 태그는 이번 실행 범위가 아니다. DB/마이그레이션 변경은 없으며 PostgreSQL 전용 통합을 실행했다고 주장하지 않는다.
- 최종 검증 증거: `.superpowers/sdd/2026-11-05-portone-test-lookup/full-final.log` 및 `backend/build/test-results/test/TEST-*.xml` (2026-11-05 15:55 KST). 소스 개인정보 로그 검사1 PASS, 기존 allowlist14건/failures0. 실제 로컬 시크릿과 공개 소스·문서7개를 메모리에서 대조해 actualSecretFound=false. 원문은 출력하지 않았다. 공백 검사 통과, develop 대비 Flyway diff 없음.

## 2026-10-30 mock-only 재검증 (이전 단계)

- 2026-10-30 사용자 확인: 제공자/계약 미정, 기존 mock 검증까지만 유지.
- 브랜치 `codex/S15P31F104-217-identity-mock-verification`. 최신 develop `8871820` + 세 BE 구현을 로컬 통합한 `ccf3023`에서 clean 전체 회귀 성공. 이후 문서만 변경.
- 기존 `IdentityVerificationAttemptTest` **38/38**, `IdentityVerificationCapabilitiesHttpTest` **20/20**, 합계 **58/58 통과·실패/skip 0**. 기존 구현을 재작성하거나 새 운영 동작을 추가하지 않았다.
- 다른 회원/제공자/요청 참조, 손상 결과·예외, 완료/만료 경계, 실패·취소·중복·동시 검증과 진단 문자열 비노출을 확인했다. mock의 VERIFIED는 내부 테스트 인스턴스 상태다.
- JWT 필수·관리자 쿠키 대체 거부, 고정 DISABLED, query 활성화 거부, 쓰기 405, 시작/콜백/mock 성공 경로 404, Provider/Attempt bean 미등록을 HTTP 회귀로 확인했다.
- 전체 검증: 일반 3,681 통과·기존 조건부 local 인프라 37 skip, 신규 PG 32 통과, 실패 0(14m58s). [명령·환경·범위](BE-4_INTEGRATION_2026-10-30.md).
- 실제 제공자 암호/서명·운영 요청/결과·DB/분산 replay·실명 암호화/심사 접근/파기·거주 신청/배지 연동은 **미구현/미검증**. 제공자/계약·비용·TTL/재사용 정책은 미정이다.
- 운영 Provider·인증 완료 API·개인정보 수집·배포는 추가하지 않았다. **전체 BE-074는 In Progress 유지**, 검증 기록 브랜치의 부분 MR로 자동 Done시키지 않는다.
