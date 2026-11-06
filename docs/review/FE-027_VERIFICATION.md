# FE-027 검증 기록 — 2026-11-05

## 범위·기준

- Jira S15P31F104-189 / 박재명 / 기존 5SP. develop `3c76a3a3` 기반 `codex/S15P31F104-189-listing-inquiry`.
- 착수 커밋 `f7c68b97` 원격 push 후 In Progress·active S03 자동 반영을 조회했다. 완료 코드 push/MR/병합·운영 배포는 별도 요청 전 수행하지 않는다.
- 추가한 것은 LIVE 매물의 앱 내 상담 접수 연결이다. 외부 전화 발신까지 구현·검증했다고 표현하지 않는다.

## TDD·회귀

| 검증 | 관측 결과 |
| --- | --- |
| 신규 매물 세션·sheet 테스트 | 기능 부재에서 10건 실패 → 10/10 통과 |
| 실제 LIVE route wiring | callback 부재 실패 → 통과; 신규 전체 11/11 |
| 기존 광고 회귀 | 170/170 통과 |
| 전체 frontend `npm test` | 423/423 통과, skip/fail 0 |
| frontend lint | 0 errors; 기존 community.withSequence / home.hasUnread 경고 2개 유지 |
| frontend typecheck | 통과 |
| 문의 HTTP 테스트 | 새 경로 부재 1건 실패 → 4/4 통과 |
| PostgreSQL 매물·기존 분양 문의 | 22/22 통과, fail/error/skip 0 (매물 14 + 기존 분양 8) |
| 전체 일반 backend + bootJar | Linux clean test/bootJar BUILD SUCCESSFUL(8m 51s). 508 suites, 3,874건 중 3,834 통과·기존 skip 40·fail/error 0 |
| UI 기계 검사 | Impeccable detect 결과 [] |
| 독립 코드 리뷰 | Critical/Important/Minor 0; 직접 실행 결과는 별도 확인 대상으로 분리 |

PG 테스트 설정에서 cleanup-enabled 누락으로 503 차단, 거래완료 테스트의 증빙 참조에 공백이 있어 400 차단을 확인했다. 기존 안전장치는 변경하지 않고 테스트 전용 설정과 합성 참조만 올바른 계약으로 수정했다. 최종 PostgreSQL 실행은 BUILD SUCCESSFUL(2m 43s), XML의 22건 모두 성공이다.

Windows 전체 일반 테스트 실행은 Spring classpath 파일 탐색 지연으로 중단했으며 통과로 계산하지 않는다. 동일한 현재 소스만 새 Linux 경로에 복사해 네트워크 없는 기존 로컬 검증 이미지에서 전체 일반 테스트와 bootJar를 별도 실행해 통과했다. PostgreSQL 통합 테스트는 로컬 Docker의 실제 PostgreSQL로 실행했다.

- Linux 검증 이미지: `f104-fe027-backend-verification:20261105`; `/fe027-verification`에 현재 backend 소스와 Gradle 빌드 파일만 복사하여 `./gradlew --offline clean test bootJar --no-daemon --console=plain` 실행.
- 전체 일반 테스트 XML은 자료 작업 공간의 `tmp/fe027-backend-results-20261105/test`에 보관했다. 새로 만든 읽기용 컨테이너만 제거했으며 운영/기존 로컬 컨테이너·볼륨은 변경하지 않았다.
- 최종 FE 전체 423/423 및 lint/typecheck 재실행과 `git diff --check`도 통과했다. 위 테스트 값/미리보기는 운영 활성화 증거가 아니다.

## UI·개인정보 경계

- 현재 소스의 ListingDetailScene/PresaleInquirySheet를 React Native Web으로 렌더링했다. 예시 아파트·사무소·연락처와 로컬 합성 HTTP 응답만 사용했다.
- 375×760: 상세 CTA, 수신자·입력·미체크 동의, 동의 전 비활성 접수, 접수 후 연락처 제거 및 NOT_DELIVERED 안내 확인.
- 760×375: sheet 내부 스크롤과 닫기/결과 안내 확인. 가로/세로를 변경해도 개인정보를 외부로 보내지 않았다.
- 503 합성 응답: 입력/접수 버튼 없이 접수 불가·안내 재확인 표시 확인.
- 캡처는 작업 공간 외부 검증 폴더 `tmp/fe027-web-preview/{detail,form,received,unavailable}-375.jpg`. 운영 사용자/연락처/인증값은 포함하지 않는다.
- 실제 Expo Android 실행·OS 키보드·네이티브 스크린리더·실서버·실제 업체 전달/상담/전화 발신은 검증한 것으로 주장하지 않는다. 브라우저의 네이티브 대체 모듈은 검증 전용이며 앱 코드/배포에 들어가지 않는다.

## 유지한 경계·판단

