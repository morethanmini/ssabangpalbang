# RELEASE MANIFEST — final APK pending

이 문서는 `S15P11A701-386` Release 식별자와 원스토어 인계 상태의 canonical record다.
비밀번호·토큰·환경 변수 값은 기록하지 않는다.

## Current final APK candidate

| Item | Value | Status |
|---|---|---|
| Binary type | APK | DECIDED FOR PREPARATION; STORE CONFIRMATION REQUIRED |
| Drop location | `onestore-release/incoming/` | READY |
| Validation command | `.\prepare-onestore-apk.cmd` | READY |
| Final APK identity/hash/signature | `evidence/artifact_validation.md`가 자동 상태의 단일 기준 | SEE GENERATED EVIDENCE |
| Upload checklist | `APK_UPLOAD_CHECKLIST.md` | READY |

아래 v1.0.1 preview APK와 production AAB는 검증된 historical artifacts다. 이후 기능
변경을 포함하지 않으므로 현재 원스토어 업로드 대상으로 사용하지 않는다.

## Application identity

| Item | Verified value | Evidence | Status |
|---|---|---|---|
| App name | 싸방팔방 | `frontend/app.config.ts` | SOURCE VERIFIED |
| Android package | `com.ssafy.ssabangpalbang` | source and preview APK | VERIFIED |
| Version name | `1.0.1` | source, preview APK, EAS production metadata | VERIFIED |
| Preview versionCode | `14` | installed preview APK | VERIFIED |
| Production versionCode | `18` | EAS Build `326dda2a-0a0f-436b-8ccd-e6e18b37bb8c` | VERIFIED |
| targetSdk | `36` | preview APK and release source | VERIFIED |
| EAS project | `@p6ix-ssafy/ssabangpalbang` | EAS `project:info` | VERIFIED |
| EAS projectId | `e93e1e1c-53c8-4005-a7f3-a881fd1efad5` | source and EAS `project:info` | VERIFIED |

## Commit identity

| Source | Commit SHA | Status |
|---|---|---|
| Release baseline | `265e6d9379fe56776f8090ae5e8c7b59288fd163` | VERIFIED |
| Jira-recorded master/release/tag target | `265e6d9379fe56776f8090ae5e8c7b59288fd163` | VERIFIED IN JIRA |
| Preview APK release record | `265e6d9379fe56776f8090ae5e8c7b59288fd163` | VERIFIED IN JIRA |
| Production AAB EAS metadata | `265e6d9379fe56776f8090ae5e8c7b59288fd163` | VERIFIED |

Production AAB는 현재 기능 브랜치와 분리된 clean detached worktree에서 위 SHA로 빌드했다.

## Android artifacts

### Historical preview APK

| Item | Value | Status |
|---|---|---|
| EAS Build ID | `c8a24278-ab42-4199-a632-caf08c11f1fc` | VERIFIED |
| version / versionCode | `1.0.1` / `14` | VERIFIED |
| File size | `288,528,920` bytes | VERIFIED |
| SHA-256 | `B73B5D7F383B0A5234D5CD4E0A13B9394369AEA23E4292D9140787EF956C2C70` | VERIFIED |
| Build type | non-debug APK | VERIFIED |

### Historical production AAB

| Item | Value | Status |
|---|---|---|
| EAS Build ID | `326dda2a-0a0f-436b-8ccd-e6e18b37bb8c` | VERIFIED |
| Build URL | `https://expo.dev/accounts/p6ix-ssafy/projects/ssabangpalbang/builds/326dda2a-0a0f-436b-8ccd-e6e18b37bb8c` | VERIFIED |
| Build profile | `production` | VERIFIED |
| runtimeVersion | `3c242c76914b924879222a9a4d84398bce56d36e` | VERIFIED |
| version / versionCode | `1.0.1` / `18` | VERIFIED |
| File name | `ssabangpalbang-v1.0.1-18.aab` | VERIFIED |
| Local location | `onestore-release/binary/` (gitignored) | VERIFIED |
| File size | `204,063,820` bytes | VERIFIED |
| SHA-256 | `940EF809EDE9277CD97745CEFE01DF1C85A733C1A722E0D0A2B44D8B57DDDC81` | VERIFIED |
| Structure | 2,066 ZIP entries; base manifest and `BundleConfig.pb` present | VERIFIED |
| JAR signature | `jarsigner -verify` exit 0 | VERIFIED |
| Signing certificate SHA-256 | `DD:25:9F:BD:1B:DB:A0:BE:F8:1A:24:CF:0A:5D:17:6E:1E:E1:2F:00:23:84:41:CE:DF:0A:A1:A0:A7:0A:DF:77` | VERIFIED |
| Preview/AAB signer match | 동일 fingerprint | VERIFIED |
| Existing maximum ONE store versionCode | 계정 소유자 확인 필요 | BLOCKED |
| `18 > existing maximum` | 개발자센터 기존 상품 값과 비교 필요 | BLOCKED |
| ONE store App Signing fingerprint | 개발자센터 정책과 대조 필요 | BLOCKED |

