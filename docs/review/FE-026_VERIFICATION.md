# FE-026 검증 기록

## 2026-10-30 MR 제출 전 최신 develop 통합

작업 중 추가된 develop35커밋(77f740e)을 FE-026 브랜치에 충돌 없이 병합했다(7ed5939). 대상 develop 대비 변경은 FE-026 프론트/문서24파일이며 backend/AI/admin/infra/Flyway 수정은 없다. `git merge-base --is-ancestor 77f740e HEAD` exit0, diff-check0.

통합 후 전체 frontend332/332·실패/skip0, typecheck0, MR 변경 프론트16파일 ESLint0/경고0 재확인. GPS 개발 Android/Hermes export0: `entry-3b75cb1cc50ff3f3c6d7b8b50213d485.hbc`(7.2MB)·metadata 생성. 본문 아래328건은 통합 전 단독 FE-026 회귀 이력이다. 운영 배포·실광고·네이티브 인수로 확대하지 않는다. MR 생성 후에도 병합 전에는 Jira In Progress를 유지하며 develop 병합 시 FE-026 개발 완료 대상으로 연결한다.

## 2026-10-30 재시도 UI 정리 (현재)

사용자가 회색 HTML 검증 버튼/빈 단지 흉내 화면을 실제 앱으로 오해한 점과 재시도 시각 품질을 지적했다. 해당 껍데기는 로컬 harness였으며 앱 코드에 포함되지 않았다. 기본 미리보기에서 도구를 제거하고 실제 ListingSection/ListingScreen·갤러리만 예시 데이터로 보여준다. 단지 전체 화면을 재현한 것처럼 표현하지 않는다.

- 기존 ApartmentDetailListSheet의 둥근 민트 버튼·공통 색상/IBM Plex Sans KR 글꼴을 광고 내부 AdActionButton/AdRetryState에 적용했다. reload/chevron 아이콘·pressed 피드백·최소44px·loading spinner와 busy/disabled·중복 콜백 차단.
- 목록 ERROR 안에 안내/재시도를 묶고, 사진 전체 실패는 최소190px 사진 자리의 아이콘/짧은 안내/재시도로 표시한다. 일부 실패의 작은 재시도·매물 상세 조회 오류도 같은 스타일이다. 기존 swipe/contain/회차·인증·공개 계약은 유지한다.
- 기준 e3cd1da의 focused17/17 → 수정 계약4건 RED(누락 컴포넌트3/목록 callback1) →19/19 GREEN. 전체 frontend328/328, 실패/skip0. typecheck0, 변경7파일 ESLint0/경고0, diff-check0.
- GPS 개발 Android/Hermes export0: `entry-5cb4ad956f78e9be53223ca1f43a333b.hbc`(7.2MB), metadata 생성. APK/실기기 인수 아님.
- localhost 실제 컴포넌트에서 목록 오류→재시도→정상 카드→더보기2건, 사진 오류→재시도→사진1/2, 상세 조회 오류→재시도→정상 매물·사진을 조작했다. 테스트 도구 버튼 없이 복구한다.390px 기본·360px 루트/글꼴1.35배의 로컬 시뮬레이션에서 가로 넘침 없이 재시도 버튼47px 확인. 실제 OS 글꼴·네이티브 접근성 인수로 단정하지 않는다.
- 캡처: 자료 workspace `tmp/fe026-retry-ui-{photo-error,list-error,360-large}.png`. 로컬 API/인증/Image/Text 전송 fixture이며 운영/실기기 인수와 구분한다.
- 기존188/담당·5SP·S03/In Progress 유지. API/Query/서버/AI/DB/Flyway/ERD/패키지/native config·실광고/운영 변경 없음. 완료 코드 push/MR은 요청 전 하지 않는다.
- fresh gpt-6-astra/xhigh가 e3cd1da..6c621b9를 읽기 전용 최종 검토: Critical0/Important0/신규Minor0. 실제 wiring 테스트8/8·diff-check0을 독립 실행했고 전체328/타입/lint/번들은 main 증거와 구분했다. 추가 수정 요구 없음. 이후 로컬 갤러리 탭→전체화면1/2→가로 넘김2/2→닫기도 다시 확인했다. 최종 사용자 화면 캡처 `tmp/fe026-retry-ui-final-photo.png`.

