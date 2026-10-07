# Release test result — v1.0.1 preview APK

- Overall status: **HISTORICAL PARTIAL PASS — authenticated review path and production AAB passed before later app changes**
- Release source commit (Jira release record): `265e6d9379fe56776f8090ae5e8c7b59288fd163`
- EAS preview Build ID: `c8a24278-ab42-4199-a632-caf08c11f1fc`
- APK SHA-256: `B73B5D7F383B0A5234D5CD4E0A13B9394369AEA23E4292D9140787EF956C2C70`
- APK size: `288,528,920` bytes
- App identity: `com.ssafy.ssabangpalbang`, version `1.0.1`, versionCode `14`
- Build properties: targetSdk `36`, non-debug
- Signing certificate SHA-256: `dd259fbd1bdba0bef81a24cf0a5d176e1ee12f00238441cedf0aa1a0a70adf77`
- Test time: `2026-08-07 +09:00`
- Tester: Codex automated UI validation
- Device: temporary Pixel 8 emulator, Android 16 / API 36
- Backend: `https://i15a701.p.ssafy.io`

APK는 사용자가 제공한 EAS preview 산출물이다. 아래 production AAB는 같은 릴리즈
커밋에서 별도로 생성하고 구조·서명을 검증했다. 이후 기능 변경을 포함하지 않으므로
두 파일 모두 현재 원스토어 최종 업로드 대상은 아니다.

## Production AAB

| Item | Verified value | Result |
|---|---|---|
| EAS Build ID | `326dda2a-0a0f-436b-8ccd-e6e18b37bb8c` | PASS |
| Build URL | `https://expo.dev/accounts/p6ix-ssafy/projects/ssabangpalbang/builds/326dda2a-0a0f-436b-8ccd-e6e18b37bb8c` | PASS |
| Git commit | `265e6d9379fe56776f8090ae5e8c7b59288fd163` | PASS |
| Profile / runtimeVersion | `production` / `3c242c76914b924879222a9a4d84398bce56d36e` | PASS |
| App version / versionCode | `1.0.1` / `18` | PASS |
| Local file | `binary/ssabangpalbang-v1.0.1-18.aab` (gitignored) | PASS |
| File size | `204,063,820` bytes | PASS |
| SHA-256 | `940EF809EDE9277CD97745CEFE01DF1C85A733C1A722E0D0A2B44D8B57DDDC81` | PASS |
| AAB ZIP structure | 2,066 entries; base manifest and `BundleConfig.pb` present | PASS |
| JAR signature | `jarsigner -verify` exit 0 | PASS |
| Signing certificate SHA-256 | `DD:25:9F:BD:1B:DB:A0:BE:F8:1A:24:CF:0A:5D:17:6E:1E:E1:2F:00:23:84:41:CE:DF:0A:A1:A0:A7:0A:DF:77` | PASS |

첫 production 요청 `86def499-2681-48ef-a7a7-c05701fca505`(versionCode 17)은
로컬과 EAS 러너의 expo-updates fingerprint 불일치로 실패했다. Firebase 설정 파일을
로컬 fingerprint 계산에 포함해 재요청했고, 성공 빌드는 해당 설정 단계를 통과했다.

## Android authenticated E2E

| Scenario | Result | Sanitized evidence / note |
|---|---|---|
| Clean install and first launch | PASS | 별도 Android 16 AVD에 APK 설치·실행 |
| Permission disclosure | PASS | 위치·카메라·사진·마이크·알림의 선택 권한 목적 표시 |
| Login and session recovery | PASS | 기본 심사 계정 로그인, 앱 재진입 후 세션 유지 |
| Notification permission denial | PASS | Android 알림 권한 거부 후 홈 정상 이용 |
| Home and My page | PASS | 홈·마이 렌더링, 실제 닉네임과 스터디 3건 확인 |
| Prepared study data | PASS | 도곡렉슬 스터디와 완료된 역삼경남 스터디 노출 |
| AI report list | PASS | `역삼경남 · 결남 · 참여 2명`, 완료일 표시 |
| AI report detail | PASS | 요약, 긍정·부정 의견과 공유 UI 렌더링 |
| Peer membership | API VERIFIED | 두 멤버 계정 모두 도곡렉슬·역삼경남 참가 상태 |
| Signup/logout | NOT RUN | 심사 핵심 읽기 동선 밖이며 계정 데이터 보존 |
| Apartment search/map/location | NOT RUN | 실기기 위치·지도 동선 별도 필요 |
| Study create/join mutation | NOT RUN | 준비된 데이터의 불필요한 변경 방지 |
| Field visit GPS/photo/audio/STT | NOT RUN | 실제 허용 위치와 실기기 센서 필요 |
| Chat WSS/STOMP send/receive | NOT RUN | 두 번째 로그인 기기/담당자 필요 |
| FCM receive/deep link | NOT RUN | 운영 발송 경로 필요 |
| Permission permanent-denial recovery | NOT RUN | 실기기 설정 복구 테스트 필요 |
| Network loss/background/re-entry | PARTIAL | 앱 재진입·세션 유지만 확인 |
| Account deletion | NOT RUN | 현재 계정은 테스트 데이터에 연결됨; 별도 폐기용 계정 필요 |

## Prepared review data observations

- 기본 계정의 실제 닉네임은 요청값 `나는스터디장`과 달리 `나는스터디장1`이다.
- 기본 계정에는 심사 대상 두 건 외에 `르엘도 좋아` 스터디가 추가로 있다.
- 멤버 계정 2에는 별도의 진행 중 스터디가 있어 회원 탈퇴 테스트에 적합하지 않다.
- 역삼경남 리포트는 목록과 상세 모두 오류 없이 열렸다.

## Evidence files

- `screenshots/01-my-studies.png` — 로그인 후 마이·스터디 목록
- `screenshots/02-report-list.png` — 역삼경남 리포트 목록
- `screenshots/03-report-detail.png` — 역삼경남 리포트 상세

스크린샷에는 비밀번호·토큰·Authorization header가 포함되지 않는다.

## Remaining release blockers

1. 최종 APK를 준비하고 ONE store 기존 최대 versionCode 및 App Signing 정책과 대조
2. 실제 Android 기기에서 위치·사진·마이크·FCM·채팅 검증
3. 별도 회원 탈퇴용 계정 또는 탈퇴 제한 조건 확인
4. 원스토어 개발자 계정 소유자가 상품 정보·등급·개인정보·연락처·이미지를 확정하고 제출

- Open issue/reference: [S15P11A701-386](https://ssafy.atlassian.net/browse/S15P11A701-386)
- Production AAB: **BUILT AND LOCALLY VERIFIED; HISTORICAL**
- Release test decision: **PARTIAL PASS — review login/report path is ready; final upload APK and store-side checks remain**
