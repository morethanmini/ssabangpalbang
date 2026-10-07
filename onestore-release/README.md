# ONE store release handoff — final APK pending

이 디렉터리는 S15P11A701-386/387의 릴리즈와 원스토어 인계 패키지다.

- Release commit: `265e6d9379fe56776f8090ae5e8c7b59288fd163`
- Historical preview APK: v1.0.1 / versionCode 14 / authenticated review flow PASS
- Historical production AAB: v1.0.1 / versionCode 18 / 검증 완료, 현재 업로드 금지
- Current candidate: final APK 입력 대기
- Review accounts/data: prepared and verified, password delivery remains human-owned
- Store registration/submission: not started; seller account owner action required

최종 APK를 `incoming/`에 넣고 `.\prepare-onestore-apk.cmd`를 실행한다. 자동 추출된
최종 APK 식별자·해시는 `evidence/artifact_validation.md`, 사람 Gate와 전체 인계 상태는
`RELEASE_MANIFEST.md`, 업로드 절차는 `APK_UPLOAD_CHECKLIST.md`, 심사 동선은 `review/`을
기준으로 한다.

## Directory

```text
onestore-release/
├─ incoming/README.md
├─ binary/README.md
├─ images/README.md
├─ texts/01_app_title.md ... 09_terms_url.md
├─ review/review_account_guide.md
├─ review/review_instructions.md
├─ evidence/*.md
├─ AAB_UPLOAD_CHECKLIST.md
├─ APK_UPLOAD_CHECKLIST.md
├─ PRODUCT_REGISTRATION.md
└─ RELEASE_MANIFEST.md
```

실제 AAB와 UI 증빙 PNG는 로컬에 존재하지만 `.gitignore` 정책으로 저장소에 커밋되지
않는다. keystore, 개인키, `google-services.json`, 환경파일, API key/token, 심사용 계정
비밀번호와 원본 운영 로그도 Git/Jira에 기록하지 않는다.

## Handoff order

1. 최종 APK 한 개만 `incoming/`에 넣고 준비 명령이 `READY_FOR_STORE_UPLOAD`인지 확인한다.
2. ONE store 계정 소유자가 기존 최대 versionCode와 App Signing 정책을 확인한다.
3. 상품 정보·카테고리·등급·데이터 안전성·연락처·이미지를 확정한다.
4. 심사자 전용 입력란에 기본 심사 계정 ID와 비밀번호를 입력한다.
5. APK 업로드 후 표시되는 package/version/signature를 자동 증빙과 비교한다.
6. 모든 blocker가 해소된 경우에만 상품 심사를 요청한다.

## Status meanings

- `VERIFIED`: 실제 source/artifact/API/앱 동작에서 확인
- `VERIFIED IN JIRA`: Jira Release 기록에서 확인
- `PARTIAL READY`: 핵심 준비는 됐지만 사람의 결정이나 미실행 항목이 남음
- `NOT RUN`: 아직 실행하지 않음
- `BLOCKED`: 계정 소유자·정책·외부 입력이 필요함
