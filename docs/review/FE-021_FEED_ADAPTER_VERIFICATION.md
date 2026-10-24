# FE-021 앱 피드 어댑터 검증 기록

기준: 2026-10-24 / develop `266f07a` / Jira S15P31F104-177.
브랜치: `codex/S15P31F104-177-presale-feed-adapter`. 시작 커밋 푸시 후 실제 Jira In Progress 확인.

## 구현·판단

- 현재 DISABLED 계약만 수용하고 앱 source는 null 유지. 관리자 preview·활성 응답은 거부한다. 공개 승인/상세/신고 정책 없이 광고를 켜지 않는다. 이 단계만으로 광고가 보이는 것은 아니다.
- 기존 직접 구현 요청을 이어 제한된 FE-021 연결 slice를 구현. 전체 인수 완료나 실제 게시를 주장하지 않는다.
- 실제 지도에서 별도 조회 훅을 호출한다. useSponsoredAds/AdvertisingProvider는 변경하지 않아 독립 웹 미리보기의 QueryClient 의존성이나 fixture 네트워크 호출을 추가하지 않는다. 활성 source 주입은 후속이다.
- 인증/트랙/지도 focus·foreground·검색/자치구 gate, MAP/LIST+화면 bounds만 전달. 앱 JWT 공통 경로·세션 버전·취소 signal·no-store·쿠키 제외를 재사용한다.
- 서버 상태는 세션/placement/bounds별 Query key로 격리. 재시도/폴링 없음, 광고 실패는 일반 단지 상태에 반영하지 않는다.
- 화면 디자인·마커/카드 JSX·일반 아파트 목록/지도 동작을 재설계하지 않았다. backend·schema·Flyway·ERD·의존성 버전 변경 없음.

## 실행한 검증

1. 설치 전 baseline은 의존성 미설치로 typescript 탐색 실패. offline 설치는 캐시 누락(ENOTCACHED)으로 실패. 공식 npm registry에서 잠금 파일 기반 `npm ci --ignore-scripts --no-audit --no-fund` 후 기존 `npm test` 92/92 통과.
2. 어댑터 RED: 신규 모듈 부재 확인. GREEN: 요청 최소화·좌표/세션 오류·엄격 응답 allow-list·오류 원문 비노출·인증 transport 경계·취소/오류 전파.
3. 실제 설치된 RN `Libraries/Core/setUpXHR.js`가 사용하는 abort-controller에 throwIfAborted가 없음을 확인. 해당 polyfill 회귀 테스트에서 TypeError RED(9 통과/1 실패), aborted 플래그 기반 이식 가능한 취소 검사로 GREEN 10/10.
4. Query RED: 신규 옵션 모듈 부재 확인. 실제 QueryClient/QueryObserver + 로컬 HTTP 검증 6/6 통과. 요청 gate·no retry·일반 단지 보존·중복 합치기·세션/placement/viewport 분리·오래된 요청 취소/늦은 응답 격리를 확인.
5. 로컬 HTTP 테스트의 첫 실행은 샌드박스 loopback EACCES로 실패. 최소 HTTP 재현으로 원인을 확인하고 로컬 네트워크 허용 환경에서 같은 테스트를 통과했다. 운영 API/계정은 사용하지 않았다.
6. 최종 `npm test`: **108/108 통과, 실패/skip 0** (기존 92 + 어댑터 10 + Query 6).
7. `npm run typecheck`: exit 0. 변경한 7개 TS/TSX/MJS 파일 ESLint: exit 0, 오류/경고 0. `git diff --check`: 통과.

## 미검증·후속

- 실서버 JWT/재발급·운영 HTTPS/CORS/쿠키 제외 효과·실계정 조회는 미검증.
- 실제 GPS APK의 화면 focus/AppState/지도 이동·네이티브 마커 겹침/줌·시트·확대 글꼴·설치 실행은 미검증. 순수 모델/Query 통합 테스트가 이를 대체하지 않는다.
- 현재 앱 응답은 비활성뿐이며 공개 광고 활성화·숨김/신고·상세·성과·이미지 공급·운영 배포는 후속. 노출/가격 등 팀 미합의 정책은 null/팀 합의 필요 유지.
- FE-021은 In Progress 유지. SP·Sprint·담당자·Jira 완료 상태는 변경하지 않는다. 시작 푸시 외 완료 코드 푸시/MR 생성/병합·배포는 별도 요청 전 수행하지 않는다.

전체 브랜치 독립 리뷰 결과는 아래에 추가한다.