- 기존 무료 사용자 흐름, 지도 분양 광고만 노출, 찜 광고 없음, 확인일·가격/면적 필터·단지 정보 버튼 미표시를 유지한다.
- 기존 공통 문의 gate·동의/보관/암호화 정책·DB/ERD/Flyway는 변경하지 않는다. 운영 기본 차단과 정책 미정은 유지한다.
- 전화번호를 공개하고 외부 발신하는 대신 앱 내 동의 기반 상담을 연결한 범위다. 접수는 실제 전달·상담 성사·유효 문의·매출이 아니다.
- 독립 리뷰가 실행 판단을 보류한 HTTP/PG 결과는 직접 확인하고, 네이티브·실서버·외부 전달은 위 한계로 명시한다. 문서·머지 여부만으로 Jira Done을 주장하지 않는다.

## MR 제출 전 통합·재검증 — 2026-11-05

- 사용자 요청으로 완료 코드 push/MR 생성을 진행한다. 최신 develop `ff44e2f8`을 일반 merge `0dcb7ab9`로 반영했다. 관리자 매물 운영 화면·AI 부하 평가 문서 7개 파일만 유입됐으며 FE-027 구현 커밋 `29e24994` 대비 backend/frontend 제품·테스트 소스는 동일하다.
- 현재 frontend 전체 `npm test`를 다시 실행해 423/423·skip/fail 0, lint 오류 0(기존 경고 2), typecheck 통과를 확인했다.
- 통합된 admin 전체 46 suites / 541 tests 통과, typecheck·Vite production build 통과. 기존 500kB 초과 번들 경고는 유지하며 숨기거나 무관한 번들 변경은 하지 않았다. 최초 시도는 node_modules 부재로 실행기를 찾지 못했으며, 기존 lockfile을 로컬 캐시에서 설치한 뒤 실제 통과 결과만 집계했다.
- backend/frontend 소스가 동일하므로 위 Linux 3,834 통과·40 skip 및 PostgreSQL 22/22 결과의 코드 기준도 일치한다. 이를 전체 backend를 이번 단계에서 다시 실행한 것으로 표현하지 않는다.
- 브랜치/작업 트리를 유지한다. develop 직접 push, force push, MR 병합, 운영 배포·문의 활성화, 다른 Jira 업무 상태 변경은 수행하지 않는다.

## MR !228 develop 동기화·Flyway 가드 재검증 — 2026-11-06

- MR source `6abd1dab`은 최신 develop `16659feb`보다93커밋 뒤처져 있었다. 이 MR의 원래 기능 diff에는 SQL 변경이 없지만 V102~V106이 source에 없어 `IMMUTABLE_MIGRATION_CHANGED`5건을 재현했다. 구 source에는 가드 파일도 없으므로, develop과 전체 `infra/cd` Git 트리가 같은 검증된 로컬 도구로 source Git blob을 검사했다.
- develop을 기존 `codex/S15P31F104-189-listing-inquiry`에 정상 merge했다. Git 충돌 없이 통합됐으며 기존 문의 구현과 target 변경을 모두 유지했다. 병합 결과의 migration 디렉터리 Git tree `0c4d5deea369b7b192721c85fad4a635848c1497`은 develop과 동일하다. SQL 작성/수정/이름 변경·Flyway repair·가드 완화·운영 DB 변경 없음.
- frontend 전체 `npm test`: **436/436 PASS, fail/skip/cancel0**. `npm run lint`: 오류0, 기존 community.withSequence/home.hasUnread 경고2. `npm run typecheck`: 통과.
- `InquiryWorkflowHttpTest`: **4/4 PASS, 실패·오류·skip0**(3m12s, 컴파일 포함). 실제 격리 PostgreSQL **48/48 PASS, 실패·오류·skip0**(2m13s): 매물14·기존 분양8·공통 문의26. 이 실행은 전체 일반 backend/모든 PG/admin/Android/실서버 재검증이 아니다.
- Git blob 기반 migration guard는 통합 커밋 생성 후 같은 develop 기준으로 재실행하고 원격 현재 source의 `flyway-guard` 결과와 함께 MR에 기록한다. 이전 source pipeline 성공으로 간주하지 않는다. MR 자체 병합·배포·실제 문의 수집 활성화·Jira Done 처리는 하지 않는다.
- 첫 동기화 커밋 `1f0c7dd4`는 로컬 guard PASS였으나 검증 중 develop에 사진 추천 V107(`3c5f0f31`)이 추가되어 원격에서 다시 차단됐다. 같은 브랜치에 새 develop을 정상 merge했고 SQL 원본은 그대로 보존했다. 최종 migration Git tree `7e4b051844cfa2d1b95edc08c9c0838968e6a858`은 이 target과 동일하다.
- V107 통합 뒤 문의 HTTP **4/4 PASS(56s)** 및 격리 PG **48/48 PASS(1m34s)**를 다시 확인했다(매물14·분양8·공통26, 실패·오류·skip0). frontend Git tree `b8809113607b137c642a0b4982f3a7a03fc9de36`은 위436건·lint/typecheck를 검증한 버전과 같으며 문의 구현·테스트도 그대로다. 테스트하지 않은 전체 backend/admin/네이티브/운영 검증까지 성공으로 확장하지 않는다.
