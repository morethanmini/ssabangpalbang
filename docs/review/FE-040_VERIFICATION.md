# FE-040 통합 검증 — 2026-10-27

## 범위와 기준

신규 Task S15P31F104-241, 착수 시점 develop24ae80d(!88 포함) 기반, 최종 검증 기준 develop2f88159. 별도 브랜치 kickoff59cd85c 푸시 후 실제 In Progress를 확인했다. 이전 FE-026 미커밋 작업 트리는 수정/재기반화/초기화하지 않고 명시적 경로의 생성 패치로 이관했다. 원본 패치 SHA256: C17636C0E463FE21CF579BE01DD8AE2323F0A38CAF9485981923DB6822B5A99D.

API.md의 추가 문서와 package.json 테스트 명령 충돌은 양쪽을 보존했다. !88 공통 카드가 소비하는 photos/representativePhotoId를 제한 Pick에서 누락한 타입 오류를 실제 TypeScript RED로 확인하고 복원했다. 의존성/lockfile/마이그레이션 변경 없음. 현재 찜 파일은 origin/develop과 diff0이다.

## 자동 검증

| 검증 | 결과 |
| --- | --- |
| 통합 전 최신 트리 frontend npm test | 164건 통과 |
| listing 테스트 먼저 이관 | 없는 listing 모듈에 의해 5개 파일 RED 확인 |
| 최종 frontend npm test | 194건, 실패/제외0 |
| npm run typecheck | 통과 |
| 변경 프론트 TS/TSX/JS/MJS ESLint | 26파일 통과 |
| backend gradlew test | 3,406건, 실패/오류0, 조건부 제외37건 |
| backend postgresTest (PropertyListing/PartnerFeed/CampaignFeed/BmPhoto/ERD constraints/MemberWithdrawal) | 실제 임시 PostgreSQL 92건 통과, 실패/오류/제외0 |
| 실제 컴포넌트 esbuild 웹 번들 / git diff --check | 통과 |

추가 동작 검증: 공통 광고 선택기가 정확한 호가 문자열과 !88 대표 사진 데이터를 함께 보존한다. 실제 HTTP/QueryObserver 테스트가 같은 단지의 세션7→8 변경만으로 기존 요청 취소·새 응답 유지·이전 캐시 미사용을 확인한다. 두 테스트는 통합 상태에서 먼저 GREEN인 특성 고정이며 새로운 결함 수정의 RED로 세지 않는다.

자료 workspace tmp/fe040-{baseline-frontend,import-red,integration-typecheck-red,full-frontend,full-backend,postgres}.log에 원본 로그를 보존한다. Gradle 최초 sandbox 캐시 lock 접근 실패는 동일 명령을 승인 환경에서 재실행해 통과했고 제품 실패로 계산하지 않는다.

## 실제 컴포넌트 웹 검토

독립 localhost4332 harness가 현재 브랜치 소스를 사용한다. 데이터·auth/router/transport만 테스트용이며 실제 서비스/네이티브 지도 검증이 아니다. 원래 사용자 admin4327 화면과 원본 작업 트리는 건드리지 않았다.

- 390/320px: 단지 상세 → 매물 목록 → 매매/월세 상세, 뒤로 가기. 광고/호가, 금액·전용면적·층·입주·중개업소 유지. 확인일/매물 필터/단지 정보 버튼 없음.
- 320px 지도: 분양 마커·선택 카드·하단 목록만 존재, 매물·제휴 없음.
- 실제 WishlistScreen: 기존 장소/리포트·겹쳐/목록 UI 유지, 광고 진입점 없음. 파일 diff0 및 조회 gate 테스트와 함께 확인.
- 실제 ListingScreen: 예시411 ID도 통제된404에서 ‘현재 볼 수 없는 매물’로 표시. 샘플 상세가 반환되지 않음.
- DISABLED 섹션은 카드/안내 영역 없이 숨김. core 실제 route는 홈으로 Redirect되는 것을 통제된 router에서 확인.
- 320px 긴 제목·2^53 초과 문자열 금액·웹20px 큰 글자 줄바꿈 확인. Android fontScale 검증으로 표현하지 않는다.

