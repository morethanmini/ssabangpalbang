# Release binary local handoff

이 디렉터리의 실제 바이너리는 `.gitignore`로 저장소에서 제외한다. keystore와 개인키는
여기에 두지 않는다.

## Current candidate

- Final APK status: `../evidence/artifact_validation.md`의 generated status 참조
- Drop/prepare: `../incoming/`에 APK 한 개를 넣고 `.\prepare-onestore-apk.cmd` 실행
- Ready evidence: `../evidence/artifact_validation.md`
- Upload selection: 증빙에 기록된 정확한 prepared filename만 사용하며 폴더의 최신 파일을 추정하지 않음

## Historical production AAB — do not upload as the final build

| Item | Value |
|---|---|
| File | `ssabangpalbang-v1.0.1-18.aab` |
| EAS Build ID | `326dda2a-0a0f-436b-8ccd-e6e18b37bb8c` |
| Release commit | `265e6d9379fe56776f8090ae5e8c7b59288fd163` |
| version / versionCode | `1.0.1` / `18` |
| Size | `204,063,820` bytes |
| SHA-256 | `940EF809EDE9277CD97745CEFE01DF1C85A733C1A722E0D0A2B44D8B57DDDC81` |
| Signature | `jarsigner -verify` PASS |
| Certificate SHA-256 | `DD:25:9F:BD:1B:DB:A0:BE:F8:1A:24:CF:0A:5D:17:6E:1E:E1:2F:00:23:84:41:CE:DF:0A:A1:A0:A7:0A:DF:77` |

이 AAB는 빌드·검증 당시의 historical evidence다. 이후 기능 변경을 포함하지 않으므로
현재 업로드 대상이 아니다. 최종 APK는 `../APK_UPLOAD_CHECKLIST.md`를 따른다.
