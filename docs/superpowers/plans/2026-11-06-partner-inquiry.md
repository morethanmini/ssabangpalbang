# FE-025 Partner Inquiry Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans task-by-task. Existing user preference: direct implementation + one final independent review; no routine approval gate.

**Goal:** 기존 제휴 카드에서 한 업체에 상담을 신청하고 본인의 요청 상태를 조회/철회하는 흐름을 완성한다.

**Architecture:** BE-040 문의·암호문·동의·멱등 구조와 분양/매물 상태 머신을 확장한다. 제휴 약관은 서버가 업체/업종/지역을 결정하며 내 요청은 기존 소유권 API를 재사용한다. UI는 기존 폰트/색/바텀시트와 목록 구조를 이어간다.

**Tech Stack:** Java17/Spring/PostgreSQL/JUnit/MockMvc, React Native/Expo Router/TypeScript, node:test.

**Spec:** docs/superpowers/specs/2026-11-06-partner-inquiry-design.md

## Global Constraints

- S15P31F104-183 기존5SP·S04·담당 유지, 별도 Task 없음.
- 제휴 피드 DISABLED·core 차단·운영 문의 기본 false 유지. 실광고/외부 전달/결제·배포 없음.
- 이름/전화/지역/일정/선택 상세는 암호문과 화면 로컬 메모리에만. 목록/상태/로그/이벤트에 원문 금지.
- 전용면적 선택0초과1000이하/소수2자리, 요청 사항 선택500자·줄바꿈 외 제어 문자 금지.
- 기존4필드 암호문/기존 생성자·지문·분양/매물 흐름 호환. Flyway 변경 없음.
- 기존 토큰·폰트·색상·레이아웃 유지. 새 시각 콘셉트/새 의존성 없음.

## Review Focus

1. 서버의 수신 업체/업종/취급 지역이 바뀐 뒤 제출하거나 클라이언트가 ID/지역을 위조한 경우 실패해야 한다.
2. 응답 유실·중복 탭·상태 변경은 같은 요청만 재확인하고 새 문의/철회를 자동 생성하지 않아야 한다.
3. 입력 상세는 암호화·파기되고 기존 암호문 호환과 분양/매물 지문을 깨뜨리지 않아야 한다.
4. 계정 전환·백그라운드·늦은 응답은 이전 사용자 정보와 상태를 다음 화면에 남기지 않아야 한다.
5. 작은 화면·큰 글씨·키보드에서 필드 오류·수신 업체·동의·요청 CTA가 가려지지 않아야 한다.

### Task 1: 제휴 문의 서버 계약

**Files:**
- Modify: backend/src/main/java/com/ssafy/ssabangpalbang/inquiry/workflow/InquiryWorkflowController.java, InquiryWorkflowService.java, InquiryCreateRequest.java, InquiryContact.java, InquiryView.java
- Create: backend/src/test/java/com/ssafy/ssabangpalbang/admin/integration/PartnerInquiryHttpPostgresTest.java

**Interfaces:**
- Consumes: 기존 InquiryRecipientAccess/InquiryCipher/AdminBmAccessService 및 사업자/프로필 현재 판정.
- Produces: GET `/api/v1/advertising/inquiries/partner/{profileId}/terms` (kind/resourceId/allowedDistrictCodes 포함), 기존 POST의 선택 `housingAreaSqm`/`requestNote`, GET 목록 `partnerOnly=true`, 최소 상태 `recipientName`.

- [x] 실제 HTTP 테스트로 새 terms404, 상세 유실/지역 위조·유효성 미검사·목록 필터 누락을 RED로 확인한다.
- [x] 기존 잠금/암호화 흐름 안에서 최소 구현하고 구4필드 암호문/지문 호환을 검증한다.
- [x] Run: `./backend/gradlew.bat -p backend postgresTest --tests '*PartnerInquiryHttpPostgresTest' --tests '*PresaleInquiryHttpPostgresTest' --tests '*ListingInquiryHttpPostgresTest' --tests '*InquiryRecipientHttpPostgresTest' --tests '*AccessSeparationMatrixPostgresTest' --no-daemon --console=plain`
  Expected: 실패/오류0. 운영 설정 변화 없음.
- [x] 로컬 커밋.

