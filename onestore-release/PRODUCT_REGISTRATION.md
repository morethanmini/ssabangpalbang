# 원스토어 상품 등록 입력표 — final APK pending

이 문서는 [S15P11A701-387](https://ssafy.atlassian.net/browse/S15P11A701-387)의
입력 준비표다. 소스/요구사항 근거만 확인된 값과 실제 Release·개발자센터에서 검증된
값을 구분한다. 필수 항목에 `NOT RUN`, `NOT VERIFIED`, `BLOCKED`가 남아 있으면 제출하지
않는다. Release 식별자와 최종 Gate의 단일 기준은 `RELEASE_MANIFEST.md`다.

## 상품 기본값

| 입력 항목 | 준비값 | 근거/다음 확인 | 상태 |
|---|---|---|---|
| 앱 제목 | 싸방팔방 | `frontend/app.config.ts` | SOURCE VERIFIED |
| 기본 언어 | 한국어 | Jira의 대한민국 단일 배포 요구사항 | SOURCE VERIFIED |
| 카테고리 | 미확정 | 계정 소유자가 개발자센터의 실제 비게임 카테고리 중 선택 | BLOCKED |
| 가격 | 무료 | Jira S15P11A701-387 | SOURCE VERIFIED |
| 배포 국가/지역 | 대한민국 | Jira S15P11A701-387 | SOURCE VERIFIED |
| Android package | `com.ssafy.ssabangpalbang` | `frontend/app.config.ts` | SOURCE VERIFIED |
| 바이너리 유형 | APK | 사용자 요청; 개발자센터 상품 생성 시 확정 | PREPARED |
| Version name | 최종 APK에서 자동 추출 | `evidence/artifact_validation.md` | SEE GENERATED EVIDENCE |
| Upload versionCode | 18보다 큰 최종 APK 값 | 기존 최대값과 개발자센터에서 비교 | SEE GENERATED EVIDENCE |
| 짧은 설명 | `texts/02_short_description.md` | Release 기능·UI와 대조 필요 | NOT VERIFIED |
| 상세 설명 | `texts/03_full_description.md` | Release 기능·UI와 대조 필요 | NOT VERIFIED |
| 키워드 | `texts/04_keywords.md` | 개발자센터 중복·금칙어 검사 필요 | NOT VERIFIED |
| 최초 출시 문구 | `texts/05_release_notes.md` | Release 테스트 결과 반영 필요 | NOT VERIFIED |
| 권한 설명 | `texts/06_permission_descriptions.md` | 허용·거부·영구거부 복구 동작 확인 필요 | NOT VERIFIED |
| 개인정보 처리방침 | `texts/08_privacy_policy_url.md` | 2026-08-07 비로그인 HTTPS 200, 로그인 유도 없음 | VERIFIED |
| 이용약관 | `texts/09_terms_url.md` | 2026-08-07 비로그인 HTTPS 200, 로그인 유도 없음 | VERIFIED |
| 고객지원 정보 | `texts/07_developer_contact.md` | 계정 소유자의 공개 정보 필요 | BLOCKED |

## 공통 정보에서 결정할 항목

| 항목 | 준비 근거/다음 확인 | Owner | 상태 |
|---|---|---|---|
| 수집·공유 정보 및 보유기간 | 이메일·닉네임·근사/정밀 위치·사진·음성·알림 토큰·텍스트 메모·채팅·AI 입력/출력의 수집, 공유, 보유기간과 삭제 절차를 앱 및 정책 문서와 대조 | 개인정보/백엔드 담당자, 계정 소유자 | BLOCKED |
| 제3자 지식재산권 사용 여부 | 지도·폰트·이미지·외부 API 라이선스와 권리 증빙 확인 | 콘텐츠/계정 소유자 | BLOCKED |
| 연령 등급 | 커뮤니티·사용자 생성 콘텐츠를 포함해 개발자센터 질문표로 확정 | ONE store 계정 소유자 | BLOCKED |
| 외부 결제 | 현재 소스 근거 없음; Release 앱과 개발자센터 답변에서 재확인 | Release 담당자 | NOT VERIFIED |
| 확률형 아이템 | 현재 소스 근거 없음; Release 앱과 개발자센터 답변에서 재확인 | Release 담당자 | NOT VERIFIED |
| ONE store App Signing | 기존 출시 키·계정 정책과 배포 인증서 fingerprint 확인 | Release 담당자, 계정 소유자 | BLOCKED |

## 그래픽·바이너리

| 항목 | 참조/다음 확인 | Owner | 상태 |
|---|---|---|---|
| 앱 아이콘 | `images/README.md`; 후보 파일의 규격·checksum 확인 | 콘텐츠 담당자 | NOT RUN |
| 대표 이미지 | 규격 파일과 안전 저장소 참조 제공 | 콘텐츠 담당자 | BLOCKED |
| 스크린샷 2~8개 | 검증된 Release 화면과 안전 저장소 참조 제공 | 콘텐츠 담당자 | BLOCKED |
| Final APK | `APK_UPLOAD_CHECKLIST.md`, `evidence/artifact_validation.md` | Release 담당자 | SEE GENERATED EVIDENCE |
| 심사용 계정 | 세 전용 계정과 준비 데이터; `review/review_account_guide.md` | 계정 소유자 | PARTIAL READY |
| 검증 참고사항 | 로그인·스터디·역삼경남 리포트 APK E2E 완료 | Release 테스트 담당자 | PARTIAL VERIFIED |

## 수동 개입 항목과 다음 행동

| 항목 | Owner | Next action | Decision/reference | 상태 |
|---|---|---|---|---|
| 카테고리·연령·데이터 안전성 | ONE store 계정 소유자 | 개발자센터에서 답변 확정 | S15P11A701-387 등록 전 | BLOCKED |
| 고객지원 정보 | ONE store 계정 소유자 | 공개 이메일·전화번호·웹사이트 제공 | `texts/07_developer_contact.md` | BLOCKED |
| 이미지 세트 | 콘텐츠 담당자 | 규격 파일과 사용 승인 제공 | `images/README.md` | BLOCKED |
| 심사용 계정 | 계정 소유자 | 비밀번호 전용 입력란·만료일·복구 담당자 확정 | `review/review_account_guide.md` | PARTIAL READY |
| Geofence 심사 동선 | 백엔드/심사 계정 담당자 | 보안을 우회하지 않는 승인된 위치·데이터 또는 심사 설명 확정 | 심사 인계 전 | BLOCKED |
| 개인정보·약관 공개 접근 | Release 담당자 | 두 URL 비로그인 HTTP 200 확인; 제출 직전 재확인 | 제출 전 | VERIFIED |
| 최종 제출 승인 | ONE store 계정 소유자 | 모든 Gate와 Manifest를 검토하고 역할·시각·참조 기록 | 제출 직전 | BLOCKED |

## 등록 직전 Gate

- [ ] 필수 항목에서 `NOT RUN`, `NOT VERIFIED`, `BLOCKED`가 모두 제거됐다.
- [ ] 모든 수동 개입 항목에 소유자, 결정값, 참조와 승인 시각이 기록됐다.
- [ ] 텍스트가 테스트된 Release 기능·UI와 일치한다.
- [ ] 개인정보 처리방침과 이용약관이 로그인 없이 공개 접근된다.
- [ ] 데이터 안전성 답변이 텍스트 메모·채팅·AI 입출력과 보유기간까지 포함한다.
- [ ] 이미지 규격과 민감정보 검사를 통과했다.
- [ ] built versionCode가 ONE store 기존 최대 versionCode보다 크다.
- [ ] 최종 APK identity와 `evidence/artifact_validation.md`가 일치한다.
- [ ] 심사용 계정과 2인 채팅 상대를 승인된 비밀 채널로 전달했다.
- [ ] Jenkins·EC2·Health와 Release 테스트가 통과했다.
- [ ] 제출 승인자/역할/시각/참조를 `RELEASE_MANIFEST.md`에 기록했다.

공식 참고:

- App Info: https://onestore-dev.gitbook.io/dev/cht/docs/apps/android/app-info
- Main Information: https://onestore-dev.gitbook.io/dev/cht/docs/apps/common-info/main-info
- Review Guidelines: https://onestore-dev.gitbook.io/dev/docs/review/one-store-review-guideline
