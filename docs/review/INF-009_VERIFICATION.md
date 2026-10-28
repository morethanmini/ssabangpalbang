# INF-009 검증 기록 (2026-10-28)

Jira S15P31F104-268. 기준 develop 8ed2127, 시작 커밋 5a264ec.
이전 승인 설정 9dcf5d3를 선별 통합하며 최신 앱 링크·기능 코드·전체 test 연결은 보존한다.

## 기준선과 TDD

- 기존 frontend 전체 `npm test`: 220/220 통과. `npm run typecheck`: exit 0.
- 테스트 먼저: build config 14건과 기존 Android 권한 7건을 실행해 8 통과/13 실패를 확인했다. 누락된 프로필·고정 runtime/OTA·내부 변형 guard·GPS 릴리스 오버레이·루트 업로드 경계가 실패 원인이다.
- 실제 Expo loader 사용 중 skipPlugins가 plugins 배열을 삭제하는 하네스 오류 2건은 제품 실패로 계산하지 않았다. 옵션을 제거해 실제 플러그인을 평가한다. core 권한은 플러그인 재선언 가능성을 반영하여 blockedPermissions 제거 선언을 검사한다.

## 통합 회귀 결과

- `npm test`: 전체 234/234 통과, fail/skip 0. 기존 220건과 신규 build config 14건을 모두 실행했다. Android 권한 회귀에는 양 트랙 release overlay 거부/debug 경고를 포함한다.
- `npm run typecheck`: exit 0.
- `eslint app.config.ts scripts/androidPermissionPolicy.mjs scripts/androidPermissionPolicy.test.mjs scripts/gpsBuildConfig.test.mjs`: exit 0, 출력 없음.
- `git diff --check`: exit 0.
- 최종 독립 리뷰는 로컬 구현 커밋 후 수행하며 별도로 결과를 기록한다. 새 산출물/실기기 검증은 수행하지 않았다.

## 병합 develop 백엔드 검증

이번 브랜치를 만들기 전 실제 원격 develop 8ed2127에서 `./gradlew test --no-daemon --console=plain`을 실행했다. BUILD SUCCESSFUL(12m1s), JUnit 총 3,522건 중 3,485 통과·37 skip·failure 0·error 0. 기존 deprecation/unchecked/JVM 경고는 남아 있다. 이번 변경은 backend/Flyway를 수정하지 않는다.

## 판단·검증 경계

- 최신 INF-003의 ssabangpalbang.kr 링크 helper를 우선한다. 과거 k15f104 hardcoding은 가져오지 않는다. API/WS와 웹/공유 링크는 역할이 다르다.
- 실제 Expo config loader는 TypeScript의 확장자 없는 최신 helper를 처리한다. 테스트는 dotenv를 끄고 모든 사용 공개 설정·Firebase 경로를 합성 값으로 덮어쓴다. 실환경 파일/키는 열람하지 않는다.
- 플러그인 평가는 config와 native mod 등록까지다. native prebuild·merged manifest·새 APK/AAB 실물 검증은 아니다.
- 기존 일반 preview/production 채널·fingerprint와 서명/식별자는 보존한다. 내부 테스트 변형만 고정 runtime/OTA 비활성이다.
- 과거 `codex/S15P31F104-193-release-build-verification`의 AAB 38 검증은 과거 소스 증빙이다. 이번에는 추가 클라우드 빌드·EAS 환경변수·서명·submit/update·운영 배포·기기 설치를 하지 않는다.
- 현재 소스의 산출물·설치/업데이트·좌표 미전송·외부 서비스/Play 통합은 원 업무 193/133에 남긴다. STT와 실제 기기 검증 보류도 유지한다. 부분 구현만으로 원 업무를 Done 처리하지 않는다.
