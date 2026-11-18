# Android 권한·Manifest·SDK 검사 기준 (core / gps)

- 이슈: S15P31F104-129 [FE-017] core·GPS 산출물별 권한/Manifest·SDK 검사
- 연결: PLAY-CORE-002(core 빌드 분리), INF-004(AAB·서명·버전 검증), FE-016(GPS 권한 선언·시연)
- 원칙: **설정 파일이 아니라 실제 산출물(APK/AAB)의 merged manifest 로 검사한다.**

## 1. 트랙 구분

빌드 환경변수 `EXPO_PUBLIC_RELEASE_TRACK` 하나로 나눈다. 값이 없으면 `gps`.

| 트랙 | 용도 | `app.config.ts` 동작 |
| --- | --- | --- |
| `core` | Google Play 첫 제출(비공개 테스트)용 GPS 없는 선행 버전 | 권한 선언은 `INTERNET` 만, 아래 18개 권한을 `blockedPermissions`(tools:node="remove")로 라이브러리 기본 선언까지 제거, 위치 포그라운드 서비스 끔, 공개 리포트 앱 링크 없음, FCM(google-services) 미사용 |
| `gps` | 위치·임장·사진·음성·알림까지 포함한 최종 버전 | 기존 설정 그대로 |

## 2. 권한 기준표

| 권한 | 사용 이유(gps) | core | gps |
| --- | --- | --- | --- |
| INTERNET | API 통신 | ✅ 필수 | ✅ 필수 |
| ACCESS_FINE_LOCATION / ACCESS_COARSE_LOCATION | 임장 시작 위치 확인, 지도 내 위치 | ❌ 금지 | ✅ |
| ACCESS_BACKGROUND_LOCATION | — (범위 밖) | ❌ 금지 | ❌ 금지 |
| FOREGROUND_SERVICE / FOREGROUND_SERVICE_LOCATION | 임장 궤적 수집(화면 꺼져도 유지) | ❌ 금지 | ✅ (FE-016 선언·시연 필요) |
| ACTIVITY_RECOGNITION | `expo-sensors` 기본 선언(걸음 수 Pedometer용). 앱은 Accelerometer만 써서 불필요 (FE-016, `docs/GPS_LOCATION_DECLARATION.md`) | ❌ 금지 | ⚠️ 제거 권장 — `app.config.ts` gps `blockedPermissions` 추가는 팀 확인 후 |
| CAMERA | 임장 현장 사진 | ❌ 금지 | ✅ |
| RECORD_AUDIO / MODIFY_AUDIO_SETTINGS | 임장 음성 메모 | ❌ 금지 | ✅ |
| READ_MEDIA_IMAGES / READ_MEDIA_VISUAL_USER_SELECTED / READ_EXTERNAL_STORAGE | 사진 첨부 | ❌ 금지 | ✅ |
| WRITE_EXTERNAL_STORAGE | Android 9 이하 경로 이미지 저장 | ❌ 금지 | ✅ |
| ACCESS_MEDIA_LOCATION | — | ❌ 금지 | — (선언 안 함) |
| POST_NOTIFICATIONS / RECEIVE_BOOT_COMPLETED / c2dm RECEIVE | 스터디·채팅·임장 푸시 알림 | ❌ 금지 | ✅ |
| SYSTEM_ALERT_WINDOW | 개발 빌드(dev launcher)에서만 붙음 | ❌ 금지 | 릴리즈 빌드에서 없어야 함 |
| ACCESS_NETWORK_STATE, ACCESS_WIFI_STATE, WAKE_LOCK, VIBRATE, USE_BIOMETRIC, 런처 배지 권한 | 라이브러리 기본(일반 권한, 런타임 요청 없음) | 허용 | 허용 |

검사 스크립트의 기대값은 `frontend/scripts/androidPermissionPolicy.mjs` 에 있다. `app.config.ts` 와 일부러 따로 두어 독립 검사가 되게 했다.

## 3. 검사 방법

```bash
cd frontend
# APK (aapt2 사용, ANDROID_HOME 또는 기본 SDK 경로에서 자동 탐색)
npm run check:android-permissions -- <app.apk> --track core
# AAB (bundletool 필요)
BUNDLETOOL_JAR=<bundletool.jar 경로> npm run check:android-permissions -- <app.aab> --track core
# 결과를 JSON 으로 남길 때
npm run check:android-permissions -- <app.aab> --track gps --json > permission-report.json
```

- 금지 권한이 있으면 종료 코드 1 → INF-004·CI(OPS-CICD-002) 릴리즈 점검 단계에 그대로 넣을 수 있다.
- 목적이 정해지지 않은 위험 권한이 새로 붙으면 경고한다(라이브러리 추가·업데이트로 몰래 붙는 경우).
- 기대값 단위 테스트: `npm run test:android-permissions`

## 4. 검사 결과

### 4-1. 기준선 (변경 전 개발 빌드, 2026-10-22)

`expo run:android` 디버그 APK, x86_64, versionName 1.0.1, targetSdk 36

- gps 기준: ✅ 통과 (위치·FGS 위치·카메라·마이크·사진·알림·활동 인식 포함, 포그라운드 서비스 유형 `location`)
- core 기준: ❌ 금지 권한 16건 — 변경 전에는 트랙과 상관없이 모든 권한이 들어 있었다

### 4-2. core 빌드 (변경 후, 2026-10-22)

`EXPO_PUBLIC_RELEASE_TRACK=core npx expo prebuild` + `gradlew assembleDebug`, x86_64 디버그 APK