구현 판단: 기존 토큰을 재사용한 광고 내부 컴포넌트로 통일(공용 광고 갤러리 사용 화면의 오류 스타일도 같이 바뀜). 미리보기는 실제 컴포넌트 영역으로만 제시(전체 앱/네이티브 실행 증거가 아님). 이전 LIVE 검토의 legacy media P3 보류는 이번 시각 정리로 수정/재검증한 것으로 간주하지 않는다.

최종 검토 경계와 비용: (1) 실제 Android 글꼴 확대/TalkBack/이미지 전송은 로컬 shim으로 판정하지 않음 → 플랫폼별 차이 가능성. (2) 실제 단지 전체 모달의 네이티브 터치/스크롤 인수는 소스 연결 확인과 분리 → 통합 화면 차이 가능성. (3) 운영 API/실광고/배포는 변경·판정하지 않음 → 운영 검증 별도. (4) 기존 legacy media P3는 이번 UI 범위 밖으로 보존 → 향후 운영 LISTING source 추가 전에 공개 사진 경계 분리 필요. 이번 변경 자체의 신규 보류 Minor는 없다.

## 2026-10-30 공개 LIVE 연결 (이하 과거 제한 구현보다 우선)

- Jira188/박재명/기존5SP/활성S03/In Progress. FE046(274)은 중복 분리 철회·0SP·ToDo·백로그, Blocks 연결 해제. 새 기능/추가SP로 산정하지 않는다.
- develop caa4148(BE079 !144 병합) 기준 `codex/S15P31F104-188-listing-live`. 이전274의 빈 착수8146c02는 이 브랜치에 포함하지 않고 이미 In Progress인188의 재개 브랜치만 원격 등록했다. Task1 로컬84e92e7, 화면 연결5e001af 이후 최종 리뷰 보완까지 로컬 구현했다. 완료 코드 push/MR/병합은 별도 요청 전 수행하지 않는다.
- 공개 LIVE/기존 DISABLED, 금액 정밀도, 현재 단지·승인/만료·private fields, 다음 페이지/cursor, exact404/오류, 안전 사진 path·현재 인증, 요청 시작 기준 신선도와 세션/활성 회차별 캐시를 구현했다. source 후보가 없어도 LIVE 목록→ID 상세로 연결하고 예시/관리자 DTO로 폴백하지 않는다.
- 기존 스타일을 재사용했다. 지도/찜·core 비노출, 제거된 확인일/필터/단지 정보 버튼 유지. 사진 swipe·우하단 작은 장수·탭 전체화면 contain, 같은 revision 유지/새 revision 초기화. 실제 클라이언트 숨김은 현재 화면/세션 메모리만 사용한다.

### TDD·자동 검증

- 기존 광고 기준선151/151 통과. 첫 비승격 sandbox 실행은 로컬 HTTP fetch/query timeout으로 중단했고 정상 로컬 네트워크 권한으로 재실행했다. 이를 제품 회귀 성공/실패와 혼동하지 않는다.
- 최초 LIVE/커서2건 RED → 기존 차단 포함9/9 GREEN.
- 상세/검수 사진/신선도3건 미구현 RED →7/7 GREEN, 실제 QueryObserver/InfiniteQueryObserver3건 RED →10/10 GREEN.
- 실제 컴포넌트의 JSX 연결 식/콜백과 LIVE route 분기를 실행하는4건 RED →14/14 GREEN. 프레임워크 자체 동작이나 소스 문자열 존재 여부만 검사하지 않는다.
- Task1 기본 전체 프론트319/319·typecheck 통과. 화면 연결 뒤 기본 전체323/323·typecheck 통과. 최종 React 활성 회차 수정 이후 전체/타입 결과는 아래 최종 게이트에 기록한다.
- 변경 파일 ESLint의 refs-during-render4오류·중복 import/의존성4경고를 발견해 ref 렌더 변경을 조건부 state 조정으로 바꾸고 안정적인 타이머 의존성으로 정리했다. 규칙 비활성화 없이 최종 ESLint exit0/경고0 확인.