캡처는 자료 workspace `tmp/fe040-ui-evidence/`의 list/detail-390.png, list/detail-320.png, map-presale-320.png, wishlist-390.png, route-404-320.png, long-detail-large-320.png에 보존한다.

## 남은 인수

정상 앱은 비노출 상태를 유지한다. 공개 소재·법정 표시/권리·개인정보 검수, 라이브 검색/게시/문의·과금, HTTPS 실계정·Android 기기·접근성/네이티브 지도·폰트 인수는 별도다. 미정 정책은 확정하지 않았다. FE-026·FE-036 전체 완료가 아니며 이 MR 병합 대상은 FE-040뿐이다. 운영 DB/서버 배포·Flyway 이력 수정은 하지 않았다.

## 최종 독립 리뷰·단일 수정 패스

fresh gpt-6-astra/high가24ae80d..afdb8cd 전체를 읽기 전용 검토. Critical0, Important2, Minor0. 독립 집중 테스트49건 통과. 리뷰어는 전체 백엔드/PG를 재실행하지 않았으며 위 작성자 실행 증거와 구분한다. Important2는 다음 실제 실패를 먼저 확인하고 한 번의 수정 패스로 해결했다.

1. 매물 투영에서 !88 사진/대표 ID/fallback 소실: 실제 `ContextualDetailAds → ListingSection → SponsoredCard`의 AST로 읽은 전달 표현식을 실행해 photos가 undefined인 RED 확인. 엄격한 매물 wire DTO를 확장하지 않고, 연결 ID·단지 검증된 공통 광고의 공개 미디어만 기존 카드에 전달. 대표 사진/이미지 fallback·다른 단지 미디어 차단 GREEN.
2. 찜 변경의 광고 캐시 invalidation 잔존: 실제 단지 화면의 onSuccess 표현식과 실제 QueryClient/HTTP observer로 isInvalidated=true RED 확인. 해당 호출만 제거. 찜 추가/해제 시 단지 상세 갱신, 매물 캐시 동일 객체·fresh 상태, 30초 이내 재연결에도 요청1회 GREEN.

테스트 헬퍼는 실제 TSX 표현식을 추출하고 구조가 달라지면 실패하며 별도 복제된 콜백을 시험하지 않는다. 테스트 함수의 최초 waitFor 인자 오류와 lint의 Buffer 미import는 제품 RED가 아니라 테스트 도구 오류로 수정했다. 최종 frontend194/타입/26파일 lint와 backend/PG 게이트 재통과. 수정 후 CUA 캡처 fixed-media-list-390.png에서 기존 카드 이미지도 확인했다. 새 갤러리/게시 기능 추가 없음.

범위 밖 판단과 비용의 전체 목록은 FE-040_EXECUTION_LOG.md의 Ruling 절에 보존한다. 추가 minor 유보 없음.

## MR 전달·최신 develop 재검증

Ready/Open MR !93: https://lab.ssafy.com/s15-final/S15P31F104/-/merge_requests/93 . 신규 Jira241만 완료 대상으로 하며 FE-026/FE-036은 In Progress 유지.

MR 작성 중 develop에 추가된12개 커밋을 일반 merge(a50eeb5)로 반영했다. 최종 기준2f88159; 스터디장 탈퇴·챗봇 근거 날짜·관리자 미매칭 목록 변경을 그대로 보존했고 API.md는 자동 통합, 충돌 없음. 변경 없는 upstream AI/관리자 웹 코드를 이번 Task의 신규 구현/검증 결과로 주장하지 않는다. 프론트194/타입/26파일 lint, 전체 Java3406(37조건부 제외), PostgreSQL92(탈퇴5건 포함)에서 실패/오류0으로 최종 게이트 exit0 확인.

최초 최신 통합 게이트는 PowerShell5.1의 NativeCommandError 처리 때문에 javac 경고를 실패로 오인했다. 실제 최신 XML은3406/0failure/error였고, wrapper를 실제 native 종료 코드로 판정하게 보완한 재실행에서 Gradle BUILD SUCCESSFUL와 전체 게이트 exit0을 확인했다. 경고를 숨기거나 제품 테스트를 제외하지 않았다. 원본 작업 트리/운영 서버/DB/Flyway 이력은 변경하지 않았다.