- core 기준: ✅ 통과
  - 위험 권한 0개 (위치·FGS·카메라·마이크·사진·알림·활동 인식 모두 제거, 기준선 대비 금지 권한 16 → 0)
  - 남은 권한: INTERNET, ACCESS_NETWORK_STATE, ACCESS_WIFI_STATE, CHANGE_WIFI_MULTICAST_STATE, WAKE_LOCK, VIBRATE, USE_BIOMETRIC/USE_FINGERPRINT, READ_APP_BADGE, 런처 배지 권한, Play 설치 리퍼러 — 모두 일반 권한(런타임 요청 없음)
  - 포그라운드 서비스 유형: 없음 (`expo.modules.location.services.LocationTaskService` 선언을 `plugins/with-core-manifest-cleanup.js` 로 제거)
  - ⚠️ `SYSTEM_ALERT_WINDOW` 는 디버그 빌드(dev launcher) 전용 — 릴리즈 AAB 에서 다시 확인 필요
- 에뮬레이터 실행: 위 core APK 설치 후 로그인 상태로 지도 탭까지 정상 진입, 크래시 로그 없음
- gps 설정: `npx expo config` 로 확인 — 차단 권한은 기존과 같이 `ACCESS_BACKGROUND_LOCATION` 1개, 위치 FGS 켜짐, 정리 플러그인 미적용(기존과 동일)

## 5. SDK·Manifest 구성 요소 (데이터 보안 선언 참고)

merged manifest 에 들어 있는 주요 SDK 와 core 에서의 상태:

| SDK | 근거(manifest 구성 요소) | core | 데이터 보안 선언 참고 |
| --- | --- | --- | --- |
| Kakao SDK | `com.kakao.sdk.auth.*` | 사용(카카오 로그인) | 로그인 식별자 |
| Mapbox Maps / Common | `com.mapbox.common.location.LocationUpdatesReceiver` | 사용(지도). 위치 권한이 없어 기기 위치는 못 읽음 | Mapbox 텔레메트리(기기·사용 정보) 해당 여부 확인 필요 |
| Firebase Messaging / Installations | `FirebaseMessagingService`, `FirebaseInitProvider` | google-services 미포함 → 초기화 안 됨 | core 는 해당 없음 |
| expo-location TaskService | `LocationTaskService` (foregroundServiceType=location) | 서비스 선언은 남을 수 있으나 권한 제거로 실행 불가 | 제출 전 merged manifest 에서 다시 확인 |
| ML Kit 바코드 / 이미지 크롭 | `GmsBarcodeScanningDelegateActivity`, `CropImageActivity` | 카메라·사진 권한 없음 → 사용 안 함 | 해당 없음 |
| Google Play services | `GoogleApiActivity` | 라이브러리 기본 | — |

## 6. 남은 일

- 릴리즈(AAB) 산출물 검사: PLAY-CORE-002 / INF-004 빌드가 나오면 3절 명령으로 core·gps 각각 실행하고 결과를 이 문서와 지라에 남긴다.
- core 실기기에서 위치 권한 창·좌표 전송이 없는지 네트워크 확인(PLAY-CORE-002 인수 조건).
- Mapbox 텔레메트리·IP 기반 위치 처리 여부 확인 후 데이터 보안 선언(PM-014)에 반영.
- gps 의 ACTIVITY_RECOGNITION: FE-016 에서 출처를 확인했다(Mapbox 가 아니라 `expo-sensors` 매니페스트, manifest-merger 보고서). 앱은 Pedometer 를 쓰지 않으므로 gps 에서도 제거를 권장하고, 공용 파일 `app.config.ts` 변경이라 팀 확인 후 반영한다.

## 7. INF-009 분리 빌드 설정 소스 통합 (2026-10-28)

- 기존 승인 설정 `9dcf5d3` 중 테스트 프로필·검증·업로드 경계만 최신 develop에 선별 통합한다. `preview-gps`, `preview-gps-developer`, `preview-core`, `verify-core-aab`는 전용 채널·변형과 OTA 비활성 고정 runtime을 사용한다. 일반 preview/production의 기존 채널·fingerprint·서명은 바꾸지 않는다.
- 명시된 내부 EAS 프로필은 해당 APP_VARIANT·트랙·preview 환경과 일치해야 한다. production에 내부 변형이나 개발자 플래그가 섞이면 빌드를 거부한다. 개발자 메뉴는 독립 실행 `preview-gps-developer` APK에만 허용한다.
- GPS 릴리스도 SYSTEM_ALERT_WINDOW를 차단한다. 검사기는 core/GPS 모두 릴리스 오류로 처리하고 debug 산출물만 경고로 구분한다. 백그라운드 위치는 양 트랙에서 계속 금지한다. 위 4-2의 GPS 권한 설명은 당시 과거 결과이며 현재 릴리스 설정에는 오버레이 차단도 추가된다.
- 앱/공유 링크의 최신 단일 지점은 `appLinkOrigin.js`의 `https://ssabangpalbang.kr`다. REST/WS 샘플은 복구 서버 `k15f104.p.ssafy.io`를 사용한다. 다른 역할의 도메인을 하나로 하드코딩하지 않는다.
- `npm run test:build-config`는 실제 Expo config loader와 플러그인 평가 결과를 검사한다. 플러그인이 permissions를 다시 선언할 수 있으므로 core의 blockedPermissions 제거 선언을 확인하며, 실제 merged manifest·서비스 제거 완료를 증명하지는 않는다.
- 이번 변경으로 새 APK/AAB를 생성하지 않는다. 과거 AAB 38 검증은 과거 브랜치 증빙이며, 최신 소스 산출물·설치/업데이트·좌표 미전송·외부 서비스/Play 검증과 STT 보류는 원 업무에 남긴다. 상세 범위: `docs/requirements/INF-009.md`, 결과: `docs/review/INF-009_VERIFICATION.md`.
