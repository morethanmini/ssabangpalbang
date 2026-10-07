# Final APK drop folder

최종 원스토어 APK 파일 **한 개만** 이 폴더에 넣는다. APK는 `.gitignore`로 제외되며
README만 저장소에 남는다.

```powershell
.\prepare-onestore-apk.cmd
```

다른 위치의 파일을 직접 검증하려면 다음과 같이 실행한다.

```powershell
.\prepare-onestore-apk.cmd -ArtifactPath "C:\path\to\final.apk"
```

성공 시 `../binary/ssabangpalbang-v<version>-<versionCode>.apk`와
`../evidence/artifact_validation.md`가 생성된다. `READY_FOR_STORE_UPLOAD`는 APK 기술
검증 완료를 뜻하며 원스토어의 App Signing 결정, 상품 입력, 업로드, 심사 제출까지
자동 완료됐다는 뜻은 아니다.

입력 APK 요구사항은 `../../scripts/onestore-apk-release.config.json`이 기준이다.
