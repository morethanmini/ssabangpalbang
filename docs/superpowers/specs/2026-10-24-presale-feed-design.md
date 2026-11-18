# BE-044 광고 조회 API 설계

사용자가 2026-10-24 추천안(앱 조회 + 관리자 미리보기 분리)을 선택하고 세부 설계·구현을 위임했다.
기준 develop: 859e1c6. Jira S15P31F104-176, 기존 담당/SP/Sprint 유지.

## 목적·범위

FE-021이 사용할 분양/미분양 광고 응답 계약을 만들고 실제 DB 자료로 내부 검증한다.
일반 앱에서는 외부 노출을 계속 차단한다. FE 화면 연결, 광고 송출/배포, 신고·성과 집계,
유료 과금, 운영 정책 확정은 이번 범위가 아니다.

## 방식

1. 선택: 앱 GET `/api/v1/advertising/presale-campaigns`는 기존 앱 인증을 따르며 항상 빈 items,
   `mode=DISABLED`, `displayEnabled=false`를 반환한다. 활성화 옵션/헤더/쿼리 우회는 없다.
2. 관리자 GET `/api/v1/admin/bm/presale-campaigns/preview`는 기존 BE-071 실제 쿠키 세션과
   현재 ACTIVE/BM 권한을 재검사하고 `mode=ADMIN_PREVIEW`로 제한된 광고 DTO만 반환한다.
3. 관리자 미리보기만 먼저 만드는 안은 앱 계약을 다시 만들게 되므로 선택하지 않았다.
   앱에 관리자 쿠키/권한을 부여하거나 미승인 광고를 공개하는 방식도 사용하지 않는다.

## 요청·응답 (구체값은 구현자 결정)

- 요청: placement=MAP 또는 LIST, west/south/east/north 필수. 유한수·경위도 범위·엄격한
  west<east, south<north 검사. DETAIL은 후속 상세 계약 전 거부한다.
- 선택 beforeId(양수), size(기본 20, 최대 100). 이는 DB 스캔 크기이며 광고 노출 개수 정책이 아니다.
- 응답: mode, displayEnabled=false, asOf(서버 시각), items, nextCursor, hasMore,
  policy(maxCount/minRepeatMs/listGap 모두 null).
- items: campaignId/revision, 프론트 ID `presale-{id}`, category=PRESALE, campaignType,
  advertiserName, title/description/actionLabel, status=APPROVED, businessActive,
  startsAt/endsAt, placements(map/list/detail), regionCodes, location(longitude/latitude).
- 계약/가격 근거, 사용권 근거, 원본 소재 참조, 내부 연락처, 관리자/회원 ID, 예산, 감사 이력,
  멱등성 키는 응답에 포함하지 않는다. 소재 reference를 이미지 URL로 추측하지 않는다.
- 두 경로 모두 `Cache-Control: no-store`로 응답한다. 관리자 응답은 앱 광고 활성화 증명이 아니다.

## 조회·정합성

- APPROVED, approvedRevision=currentRevision, 미삭제 캠페인과 현재 ACTIVE/미삭제
  DEVELOPER_ADVERTISER 및 사업자명·승인 revision을 단일 JPQL join으로 읽는다.
- keyset id 내림차순, 최대 size+1행. 각 요청에서 DB/현재 Clock으로 다시 판단하며 캐시하지 않는다.
- 기존 제출 검증과 기간 시작 포함/종료 제외, 서울 11/실제 25개 자치구 코드,
  화면 영역(경계 포함)·placement 조건을 검사한다. 잘못된 자료는 반환하지 않는다.
- 필터 후 빈 페이지여도 hasMore=true일 수 있다. nextCursor는 반환 항목이 아니라
  마지막으로 스캔한 행의 id다. 다음 페이지를 조회하면 적합한 후속 행을 누락하지 않는다.
  이 계약은 무제한 전체 스캔과 N+1을 막기 위한 내부 미리보기 계약이다.
- 읽기 전용 데이터 동작이며 캠페인 상태·감사·노출 집계·승인 이력을 변경하지 않는다.
  기존 관리자 권한 잠금 재검사 때문에 트랜잭션은 readOnly로 표시하지 않는다.
- DB/schema/Flyway 변경과 신규 의존성 없음. 기존 API 외부 차단도 유지한다.

## 검증

실제 PostgreSQL/Flyway로 승인·수정·중지·삭제·업체 유형/상태 변경·시각/뷰포트 경계,
placement·커서/빈 페이지·일정한 SQL 개수·민감 필드 비노출을 검증한다.
실제 로그인 HTTP 테스트로 앱 토큰의 관리자 접근 차단, 익명/권한 회수/비활성 관리자 차단,
일반 앱 빈 응답과 잘못된 요청 400을 검증한다. 기존 fixture를 재사용해 관리자 Redis 외부 I/O와
앱 JWT 파서를 대체한다. 관리자 로그인/비밀번호·세션 저장 로직·권한·필터·서비스·DB는 실제 구현이다.
전체 기본 테스트 및 영향받는 PostgreSQL 회귀를 수행한다.

## 미정 유지

가격·노출 개수/간격/재노출/숨김 기간·상업적 예산 소진 규칙·이의제기 기간은 팀 합의 필요.
신고/운영 중지·정책·출시 관문 확인 전 외부 공개 금지. 이번 코드에 운영 활성화 경로를 넣지 않는다.
