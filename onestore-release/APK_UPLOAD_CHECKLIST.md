# APK 업로드 검증표 — final candidate pending

## 자동 처리

1. 최종 APK 한 개를 `incoming/`에 넣는다.
2. 저장소 루트에서 `.\prepare-onestore-apk.cmd`를 실행한다.
3. `evidence/artifact_validation.md`가 `READY_FOR_STORE_UPLOAD`인지 확인한다.
4. `evidence/artifact_validation.md`에 적힌 **정확한 파일명**의 APK만 선택하고 SHA-256을
   자동 증빙과 다시 대조한다. `binary/`의 다른 과거 파일을 최신 파일로 추정하지 않는다.

자동 검사는 package, versionName/versionCode, minSdk/targetSdk, 파일 크기, debug 여부,
APK Signature Scheme, signer 수와 인증서 SHA-256을 확인한다. 하나라도 실패하면 기존
prepared artifact와 ready 증빙을 변경하지 않는다.

## 원스토어에서 사람이 확인할 Gate

- [ ] 신규 Android 상품의 바이너리 유형을 `APK`로 선택한다.
- [ ] App Signing 방식을 결정하고 자동 증빙의 인증서와 정책을 대조한다.
- [ ] 기존 상품이면 개발자센터 최대 versionCode보다 새 APK versionCode가 크다.
- [ ] EAS Build ID와 Git commit을 기록하고 테스트한 Release commit과 일치시킨다.
- [ ] 업로드 후 package/version/signature/지원 단말 자동 검사 결과가 일치한다.
- [ ] 카테고리·연령등급·데이터 안전성·연락처·이미지를 승인한다.
- [ ] 심사자 전용 필드에 앱 로그인 계정 정보를 입력한다.
- [ ] 제출 직전 새 설치 상태에서 기본 심사 계정 로그인을 다시 확인한다.
- [ ] 계정 소유자가 MFA 후 심사 제출과 판매개시 옵션을 최종 승인한다.

## 전환 주의

원스토어 공식 정책상 APK 상품은 추후 AAB로 전환할 수 있지만, AAB 상품은 APK로
되돌릴 수 없다. 이 체크리스트는 아직 상품을 APK 유형으로 등록한다는 전제다.

공식 기준: https://onestore-dev.gitbook.io/dev/docs/apps/android/binary
