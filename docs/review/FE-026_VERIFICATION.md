# FE-026 제한 구현 검증 (2026-10-26)

## 최신 통합 근거 (2026-10-27)

아래 기록은 이전 작업 트리의 실행 이력이다. 현재 전달 단위는 별도 Task FE-040(S15P31F104-241)이며 최신 검증은 `FE-040_VERIFICATION.md`를 참조한다. FE-026은 5SP·S02·In Progress, FE-036도 In Progress를 유지한다. 과거 S03/지도·찜 매물/필터/확인일/단지 이동 버튼 설명은 최신 사양이 아니다.

## 2026-10-27 단지 정보 버튼 제거 (현재)

사용자 요청대로 매물 목록 카드 아래의 '단지 정보' 버튼과 footer, 매물 상세 하단의 '단지 정보 보기' 버튼을 제거했다. 관련 props/콜백/스타일과 광고 source의 전용 단지 이동 콜백도 정리했다. 단지명·가격·전용면적·층·입주·중개업소·광고/호가 안내, 카드의 매물 상세 진입 및 뒤로 가기는 유지한다. 일반 지도/찜에서 기존 단지 상세로 이동하는 기능과 실제 단지 정보 자체는 바꾸지 않았다.

실제 컴포넌트 CUA 회귀: 목록 버튼3개·상세 버튼1개가 없어야 한다는 단언을 먼저 실패 확인(RED2) → 수정 후 모두0(GREEN). 매물 카드3개와 상세 진입·뒤로 가기·전용면적 유지 및 앞서 제거한 확인일/필터가 계속0임을 확인했다. 자료 workspace tmp/fe026-remove-apartment-links/{red,green}.json, after-list.jpg, after-detail.jpg에 보존. 최종 전체 frontend169/169,0failure, TypeScript0, 브랜치 변경 코드25파일 ESLint0, 웹 번들 및 diff-check 통과. 실제 찜 파일은 기준 develop과 diff0을 유지한다. 서버·DB/Flyway·ERD·SP/스프린트·담당자·Jira 상태 변경 및 커밋/푸시/MR/배포 없음.

아래 과거 단지 이동 버튼/여백과 그 화면 캡처는 현재 UI 사양이 아니다.

## 2026-10-27 확인일·매물 필터 UI 제거 (앞선 변경 기록)

사용자 요청대로 목록/상세의 확인일과 매물 거래유형·가격·면적 필터 UI·상태를 제거했다. 가격/전용면적/층/입주/중개업소/광고·호가 안내/단지 이동·숨김·신고는 유지한다. 이사/인테리어 업체 분류는 별개로 유지한다. 내부 confirmedOn 및 서버·전송 필터 입력 검증은 변경하지 않았으며 현재 화면은 빈 필터만 사용한다. 사용되지 않는 ListingFilters.tsx는 제거했고 git 이력으로 복구 가능하다.

실제 앱 컴포넌트를 실행한 CUA 웹 회귀: 목록 확인일1건·필터 버튼5개·상세 확인일1건이 없어야 한다는 단언을 먼저 실패 확인(RED3) → 수정 후 모두0(GREEN), 매매/전세/월세3개 카드와 상세 전용면적 유지 확인. UI RED/GREEN 결과와 수정 후 목록/상세 캡처는 자료 workspace tmp/fe026-simple-listing-ui/{red,green}.json 및 after-list.jpg/after-detail.jpg에 보존한다. 전체 frontend169/169,0failure, TypeScript0, 변경 코드25파일 ESLint0, 웹 예시 재빌드 통과. 서버·DB·Flyway·ERD·SP/스프린트·담당자·Jira 상태 변경 없음. 커밋/푸시/MR/배포 미수행.

이전 절의 필터 UI·확인일 표시·필터별 사용자 조작/사진은 과거 실행 이력이다. 아래 데이터 정밀도/서버 필터 계약 검증은 유지되지만 현재 매물 화면에는 해당 제어가 없다.

## 2026-10-27 찜 광고 제외 (현재 최종 정책)

사용자 확정: 지도/지도 하단 목록은 분양(PRESALE)만, 매물·이사/인테리어 제휴는 단지 상세(DETAIL)에만 둔다. 찜에는 광고·광고 진입점·광고 조회를 넣지 않는다. 실제 wishlist의 매물 status hook·광고 캐시 무효화를 제거하고 기존 장소/리포트·겹쳐/목록·검색/정렬·찜 해제·단지 이동 코드를 복원했다. `git diff --exit-code a5a4fa119debbd55edf7e3e33582cbe872b30b4f -- frontend/app/(app)/(tabs)/wishlist.tsx` 결과0: 이번 FE-026 전 develop과 파일 내용이 동일하다.

