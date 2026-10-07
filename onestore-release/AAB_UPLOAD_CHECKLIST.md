# AAB 업로드 검증표 — v1.0.1

> **HISTORICAL — 현재 업로드 금지.** 이후 기능 변경을 포함한 최종 산출물이 아니며,
> 현재 릴리즈는 `APK_UPLOAD_CHECKLIST.md`의 최종 APK 입력을 기다린다.

확인된 최종 값은 `RELEASE_MANIFEST.md`와 일치해야 한다. AAB 파일은 gitignore된
`onestore-release/binary/`에 있으며 저장소에 커밋하지 않는다.

## 빌드 결과

| 항목 | 값 | 상태 |
|---|---|---|
| 앱 이름 | 싸방팔방 | VERIFIED |
| applicationId | `com.ssafy.ssabangpalbang` | VERIFIED |
| versionName | `1.0.1` | VERIFIED |
| versionCode | `18` | VERIFIED |
| Git Commit | `265e6d9379fe56776f8090ae5e8c7b59288fd163` | VERIFIED |
| EAS project | `@p6ix-ssafy/ssabangpalbang` | VERIFIED |
| EAS Build ID | `326dda2a-0a0f-436b-8ccd-e6e18b37bb8c` | VERIFIED |
| EAS profile | `production` / Android `app-bundle` | VERIFIED |
| runtimeVersion | `3c242c76914b924879222a9a4d84398bce56d36e` | VERIFIED |
| EAS CLI / Node | `eas-cli 21.5.0` / Node `v24.18.0` | VERIFIED |
| AAB 파일명 | `ssabangpalbang-v1.0.1-18.aab` | VERIFIED |
| 파일 크기 | `204,063,820` bytes | VERIFIED |
| SHA-256 | `940EF809EDE9277CD97745CEFE01DF1C85A733C1A722E0D0A2B44D8B57DDDC81` | VERIFIED |
| 서명 검증 | `jarsigner -verify` exit 0 | VERIFIED |
| 서명 인증서 SHA-256 | `DD:25:9F:BD:1B:DB:A0:BE:F8:1A:24:CF:0A:5D:17:6E:1E:E1:2F:00:23:84:41:CE:DF:0A:A1:A0:A7:0A:DF:77` | VERIFIED |
| Preview APK 인증서와 일치 | Yes | VERIFIED |

## 당시 미실행 확인 항목 — 기록 전용, 현재 실행 금지

아래 값은 v1.0.1 AAB 계획 당시 남겨둔 기록이다. 현재는 이 AAB를 업로드하거나 아래
절차를 실행하지 않는다. 최종 APK에는 `APK_UPLOAD_CHECKLIST.md`를 사용한다.

- [ ] 기존 등록 버전의 최대 versionCode가 `18`보다 작다.
- [ ] 신규 상품이면 package `com.ssafy.ssabangpalbang`이 의도한 값인지 재확인한다.
- [ ] 기존 상품이면 ONE store App Signing 또는 업로드 인증서 정책과 위 fingerprint가 맞다.
- [ ] 업로드 화면에서 versionName `1.0.1`, versionCode `18`로 파싱된다.
- [ ] 지원 Android 버전·기기·ABI 경고가 예상 범위다.
- [ ] AAB 업로드 후 자동 보안·권한 검사에 blocker가 없다.

## 과거 업로드 계획 — 실행 금지

1. 원스토어 개발자센터에서 기존 최대 versionCode와 App Signing 정책을 확인한다.
2. 로컬 AAB의 SHA-256을 다시 계산해 이 문서와 비교한다.
3. `ssabangpalbang-v1.0.1-18.aab` 업로드를 계획했으나, 현재는 실행하지 않는다.
4. 개발자센터가 표시한 package, versionName, versionCode를 위 값과 대조한다.
5. 자동 검사 결과와 경고 화면을 캡처한다.
6. 상품 정보·등급·개인정보·심사 계정 입력이 모두 끝난 뒤에만 심사를 요청한다.

## 빌드 이력 주의

Build `86def499-2681-48ef-a7a7-c05701fca505`는 expo-updates fingerprint 불일치로
실패했고 versionCode 17을 소비했다. 업로드 대상이 아니다. 성공 Build ID와
versionCode 18을 반드시 사용한다.

## 남은 수동 소유 항목

| 항목 | Owner | 상태 |
|---|---|---|
| 기존 최대 versionCode | ONE store 계정 소유자 | BLOCKED |
| ONE store App Signing 정책 | ONE store 계정 소유자 / Release 담당자 | BLOCKED |
| AAB 업로드와 자동 검사 확인 | ONE store 계정 소유자 | NOT RUN |
| 상품 제출 | ONE store 계정 소유자 | NOT RUN |
