# 원스토어 이미지 인계 목록

원본 이미지는 Git에 넣지 않는다. 검증된 파일은 승인된 공유 저장소에 보관하고 이
문서에는 파일명, checksum과 안전한 위치 참조만 기록한다.

## 공식 등록 규격

| 종류 | 필요 수량 | 형식·규격 | 현재 상태 |
|---|---:|---|---|
| 앱 아이콘 | 1 | JPG/PNG, 512×512 | 후보 `frontend/assets/branding/icon.png`; 규격 검사 NOT RUN |
| 대표 이미지 | 1 | JPG/PNG, 1024×578 | BLOCKED — 파일 미전달 |
| 스크린샷 | 2~8 | JPG/PNG, 파일당 1MB 이하, 각 변 1,300px 이하 | BLOCKED — 파일 미전달 |

권장 스크린샷 크기는 세로 720×1280 또는 가로 1280×720이다. 한 상품 안에서는
방향과 화면 크기를 통일한다.

## 권장 제출 화면

1. `01_home.png` — 홈과 아파트 탐색
2. `02_apartment_map.png` — 지도와 아파트 정보
3. `03_study.png` — 스터디 상세와 일정
4. `04_field_visit.png` — GPS 임장 화면
5. `05_checklist.png` — 맞춤 체크리스트
6. `06_field_record.png` — 텍스트·사진·음성 기록
7. `07_chat.png` — 스터디 채팅
8. `08_ai_report.png` — AI 리포트와 근거

위 이름은 제안일 뿐 실제 등록 파일명이 아니다. 승인 파일마다 아래 표를 채운다.

| 종류/순서 | 실제 파일명 | 해상도/용량 | SHA-256 | 승인된 안전 저장소 참조 | 검토자/시각 | 상태 |
|---|---|---|---|---|---|---|
| 아이콘 | NOT VERIFIED | NOT VERIFIED | NOT VERIFIED | NOT VERIFIED | NOT VERIFIED | NOT RUN |
| 대표 이미지 | NOT VERIFIED | NOT VERIFIED | NOT VERIFIED | NOT VERIFIED | NOT VERIFIED | BLOCKED |
| 스크린샷 1 | NOT VERIFIED | NOT VERIFIED | NOT VERIFIED | NOT VERIFIED | NOT VERIFIED | BLOCKED |
| 스크린샷 2 | NOT VERIFIED | NOT VERIFIED | NOT VERIFIED | NOT VERIFIED | NOT VERIFIED | BLOCKED |

필요하면 스크린샷 행을 최대 8개까지 추가한다. 콘텐츠 담당자가 파일을 제공하고,
Release 테스트 담당자가 실제 v1.0.1 UI·민감정보·규격을 확인한 뒤 상태를 갱신한다.
`evidence/screenshots/`의 로컬 PNG 3장은 기능 검증 증빙이며, 원스토어 등록 규격에 맞춰
편집·승인된 상품 스크린샷은 아니다.

## 인계 전 확인

- [ ] 실제 v1.0.1 Release UI와 일치한다.
- [ ] 개인정보·실제 이메일·전화번호·좌표·토큰이 보이지 않는다.
- [ ] Debug 메뉴, 개발 서버 주소, 로딩·오류 화면이 없다.
- [ ] 원스토어 규격과 파일 크기를 검사했다.
- [ ] 파일별 SHA-256과 안전한 보관 위치를 기록했다.

출처: ONE store Developer Center `Android App Mgmt. > App Info`
https://onestore-dev.gitbook.io/dev/cht/docs/apps/android/app-info