### 로컬 UI·번들 증거

Windows/Node22.23.1/Expo57·ReactNative0.86.2. 새 의존성/lock/EAS/native 설정 변경 없음. GPS Android/Hermes export 성공(7.2MB HBC·metadata 생성), 최종 수정 번들은 아래 게이트에서 재확인한다. 이는 APK 빌드/설치·기기 실행·실서버 인수가 아니다.

별도 localhost4342의 현재 실제 ContextualDetailAds/ListingSection/ListingScreen/ListingDetailScene/AdPhotoGallery/Query hook을390×844에서 조작했다. 로컬 API·Zustand 인증 fixture·native Image URI/AppState 전송 shim을 쓰며 운영 데이터·본인 계정·실제 네이티브 수송이 아니다.

1. 실제 Query LIVE1건 → 더보기 → 2건, 추가 페이지 버튼 제거.
2. 첫 카드 → `?screen=listing&id=411`, 올바른 가격/면적/층/입주/중개업소·광고/호가 표시.
3. 사진 탭 → 전체화면1/2 → 가로 스크롤2/2 → 닫기. 인라인 cover/전체화면 contain.
4. fixture background 이벤트 → 상세/사진 제거, active 복귀 → 새 조회·사진1/2, 로그아웃/세션 증가 → 로그인 안내만 표시.

자료 workspace `tmp/fe026-live-{list,detail,fullscreen}-390.png`, 로컬 harness `tmp/fe026-live-preview`. 실제 단지 배경/네이티브 인증·Android 손가락 제스처·기기 브라우저 링크 인수로 재분류하지 않는다.

### 최종 게이트

최종 전체 프론트326/326·실패/skip0, typecheck exit0, 변경14파일 ESLint exit0/경고0, diff-check 통과. 최종 GPS Android/Hermes export exit0: `entry-6347a8d85aec862921402bac202355e6.hbc`(7.2MB)·metadata.json 생성 확인. 아래 과거 수치는 해당 시점 이력이며 이번 성공 증거로 합산하지 않는다. 서버/AI/Flyway/ERD·운영 광고 활성화·실데이터·배포·실청구 변경 없음. FE026 전체 Done은 MR 병합 단계에서 원래 개발 완료 기준과 검증 증거로 판단한다. 운영 광고 활성화·배포는 별도 승인 사항이며 이를 이유로 또 새 연결 Task를 만들지 않는다.

### 독립 리뷰와 한 번의 수정 패스

fresh-context gpt-6-astra/xhigh가 caa4148..5e001af를 읽기 전용 검토했다. Critical0/Important2/Minor1. 리뷰어는 기존 집중14/14를 loopback EACCES 뒤 권한 재실행하여 통과했다. 이후 main은 아래3건을 먼저 실패 확인하고(14pass/3fail) 최소 수정 후17/17 및 전체326/326을 통과했다. 재리뷰를 반복하지 않았다.

1. 최초/후속 목록 오류가 진입점과 함께 사라지는 문제: 실제 ContextualDetailAds의 ERROR 진입/재시도/LOADING 열린 모달 유지, 실제 hook+InfiniteQueryObserver+HTTP503→LIVE 복구와 비활성 요청0건을 RED→GREEN 검증. gate=false는 계속 숨긴다.
2. 동일 사진 revision에서 실패 URL이 영구 제외되는 문제: 실제 SwipeGallery의 전체 실패·현재 인증 변경·명시적 재시도·일부 실패 재시도를 RED→GREEN 검증. 토큰 key 없이 정상 polling 선택을 유지한다.