조회 gate, 카드 모델, 섹션 상태 모두 DETAIL만 허용한다. 잘못된 매물 데이터나 LOADING/ERROR가 주입돼도 지도/목록/찜에는 광고 카드·필터·빈 결과·로딩 안내를 만들지 않는다. 광고 전용 찜 미리보기/탭과 로컬 찜 집합·개수 gate도 제거했다. MAP/LIST/FAVORITES 서버·전송 정규화 계약은 기존 DISABLED 호환용으로만 보존하며 현재 화면에서 호출하지 않는다. 단지 상세의 매물 조회는 찜 여부와 무관하게 유지한다.

TDD: 실제 HTTP/QueryObserver의 찜 요청, non-DETAIL 카드, non-DETAIL 빈 영역 표시가 먼저 실패(3건 RED) → 관련16/16 GREEN. 최종 전체 frontend169/169,0failure/skip, TypeScript0, 브랜치 전체 변경 프론트 코드26파일 ESLint0, diff-check0. 예시 웹 번들도 재빌드 통과. 로그는 자료 workspace tmp/fe026-detail-only/{red,green,full-tests,typecheck,lint}.log에 보존한다. 백엔드 수정/재검증·운영 DB·Flyway·ERD·담당자/SP/스프린트·Jira 상태 변경 없음.

브라우저 재확인 시 CUA 연결이 `transport closed`/표면 조회 시간 초과로 종료되어 이번 변경 후 인터랙션 검증은 새로 완료하지 못했다. 직전 실제 WishlistScreen을 예시 데이터로 실행해 장소 겹쳐/목록·리포트 탭을 캡처했으며 artifacts/fe026/actual-wishlist/에 보존했다. 현재 찜 파일이 develop 원본과 동일하다는 것은 위 diff로 별도 확인했다. 이를 새 브라우저/Android 실기기 종단 검증으로 표현하지 않는다.

아래 과거 지도/찜 매물·찜 무효화/마지막 해제·사진/선행 리뷰 기록은 정책 변경 전 실행 이력이지 현재 노출 사양이 아니다. 초기 리뷰 minor2 중 찜 광고 race 보강은 표시/요청 경로 제거로 범위 밖이 됐지만, 같은 단지의 세션/필터 지연 응답 조합을 개별 검증하지 않은 증거 한계는 유지한다. 실제 공개/기기 인수·정책 확정과 완료 코드 commit/push/MR/배포/Done은 수행하지 않았다.

현재 미커밋 정책 정정 범위를 fresh gpt-6-astra/high가 독립 읽기 전용 검토: Critical0/Important0, 순수 광고·모델·섹션27/27 재실행 통과, diff-check0. 과거 제목의 '현재 정책' 혼동은 아래 제목을 과거 기록으로 바꿔 해소했다. reviewer의 HTTP 독립 실행은 로컬 loopback EACCES로 확인 불가였고 main 승인 환경의 실제 HTTP/전체 테스트 통과와 구분한다. 변경 없는 서버/마이그레이션·공개/문의/과금·브라우저/실기기 및 기존 지연 응답 조합 인수는 위에 명시한 범위/증거 한계를 유지한다.

## 2026-10-27 지도 분양 전용 정정 (찜 제외 확정 전 과거 기록)

사용자 확정에 따라 지도 마커·선택 광고 카드·지도 하단 목록에서 매물/제휴를 제거하고 분양(PRESALE)만 허용한다. 지도 화면의 매물 status hook을 제거했으며 공용 조회 gate도 MAP/LIST를 차단한다. 잘못된 placements 또는 분양 숨김 후에도 다른 유형으로 대체하지 않는다. 단지 상세/찜 매물과 필터/상세 이동은 유지한다. 서버·Flyway·SP·스프린트·담당자 변경 없음.

TDD: 광고 후보에 LISTING/SERVICE가 먼저 있으면 선택되던 결과와 MAP observer가 fetching이 되던 결과를 실제 테스트로 먼저 재현(2건 RED) → 수정 후 관련21건 GREEN. 전체 frontend169/169, typecheck/변경 파일 ESLint/diff-check 통과. 실제 컴포넌트 웹 확인: 지도와 하단 목록의 매물 마커/섹션/카드0건, 단지 상세 매물3건과 찜 매물 유지. 갱신한 화면은 artifacts/fe026/showcase/map.jpg, map-selected.jpg, apartment-list.jpg.

