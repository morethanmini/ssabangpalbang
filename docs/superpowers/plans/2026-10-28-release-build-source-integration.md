# INF-009 Release Build Source Integration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Direct implementation + one final independent review, preserving the prior approved method.

**Goal:** 기존 승인 core/GPS 분리 빌드 설정을 최신 develop에 선별 통합한다.
**Architecture:** 승인 구현 9dcf5d3에서 필요한 설정/회귀만 재사용한다. 최신 appLinkOrigin.js 단일 지점·도메인과 모든 기능/test 명령은 보존한다. 별도 remote build나 출시 작업은 수행하지 않는다.
**Tech Stack:** 기존 Expo/React Native, Node test, TypeScript, ESLint. 신규 의존성·lockfile 변경 없음.
**Spec:** `docs/superpowers/specs/2026-10-28-release-build-source-integration-design.md`; 기존 승인 `codex/S15P31F104-193-release-build-verification:docs/superpowers/plans/2026-10-26-release-build-integration.md`의 소스 통합 부분.

## Global Constraints

- 신규 키 S15P31F104-268 / INF-009, 박재명·3SP·S02. 기존 193/133 전체 완료 처리 금지.
- 시작 커밋 5a264ec 및 전용 브랜치 푸시 후 In Progress 확인 완료. 실제 원격 develop 8ed2127 기준.
- ssabangpalbang.kr 앱 링크 단일 지점과 관련 플러그인/공유 링크를 보존한다.
- REST/WS 샘플만 k15f104.p.ssafy.io로 맞춘다. 비밀값·서명·원격 환경변수 변경 금지.
- core/GPS 4개 프로필과 테스트 runtime/OTA 정책은 기존 승인 값을 재사용한다. 운영 채널·fingerprint 유지.
- 새 원격 빌드/submit/update/deploy/실기기 작업·서명 변경 없음. STT 기능 테스트 보류.
- 전체 앱/백엔드 소스·공통 계약·의존성/lockfile 보존. 구 브랜치 전체 checkout/merge 금지.

## Review Focus

1. 명시된 테스트 프로필이 APP_ENV 오설정으로 릴리스 검증을 우회하지 않는다.
2. 내부 개발자 flag가 core·일반 preview·production에 허용되지 않는다.
3. 과거 설정 통합으로 최신 ssabangpalbang.kr 단일 링크와 새 test 명령이 유실되지 않는다.
4. EAS 업로드 경계가 앱/계약을 포함하고 비밀 파일·다른 서비스·생성물을 제외한다.
5. 소스/합성 config 검증을 실제 새 AAB·권한·설치·GPS 미전송·운영 검증으로 과장하지 않는다.

## Task 1: 기존 승인 구성 선별 통합 및 검증

**Files:** frontend/eas.json, frontend/app.config.ts, frontend/package.json, frontend/.env.example, frontend/.env.production.example, frontend/scripts/androidPermissionPolicy.mjs 및 .test.mjs, 새 frontend/scripts/gpsBuildConfig.test.mjs, 새 .easignore. docs/ANDROID_PERMISSION_CHECK.md, 새 docs/requirements/INF-009.md, 새 docs/review/INF-009_VERIFICATION.md.

**Interfaces:** 기존 EAS profile inheritance와 APP_VARIANT/EXPO_PUBLIC_RELEASE_TRACK, Expo `getConfig`의 exp, `evaluateManifest(manifest, track)`.

- [ ] 기존 npm test/typecheck 기준선을 확인한다. 의존성을 재설치하거나 junction을 덮어쓰지 않는다.
- [ ] 9dcf5d3의 gpsBuildConfig 회귀를 재사용하되 최신 확장자 없는 TS import를 처리하는 실제 Expo config loader로 평가한다. 합성 입력을 명시하고 APP_LINK_ORIGIN=''로 환경 오염을 차단한다. 기대 앱 링크는 ssabangpalbang.kr이며 core는 intentFilters=[].
- [ ] 기존 Android 권한 테스트에 양 트랙 릴리스 오버레이 거부와 양 트랙 debug 경고 회귀를 먼저 추가한다.
- [ ] focused 테스트를 실행해 missing profile/OTA·runtime/변형 guard/오버레이 등 의도한 실패를 확인한다. 테스트 하네스 자체 오류는 product RED로 계산하지 않는다.
- [ ] 최소 설정 패치를 적용한다. app.config의 과거 i15→k15 host hunk는 제외하고 현재 appLinkHost(APP_LINK_ORIGIN)를 유지한다. 최신 package.json에 새 test:build-config만 추가하고 전체 test 연결을 보존한다.
- [ ] focused 회귀 및 전체 npm test, `npm run typecheck`, 변경 JS/TS 파일 ESLint, diff check를 실행한다. 프로필·링크·권한·archive 경계가 실패 없이 검증돼야 한다.
- [ ] 요구사항·권한 문서·검증 기록에 이전 AAB와 이번 소스 검증, 미실행 외부/기기 관문을 분리한다.
- [ ] 로컬 커밋 후 전체 브랜치 최종 독립 리뷰 1회. Critical/Important만 테스트-first 수정 후 재검증하고 판단/미검증 한계를 기록한다.
- [ ] Jira에 코드/검증 증빙을 남기고 로컬 결과를 인계한다. 완료 코드 푸시·MR/배포/Done은 하지 않는다.

## Self-Review

- 원 승인 소스 통합의 재개이며 remote build/도메인 정책 변경은 포함하지 않는다.
- Review Focus 1/2/3/4는 실제 config/프로필/ignore/manifest fixture 테스트, 5는 요구사항·검증 문서와 최종 인계로 확인한다.
- 공유 인터페이스는 단일 Task 안의 Expo profile/config/permission contract다. 후속 실제 산출물 검증은 193/133에 남는다.