390×844 localhost4342 UI도 재빌드 후 확인했다. ERROR 안내→전송 복구→다시 확인→매물 카드, 사진 전송 실패→사진 다시 불러오기→1/2 사진 복구를 조작했다. `tmp/fe026-photo-{error,recovered}-390.png`. 로컬 fixture이며 실제 Android 사진 헤더/리다이렉트/캐시·운영 인수로 주장하지 않는다.

#### Deferred minors

- LIVE 목록에 legacy sponsoredAds media를 전달할 수 있는 조건부 연결(P3). 현재 운영 LISTING source 공급자는 없고 개발 preview에서만 재현되므로 비차단으로 보류한다. 앞으로 운영 LISTING source를 추가한다면 공개 manifest와 무관한 사진이 섞이지 않도록 먼저 분리해야 한다. 이번 수정 패스에서 새 범위/공통 사진 리팩터링을 추가하지 않는다.

### 구현 판단과 비용

1. 원래 잔여 연결을188에 통합하고 중복274를0SP로 보관 — 불필요한 분리/중복SP 제거 — 진짜 새 기능과의 경계는 계속 확인해야 한다.
2. 기존 ReactNative/Query·공개 파서를 재사용, 전역 분양/제휴 source와 분리 — 승인/정책 혼합 방지 — 별도 어댑터 유지 비용.
3. 새 Query 모듈 대신 기존 listingFeedQuery에 factory 추가 — 기존 전송/테스트 경계 재사용 — 커지면 추후 파일 분리 필요.
4. 운영 gate/배포/실광고/실데이터/청구는 실행하지 않음 — 이번 승인 범위의 앱 연결만 수행 — 운영 공개는 별도 검증이 남는다.
5. 문의/전화/신규 신고 연결·법정 표시 최종 승인은 포함하지 않음 — 공개 읽기 연결 범위이며 미연동을 성공처럼 표시하지 않음 — 상용 전환 흐름은 추가 구현/승인 필요.
6. Jira는188 In Progress·담당/5SP/S03 유지, 중복 신규 Task 없음 — 사용자 최신 지시와 병합 전 완료 경계 — 실제 병합·자동 완료는 별도 확인 필요.
7. BE079 내부 DB/스토리지/Flyway 전체 회귀는 다시 실행하지 않음 — 이 브랜치는 프론트만 변경하고 공개 DTO/컨트롤러 계약을 대조 — 선행 구현의 미발견 결함은 남을 수 있음.
8. 네이티브 Image 헤더/리다이렉트/캐시는 통과로 단정하지 않음 — 검증 경계는 Node 계약·Hermes 번들·로컬 UI — 플랫폼 고유 전송 문제 가능성.
9. 실제 Android 전환 프레임/손가락 제스처/접근성·실기기 배치는 인수로 단정하지 않음 — localhost shim은 네이티브가 아님 — 기기 고유 UI 차이 가능성.
10. 대규모 페이지 지연/메모리 한계는 부하 검증으로 판단하지 않음 — 기능/경계 회귀를 집중 실행 — 대량 데이터 성능 한계 가능성.
11. HTTP/localhost 사진 origin을 제품에서 허용하지 않음 — 승인 HTTPS 콘텐츠 경계 유지, 검증용 shim만 별도 — 개발 HTTP 이미지 연결은 지원하지 않음.
12. 화면/세션 밖 숨김 보존·개인화 정책은 미정 유지 — 임의 정책 확정 없음 — 재진입 후 숨김이 유지되지 않음.

---

## 과거 제한 구현 이력 (현재 사양과 충돌하면 위 개정 우선)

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