실패 이력: production Build `86def499-2681-48ef-a7a7-c05701fca505`는 versionCode 17을
할당받은 뒤 expo-updates runtime fingerprint 불일치로 실패했다. 성공 산출물은 반드시
versionCode 18과 성공 Build ID로 식별한다.

## Environment and deployment

| Item | Value | Status |
|---|---|---|
| Production API origin | `https://i15a701.p.ssafy.io` | VERIFIED |
| Production WebSocket origin | `wss://i15a701.p.ssafy.io/ws` | VERIFIED |
| Demo mode | disabled | VERIFIED |
| EAS production public variable set | required 7 values present; values not recorded | VERIFIED |
| EAS Firebase file variable | build runner injection and build success | VERIFIED |
| Jenkins deployment | Job #268 SUCCESS | VERIFIED IN JIRA |
| Production smoke | passed | VERIFIED IN JIRA |
| Authenticated live API | three review accounts and prepared data reachable | VERIFIED |
| Privacy policy public access | HTTP 200 without login prompt on 2026-08-07 | VERIFIED |
| Terms public access | HTTP 200 without login prompt on 2026-08-07 | VERIFIED |

## Review package

| Item | Status | Evidence |
|---|---|---|
| Review accounts created | VERIFIED | `review/review_account_guide.md` |
| Password delivery | HUMAN REQUIRED | 원스토어 심사자 전용 필드; 저장소 기록 금지 |
| 도곡렉슬 study data | VERIFIED | API and preview APK |
| 역삼경남 completed study/report | VERIFIED | API and preview APK |
| Authenticated report E2E | PASS | `evidence/release_test_result.md` |
| Real-device GPS/photo/audio/STT | NOT RUN | physical device/location required |
| Two-device chat | NOT RUN | peer login device/operator required |
| Account deletion | NOT RUN | separate disposable account required |

## Human-owned actions

| Action | Owner | Why human-only | Status |
|---|---|---|---|
| ONE store seller/developer login, MFA and identity verification | ONE store account owner | 개인·법인 인증 및 약관 동의 | BLOCKED |
| Existing maximum versionCode 확인 | ONE store account owner | 개발자센터 기존 상품 정보 접근 필요 | BLOCKED |
| App Signing 정책·fingerprint 대조 | ONE store account owner / release owner | 스토어 키 정책 결정 | BLOCKED |
| Category, age rating and data-safety answers | Product/legal owner | 정책상 책임 있는 사실 확인·선언 | BLOCKED |
| Public developer contact | Project owner | 공개할 이메일·전화·웹사이트 승인 | BLOCKED |
| Feature graphic and store screenshots | Content owner | 최종 이미지 선택·승인 | BLOCKED |
| Review passwords 입력 | ONE store account owner | 비밀정보 입력 | BLOCKED |
| Final APK upload and submission button | ONE store account owner | 외부 게시·심사 요청 | BLOCKED |

## Final readiness gate

| Gate | Status |
|---|---|
| Commit identity | PASS |
| Preview authenticated review path | PASS |
| Historical production AAB build/structure/signature/hash | PASS; NOT CURRENT CANDIDATE |
| Final APK identity/signature/hash | `evidence/artifact_validation.md` 참조 |
| Prepared review accounts/data | PASS WITH NOTED DATA DIFFERENCES |
| Privacy policy/terms unauthenticated access | PASS |
| ONE store existing versionCode/App Signing comparison | BLOCKED |
| Store listing decisions/assets/contact | BLOCKED |
| Real-device sensor, FCM and two-device chat | NOT RUN |
| ONE store upload/submission | NOT RUN |

- Technical release artifact readiness: **SEE `evidence/artifact_validation.md`**
- ONE store submission readiness: **BLOCKED BY HUMAN-OWNED STORE ACTIONS**
- Preparation-package handoff allowed: **YES, with the blockers above explicitly retained**
- Final upload-artifact handoff allowed: **NO until generated evidence is READY_FOR_STORE_UPLOAD**