이 정책 정정으로 아래 과거 리뷰 minor1(분양을 숨긴 뒤 개발 지도에 동일 매물 마커2개)은 해당 표시 경로 자체가 없어져 해소된다. 개별 지연 응답 조합 테스트 보강(minor2)은 계속 후속이다. 아래 지도 매물·viewport 관련 구현/시각 기록은 이전 정책의 실행 이력이며 현재 노출 사양이 아니다.

대상 Jira S15P31F104-188, 5SP/S03/박재명 유지. develop a5a4fa119debbd55edf7e3e33582cbe872b30b4f 기준. 실제 광고 출시 완료/Done이 아니다.

## 구현 경계

- GET /api/v1/advertising/listings: app JWT, no-store, 엄격한 singleton query, 항상 DISABLED/빈 items/미정 정책 null.
- GET /api/v1/advertising/listings/{id}: 양의 ID는 모두404, 관리자 쿠키만으로는 인증 불가. private 관리·감사·증빙·연락처를 읽거나 응답하지 않는다.
- 선택 단지 존재/서울 구 확인은 PK scalar projection만 사용. 지도는 화면 viewport, 찜은 본인 문맥만 전송. device GPS/찜 ID 목록/사용자 ID 전달 없음.
- 금액은18자리까지 문자열/BigInt, 면적은 양수·소수2자리/BE-050 정밀도. 빈값을0으로 만들지 않는다.
- 화면별 status-only query와 개발 예시 카드/필터/상세 분리. core/무로그인/비활성/빈 찜 조회 없음. 정상 앱에 예시 목록을 주입하지 않는다.
- 기존 Flyway·DB·ERD·관리자 권한·운영 설정 변경 없음. 롤백은 추가 코드 revert이며 repair/이력 수정/DB 초기화 불필요.

## 테스트 증거

- baseline frontend143, backend3066(37조건부 skip). Task1 신규 쿼리/실제 HTTP RED 확인 후 구현. null district500 회귀를400으로 수정.
- backend 기본 전체:423 suites,3102 total,3065passed/37conditional skips,0failure/error. 별도 임시 테스트 제외 스크립트는 최종 gate에 사용하지 않음.
- 로컬 Docker29.8.0, 실제 임시 PostgreSQL: PropertyListingPostgresTest18 + PartnerFeedPostgresTest15 + CampaignFeedPostgresTest15 =48/48,0skip/failure/error. 운영 DB 사용 없음.
- frontend 전체168/168,0failure/skip. 실제 localhost HTTP/QueryObserver로401 재시도 금지, 취소/역순/세션·단지·viewport·필터 분리, 찜 무효화/재조회/마지막 해제 검증.
- TypeScript와 변경 파일 ESLint 통과. 최종 gate는 commit 범위의 모든 변경 코드를 lint하며 대상0개면 실패한다.
- 실행 환경 제한으로 localhost 소켓이 막힌 sandbox 실행은 중단하고 동일 테스트를 로컬 소켓 허용 환경에서 재실행했다. 이 환경 실패를 기능 RED로 계산하지 않는다.

## 실제 컴포넌트 웹 검토

새 의존성 설치 없이 기존 react-native-web/esbuild 도구로 현재 worktree 소스를 실행. 390px/320px iframe, CUA 브라우저로 확인. 지도 배경/데이터는 명시적 예시이며 Mapbox/Android 실기기 검증이 아니다.

확인: 전체/매매/전세/월세, 원/㎡ 범위 적용과 빈 결과, 유형 변경 시 가격 초기화, 월세 매물 상세와 연결 단지, 선택 매물만 숨김, 실패 신고의 실패 표시, 기존 분양·제휴·단지 화면 보존. 19자리 금액이18자리로 잘리던 UI RED를 실제 입력으로 재현하고 raw 입력을 유지하면서 적용을 막도록 수정했다.

실제 ListingScreen은 router/auth/transport만 통제한 로컬 harness에서404→비공개 화면과 core→홈 이동을 확인. full Expo/auth/device 종단 테스트를 대체하지 않는다. 큰 글자는 웹 검토 harness의20px 강제 텍스트로 긴 제목·매우 큰 금액의 줄바꿈을 확인하며 Android fontScale 인수는 남아 있다.

