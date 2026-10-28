# INF-009 검증 기록 (2026-10-28)

Jira S15P31F104-268. 기준 develop 8ed2127, 시작 커밋 5a264ec.
이전 승인 설정 9dcf5d3를 선별 통합하며 최신 앱 링크·기능 코드·전체 test 연결은 보존한다.

## 기준선과 TDD

- 기존 frontend 전체 `npm test`: 220/220 통과. `npm run typecheck`: exit 0.
- 테스트 먼저: build config 14건과 기존 Android 권한 7건을 실행해 8 통과/13 실패를 확인했다. 누락된 프로필·고정 runtime/OTA·내부 변형 guard·GPS 릴리스 오버레이·루트 업로드 경계가 실패 원인이다.
- 실제 Expo loader 사용 중 skipPlugins가 plugins 배열을 삭제하는 하네스 오류 2건은 제품 실패로 계산하지 않았다. 옵션을 제거해 실제 플러그인을 평가한다. core 권한은 플러그인 재선언 가능성을 반영하여 blockedPermissions 제거 선언을 검사한다.

## 통합 회귀 결과

- 리뷰 수정 전 `npm test`: 전체 234/234 통과, fail/skip 0. 기존 220건과 신규 build config 14건을 모두 실행했다. Android 권한 회귀에는 양 트랙 release overlay 거부/debug 경고를 포함한다.
- `npm run typecheck`: exit 0.
- `eslint app.config.ts scripts/androidPermissionPolicy.mjs scripts/androidPermissionPolicy.test.mjs scripts/gpsBuildConfig.test.mjs`: exit 0, 출력 없음.
- `git diff --check`: exit 0.
- 최종 독립 리뷰는 로컬 구현 커밋 후 수행했고 아래에 결과를 기록했다. 새 산출물/실기기 검증은 수행하지 않았다.

## 최종 독립 리뷰와 수정

- 8ed2127..622cdd8 전체 브랜치 독립 리뷰: Critical 0 / Important(P2) 1 / Minor 0. 리뷰어는 focused 21/21와 diff check를 독립 실행했다. 전체 suite/type/lint/backend는 구현자의 별도 실행 증빙이다.
- P2: 루트 `.easignore`가 기존 Firebase 서비스 계정·임시 토큰 제외 규칙 일부를 빠뜨렸다. `requireCommit=true`의 full-Git 업로드는 커밋 콘텐츠를 복제하므로 현재 유출의 증거는 아니지만, 기본/No-VCS 경로 및 tracked sensitive file 방어에 공백이 있었다.
- 합성 `frontend/firebase-service-account.json` 경로가 포함되는 실패를 먼저 재현했다. root/frontend gitignore를 검토하고 두 허용 루트에 적용되는 서비스 계정·임시 토큰/디렉터리·비밀 설정·생성물 제외를 보존했다. 기존 입력 포함 회귀와 신규 비밀 파일 회귀 2/2 통과. 실제 비밀 파일 내용은 읽지 않았다.
- 수정 후 `npm test` **235/235**, fail/skip 0 (기존 220 + build config 15). `npm run typecheck`, 변경 JS/TS 4개 ESLint, `git diff --check` 모두 exit 0. 같은 변경에 대한 재리뷰는 하지 않고 테스트-first 수정과 전체 suite로 검증했다.
- Critical/Important 미해결 0, 보류 Minor 0. 실제 archive/새 native 산출물·외부/기기 관문은 아래 판단 경계에 남긴다. 완료 코드 푸시·MR·배포·원 업무 Done 처리는 하지 않는다.

### 리뷰에서 판단을 유보한 부분에 대한 결정

1. 실제 EAS CLI 아카이브: 합성 패턴·필수 입력 fixture만 이번 소스 관문으로 사용한다. CLI/버전별 실제 파일 집합은 차이가 있을 수 있어 이후 검사 필요.
2. 실비밀 파일: 내용/존재는 검사하지 않고 알려진 경로를 제외한다. 유출이 있었다고 주장하지 않는다. 새 이름의 비밀값·tracked 파일은 업로드 전 별도 감사 필요.
3. native manifest·서명·설치/업데이트·런타임 OTA: 현재 미실행, 원 업무 193/133 유지. config와 native 결과 차이 가능성은 남는다.
4. GPS 미전송·Mapbox·OAuth/assetlinks·푸시·서버/Play·STT: 외부/기기 관문과 STT 보류 유지. 해당 통합의 동작 보장은 없다.
5. 기존 demo 검증·core 개발 오버레이: 이번에 변경하지 않는다. 출시 용도로 쓰려면 기존 동작도 별도 검증 필요.
6. 일반 build/out 생성물: 실제 존재/업로드는 확인하지 않았다. 기존 제외 규칙만 업로드 경계에 보존하며 실제 아카이브 완전성은 미검증이다.
7. 전체 검증 독립성: 리뷰어는 focused/diff만 재실행했고, 전체 프론트·타입·린트·백엔드는 구현자가 실행했다. 전체 관문은 두 명의 독립 실행 증빙이 아니다.

## 병합 develop 백엔드 검증

이번 브랜치를 만들기 전 실제 원격 develop 8ed2127에서 `./gradlew test --no-daemon --console=plain`을 실행했다. BUILD SUCCESSFUL(12m1s), JUnit 총 3,522건 중 3,485 통과·37 skip·failure 0·error 0. 기존 deprecation/unchecked/JVM 경고는 남아 있다. 이번 변경은 backend/Flyway를 수정하지 않는다.

## 판단·검증 경계

- 최신 INF-003의 ssabangpalbang.kr 링크 helper를 우선한다. 과거 k15f104 hardcoding은 가져오지 않는다. API/WS와 웹/공유 링크는 역할이 다르다.
- 실제 Expo config loader는 TypeScript의 확장자 없는 최신 helper를 처리한다. 테스트는 dotenv를 끄고 모든 사용 공개 설정·Firebase 경로를 합성 값으로 덮어쓴다. 실환경 파일/키는 열람하지 않는다.
- 플러그인 평가는 config와 native mod 등록까지다. native prebuild·merged manifest·새 APK/AAB 실물 검증은 아니다.
- 기존 일반 preview/production 채널·fingerprint와 서명/식별자는 보존한다. 내부 테스트 변형만 고정 runtime/OTA 비활성이다.
- 과거 `codex/S15P31F104-193-release-build-verification`의 AAB 38 검증은 과거 소스 증빙이다. 이번에는 추가 클라우드 빌드·EAS 환경변수·서명·submit/update·운영 배포·기기 설치를 하지 않는다.
- 현재 소스의 산출물·설치/업데이트·좌표 미전송·외부 서비스/Play 통합은 원 업무 193/133에 남긴다. STT와 실제 기기 검증 보류도 유지한다. 부분 구현만으로 원 업무를 Done 처리하지 않는다.
