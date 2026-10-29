# FE-022 검증 기록 — 2026-10-29

## 기준·착수

- Jira S15P31F104-178, 기존 담당 jaemyungp47/3SP. 시작 push 후 실제 In Progress와 활성 S02 자동 이동 확인.
- develop5423209 → 시작53eed76 → MR !131 선행 코드 f7b8435를 새 작업 브랜치에만 병합한 ff45662. !131 실제 병합이나 FE-021 Done 전환은 하지 않음.
- 브랜치 `codex/S15P31F104-178-presale-detail-live`. 이번 요청은 다음 구현 진행이며 완료 코드 push/MR/운영 배포는 별도 요청 범위를 따름.

## 구현

- 공개 성공 상세 allow-list, 정확한 차단404와 오류 구분, 동일 캠페인·서울·승인/업체/기간·사진 manifest 검증. 정밀 금액/기준일/출처는 기존 표시 모델 재사용.
- 실제 HTTP QueryObserver의 성공→404/503, ID·세션 변경 취소, 늦은 응답 격리. LIVE20초 재조회, 요청 시작 기준30초 신선도, 복귀 때 새 활성 회차 조회.
- 기존 Scene·갤러리에 선택 적용 image source. 현재 앱 API의 정확한 캠페인 photo content 경로만 인증 전달. 토큰은 DTO/query key/지속 저장/로그에 없음.
- 공식 안내 확인에서 최신 서버 상세 재조회 후 동일 URL/캠페인·기간·현재 세션/활성 화면을 다시 확인. 중지/URL 변경/실패/이탈에는 외부 opener 0회.
- 직접 ID 진입의 로그인 후 한 번 복귀. 잘못된 ID/외부 경로/모호한 광고 ID 배열 거부, 기존 리포트 흐름 유지.

## TDD·자동 회귀 증거

- 성공 상세 함수 없음 RED → 공개 DTO/오염/사진 manifest/취소/신선도 회귀 GREEN.
- 새 Query 모듈 없음 RED → 실제 로컬 HTTP QueryObserver 성공·실패·취소 회귀 GREEN.
- 실제 Image source가 URI만 보내 인증 source를 누락하는 회귀 RED → 인라인/전체화면 전달 GREEN. 기본 URI 갤러리 회귀도 유지.
- 실제 ID route에 LIVE Scene 없음 RED → 같은 item/사진 source/공식 검증 callback wiring GREEN.
- React 이탈 처리 전 background에서도 guard가 true인 재현 RED → AppState/focus ref 기반 공식 링크 guard GREEN.
- 직접 진입 복귀 함수 없음 RED → 같은 광고/정수 ID/한 번 소비 및 기존 리포트 복귀 GREEN.
- 프론트 전체 `npm test`: **290/290 pass,0fail/skip**. TypeScript 및 변경 TS/TSX ESLint exit0. 로그 `tmp/fe022-final-frontend.log`, `fe022-final-type.log`, `fe022-final-lint.log`(자료 workspace의 tmp).
- PostgreSQL `BmCampaignPublicationPostgresTest` 강제 재실행: **20/20 pass,0fail/error/skip**, Gradle BUILD SUCCESSFUL,3분14초. 승인 목록/상세·현재 사진·중지·재검수·스토리지 읽기 중 철회·변조 bytes·앱 JWT 경계. 운영 DB가 아닌 Testcontainers.
- Android/Hermes export exit0. 현재 FE-022 트리를 EAS preview 공개 환경의 메모리 주입으로 번들링했으며 Android entry HBC7.1MB/metadata 생성 확인. 로그 `tmp/fe022-android-export.log`. APK 설치/네이티브 인수와는 구분한다. 경고는 기존 NO_COLOR/FORCE_COLOR 동시 설정이며 번들 생성은 성공했다.

## 구현 판단

- !131 선행 코드를 새 브랜치에만 보존: 사용자 병합 전제를 수용하되 develop 변경/임의 병합 금지. !131이 미병합이면 이후 MR에 선행 의존성을 명시해야 하며 그 전에는 중복 diff가 보일 수 있음.
- 복귀 회차별 React useId query key: 빠른 화면 복귀 때 옛 캐시 프레임을 막음. 복귀 시 네트워크 요청이 새로 발생하는 비용.
- 공통 갤러리 기본 동작은 유지하고 인증 source만 opt-in: 기존 분양 등록 사진 연결을 위한 최소 변경. 다른 갤러리로 인증 동작을 기본 확장하지 않음.
- Git Bash 기록/loopback 테스트는 sandbox 제약을 확인하고 승인된 실행 환경에서 수행. 운영 설정/자격증명 변경은 없음.

## 남은 인수·변경하지 않은 범위

최신 FE-022 Android APK와 승인된 LIVE 서버/로그인 세션으로 사진 인증·화면 복귀/중지·공식 안내를 직접 인수한 것은 아니다. 이전 versionCode42 APK는 FE-021/FE-044 코드이므로 이번 FE-022 통과 증거로 사용하지 않는다. 사용자 Esc로 중단된 이전 UI 검증도 완료로 세지 않는다.

운영 gate 기본false·실광고/실데이터·배포·DB/Flyway/ERD·신규 의존성 변경 없음. 가격/숨김 기간/이의제기 미정 유지. 상담·전화·성과/청구는 별도 업무. 아직 Story Done으로 처리하지 않음.

최종 독립 리뷰는 작업 단위 검증 후 진행하며, 결과와 필수 수정 재현 테스트를 이 기록에 추가한다.
