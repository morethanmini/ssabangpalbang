# BE-039 업체 생명주기 설계

Jira: S15P31F104-170. 2026-10-22 사용자 승인 설계 및 구현 지시 기준.

## 범위

기존 관리자 업체 CRUD에 상태 전이, 중지·만료, 논리 삭제, 감사 이력 및 노출 가능 여부 판정을 추가한다.
업체 직접 가입/포털, 광고 자동 게시, 실결제, 계약 기간 자동 만료 배치는 범위 밖이다.

## 상태 및 삭제

- 신규/기존 관리 업체 초기 상태: DRAFT. 기존 업체를 자동 활성화하지 않는다.
- DRAFT → PENDING_REVIEW → ACTIVE.
- PENDING_REVIEW → DRAFT (보완).
- ACTIVE → SUSPENDED 또는 EXPIRED.
- SUSPENDED/EXPIRED → PENDING_REVIEW. ACTIVE 직행 금지.
- 동일 상태 요청도 409. 상태 변경 시 현재 version 및 1~500자 사유 필수.
- 어떤 상태든 논리 삭제 가능. deleted_at/deleted_by_member_id 및 감사 사유 기록.
- 삭제된 업체는 기본 목록·상세·수정·상태 변경에서 제외하고 404 반환.
- 반복 삭제는 404. 기존 생성 요청 재시도로 삭제된 업체가 복원되지 않으며 409 반환.
- 업체/신청서/감사 이력과 향후 계약·문의 FK를 물리 삭제하지 않는다. 복원/보관 만료 기간은 미구현.
- 업체 정보 수정은 상태를 임의 변경하지 않는다. 광고·매물 콘텐츠 심사는 별도 기능이다.

## 인증 연동

BE-071이 현재 요청의 검증된 관리자 웹 세션 회원 ID를 제공하는 AdminSessionVerifier 빈을 구현한다.
BE-039 서비스가 매번 이 빈을 호출한 뒤 활성 회원/DB 관리자 권한을 재검증한다.
빈 부재·null ID는 ADMIN_SESSION_REQUIRED(403); 일반 앱 토큰/요청 role/header로 우회하지 않는다.
이 변경은 로그인/쿠키/세션 발급을 구현하지 않는다. BE-071은 SecurityFilterChain, CSRF/CORS,
만료/로그아웃/회수 및 실제 세션 검증을 함께 연결해야 한다. 테스트용 검증기는 test 소스에만 둔다.

## API / 동시성

- PATCH /api/v1/admin/businesses/{id}/status: {version, status, reason}
- DELETE /api/v1/admin/businesses/{id}: JSON {version, reason}
- 기존 CRUD 응답에 status, displayEligible 추가. 일반 DTO에 삭제 기록은 노출하지 않는다.
- ACTIVE + 미삭제 + 관리 업체만 displayEligible=true. 이는 광고 게시 허가가 아니라 필요조건이다.
- 회원 → 관리자 권한 → 업체 순으로 잠그고 version 검사. 상태 변경/삭제 및 감사 이력은 한 트랜잭션.
- 감사 이력에 이전/이후 상태, 사유, 행위자, 업체 버전, 시각 기록.
- 현재 통합 번호는 V49/V50 위에 V51 확장. 과거 셀프서비스 신청 이력은 계속 숨기고 보존.
  10/23 BE-071의 develop V48을 보존하기 위해 미병합 BE-039 번호를 이동했으며 develop SQL은 수정하지 않는다.

## 미정 정책

PM-018 가격, 중복 문의 기간, 이의제기 기간, 승인 책임자, 청구/환불/보관 기간은 팀 합의 필요.
기술 상태 지원은 운영 승인 정책이 확정됐다는 뜻이 아니다. 운영 개방은 BE-071 연동 및 정책 합의 후 별도 결정.

## 검증

기본 차단, 정상/거부 전이, 오래된 버전, 논리 삭제 후 접근/재시도, 감사 실패 롤백,
권한 회수, 노출 조건, 실제 PostgreSQL 마이그레이션 및 동시성, 전체 backend test를 검증한다.
Docker 미가동 등 실행 제약이 있으면 미검증으로 보고하고 완료로 포장하지 않는다.