화면 파일은 자료 workspace의 artifacts/fe026/에 보존:
favorites-390.png, monthly-390.png, listing-detail-390.png, apartment-gallery-390.png,
filter-overflow-rejected-390.png, filtered-empty-390.png, report-failure-390.png,
map-320.png, public-route-unavailable-320.png, long-detail-large-text-320.png, query-error-320.png.
목록 분양/매물 분리는 list-320.png/list-listings-320.png, 마지막 찜 제거는 last-favorite-cleared-320.png. 실제 지도 배치가 아닌 예시 마커의 겹침을 작은 화면에서 발견해 예시 좌표 배치를 분리했다.

## 구현 판단과 비용

1. viewport 매칭을 위해 fixture에 optional 공개 단지 좌표 추가. MAP/LIST는 유효 좌표 필요, DETAIL/FAVORITES는 단지 ID 사용. 잘못되면 좌표 누락 카드가 지도/목록 예시에서 빠질 수 있으며 기기 GPS는 수집하지 않는다.
2. 마지막 찜에서 조회하지 않도록 local favoriteCount를 요청 gate에만 추가. URL/body/cache에는 없음. 미확인/0개는 차단하므로 잘못되면 찜 개수 로딩 동안 feed가 늦게 시작할 수 있다.

## 남은 인수

공개 정책/법정 표시·권리·개인정보 검수, 실데이터 검색/정렬/페이징/문의/과금/운영 전파, HTTPS 실계정과 Android 기기·접근성/fontScale·네이티브 지도/제스처 인수는 별도. 광고 개수·빈도·가격 등 미정 정책은 팀 합의 필요 그대로. 기존 AAB38에는 이 로컬 변경이 포함되지 않는다.

## 최종 독립 리뷰 (2026-10-27)

fresh gpt-6-astra/high가 a5a4fa1..2e9e232 전체를 읽기 전용 검토. Critical0/Important0/Minor2, 제한 구현 병합 가능. 신규 listing 테스트25건과 diff-check는 독립 재실행 통과. 최종 전체 gate도 frontend168/typecheck/변경 파일 ESLint, backend3102(37조건부 skip), 실제 PostgreSQL48에서0failure/error로 통과.

후속 minor(현재 코드 변경 없이 보존):

1. 개발 예시에서 분양 광고를 숨기면 mapAd=ads[0]과 listingAd가 같은 매물이 되어 지도 마커가2개 보일 수 있음. 일반 앱에는 영향 없음. category 선택 및 회귀 테스트 후속.
2. 동시성 증거의 한계: 지연 응답 테스트는 session+단지를 동시에 전환한다. viewport/필터는 key 분리, 찜은 초기 응답 이후 재조회/마지막 해제 gate를 검증한다. 각 viewport/필터/찜 및 같은 단지의 session 전환을 독립된 지연 응답으로 모두 검증한 것은 아니다. 위 요약의 ‘분리’는 이 수준의 증거이며 모든 race 조합의 종단 검증을 의미하지 않는다.

리뷰에서 범위 밖으로 남긴 항목에 대한 판단(각 비용 포함):

3. real search/sort/pagination/own-favorites resolution and approval-expiry revalidation — keep deferred because this contract cannot publish rows — cost if wrong: future active search could omit valid matches or show ineligible listings unless revalidated before enablement.
4. public-photo rights/legal advertising disclosures/contact-privacy approvals — keep a publication prerequisite; fixtures are not live advertising — cost if wrong: a later launch without this gate could create rights/legal/privacy risk.
5. inquiry/telephone/report delivery/billing/operational propagation — keep unconnected and truthful as approved — cost if wrong: real lead/report/revenue workflows remain unavailable until separately integrated.
6. production exposure/repetition/insertion/ranking policies — keep team agreement pending; preview constants have no production authority — cost if wrong: actual exposure volume/ranking needs redesign or tuning before publication.
7. native fontScale/screen-reader/keyboard/gestures/Mapbox — keep device acceptance pending; web checks cannot establish it — cost if wrong: device-only layout/input/accessibility defects may remain.
8. full HTTPS real-account auth/navigation and device-location permission E2E — keep pending; only guards/transport seams were verified — cost if wrong: environment/credential/permission integration defects may remain.
9. additional fixture-apartment UI navigation — current one-apartment preview is not multi-apartment UI proof; exact ID helpers/linkage tests stand — cost if wrong: another apartment's full integration may still need correction.
10. store/AAB38/OTA/completion push/MR/merge/Jira Done — leave untouched without separate authorization — cost if wrong: this implementation is not delivered in existing binaries or to the shared branch.

부가 화면: loading-320.png/disabled-hidden-320.png에서 로딩과 비노출을 별개로 확인. 구현 커밋과 문서는 로컬 브랜치에만 보관하고 Jira In Progress 및 기존 SP/스프린트를 유지한다.