### Task 2: 제휴 신청·내 요청 상태 머신

**Files:**
- Modify: frontend/src/features/advertising/presaleInquiry.ts
- Create: frontend/src/features/advertising/partnerInquiry.ts, partnerRequests.ts와 각 .test.mjs
- Modify: frontend/package.json의 advertising 테스트 목록

**Interfaces:**
- Consumes: Task1의 서버 terms/접수/최소 목록/철회 계약, 기존 authenticatedFetch transport와 sessionVersion.
- Produces: `createPartnerInquirySession({profileId,kind,initialDistrict,...})`, `partnerInquiryTarget(ad,context)`, `createPartnerRequestsSession({transport,sessionVersion,isCurrent,id})`.

- [x] 최소 요청·지역/날짜/면적/문자 검증·미동의 미전송·동의 변경·응답 유실 동일 UUID·파기·이전 세션 응답 무시를 RED로 확인한다.
- [x] 기존 분양/매물 동작을 보존하며 제휴 확장. 내 목록/새로고침/페이지/철회·버전 충돌·불확실 재확인 상태를 구현한다.
- [x] Run: `npm run test:advertising`와`npm run test:listing-live` (frontend). Expected: 모두 PASS.
- [x] 로컬 커밋.

### Task 3: 기존 스타일 앱 연결·검증·문서

**Files:**
- Modify: frontend/src/features/advertising/PresaleInquirySheet.tsx, AdPlacements.tsx, adModel.ts
- Create: PartnerInquiryFields.tsx, PartnerRequestsScene.tsx, 관련 component 동작 테스트
- Create: frontend/app/(app)/partner-inquiry/[id].tsx, partner-inquiries.tsx
- Modify: 필요 시 frontend/src/lib/releaseTrack.ts 및 실제 내 정보 진입점 (광고 미노출 core 원칙 유지)
- Create: docs/requirements/FE-025.md, docs/review/FE-025_VERIFICATION.md
- Modify: docs/API.md, docs/ERD.md (기존 암호문 확장/스키마 무변경 명시)

**Interfaces:**
- Consumes: Task2의 상태 머신, 현재 앱 인증/focus/foreground·기존 카드와 토큰.
- Produces: 카드→수신 업체 확인 폼→실제 접수 상태→내 요청 목록/철회. 운영 광고를 켜지 않는 개발 미리보기.

- [x] 실제 TSX 이벤트를 실행하는 테스트로 카드 진입·폼 입력/오류/동의/결과·목록 새로고침/철회 동작을 RED로 확인한다.
- [x] 기존 시각 규칙과 네이티브 입력/안전 영역을 유지하며 최소 UI 연결.
- [x] Run: frontend `npm test`, `npm run lint`, `npm run typecheck`; backend `test` 및 Task1 PostgreSQL 회귀, migration guard. Expected: 실패0, 신규 lint오류0 (기존 오류는 구분 기록).
- [x] 실제 TSX 미리보기에서375/390/큰 글씨/가로 화면과 오류·불확실·접수/내 요청 상태를 확인하고 재현 자료를 남긴다. 네이티브/실서버 미검증을 구분한다.
- [x] 단일 최종 독립 리뷰(기능·보안·UI/UX)를 받고 중요한 결함만 테스트와 함께 보완한다.
- [x] 문서/로컬 커밋까지 정리. 푸시/MR/병합·운영 변경 없음.

추가 네이티브 검증: Pixel8/API36에서375×760dp·글씨130%,390×844dp,키보드/Back/입력 파기, 실제 상담 접수→내 요청→철회→새로고침을 확인했다. 일회성 실제 HTTP/PostgreSQL1/1 PASS, 단일 접수·선택 상세 암호화·철회 파기 확인. SDK 권장 날짜 콜백은 KST 회귀 RED→GREEN으로 보완했다. 일반 서버4165건(실패0·오류0·기존skip40), 프론트468/468, PostgreSQL124/124, migration guardPASS.

현재 잔여: 완료 코드 원격 푸시/MR·최신 CI 확인·병합. 개발 범위와 로컬 검증은 완료했고 운영 광고 활성화/실제 업체 전달은 별도 승인이다. Jira는 병합 전 In Progress 유지.
