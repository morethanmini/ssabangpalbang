# BE-039·BE-044 ↔ BE-071 관리자 세션 연동 계약

담당 경계: BE-039/044 박재명 / BE-071 이상민. Jira S15P31F104-170/176/211.
갱신: 2026-10-24. 실제 관리자 계정 연동 구현. 운영 배포·실계정 검증은 별도이며 공개 광고는 계속 비활성이다.

## 신원과 권한

- 앱 회원과 독립된 admin_account 및 현재 요청 AdminPrincipal.adminId를 사용한다. 앱 JWT/본문 ID/X-Admin/role 헤더는 관리자 인증 근거가 아니다.
- AdminWebSessionVerifier.requireVerifiedAdminId()의 운영 구현은 SecurityContextAdminWebSessionVerifier다. 요청마다 검증 principal을 읽고 요청 간 신원을 보관하지 않는다.
- AdminBmAccessService.requireActiveBmAdmin()은 MANDATORY 트랜잭션에서 현재 계정 ACTIVE와 BM 권한 행을 스칼라 잠금 쿼리로 재검사한다.
- 구형 member 기반 AdminSessionVerifier/AdminAccessService는 제거한다. admin_member는 과거 자료 보존 목적일 뿐 현재 인가에 사용하지 않는다.
- 같은 숫자의 admin/member ID는 서로 다른 신원이다. 앱 가입/탈퇴는 독립 관리자 자격을 생성하거나 회수하지 않는다.

## HTTP 계약 (FE-036)

- 업체: /api/v1/admin/bm/businesses. 구형 /api/v1/admin/businesses alias/권한 예외 없음.
- 캠페인: /api/v1/admin/bm/presale-campaigns.
- 로그인 POST /api/v1/admin/auth/login → 세션 확인 GET /api/v1/admin/auth/me → 관리 API 순서.
- 브라우저는 credentials 포함 요청을 사용한다. SSBP_ADMIN_SESSION은 Secure/HttpOnly/SameSite=Strict, Path=/api/v1/admin.
- 변경 요청에는 XSRF-TOKEN 쿠키 값을 X-XSRF-TOKEN 헤더에 전달한다. 로그인만 기존 CSRF 예외, 나머지 예외 추가 없음.
- 세션 없음/만료/정지 계정은 HTTP401, BM 권한·CSRF 거부는 HTTP403. 직접 서비스 호출의 관리자 맥락 없음은 ADMIN_SESSION_REQUIRED(403), DB 재검사 거부는 ADMIN_ACCESS_DENIED(403).
- createdByAdminId/updatedByAdminId는 실제 관리자 ID. legacyActorHistory=true인 과거 생성자의 admin ID는 null일 수 있다. 내부 DTO를 앱 공개 피드에 쓰지 않는다.

## 세션·회수·경합 경계

- 기존 Redis AdminSessionStore의 생성/touch/절대 만료/삭제를 재사용한다. 현재 설정 제안 기본값 idle30m, absolute8h, 로그인 실패5회/잠금15m는 BE-071 설정을 그대로 유지하며 새 확정 정책으로 바꾸지 않는다.
- 필터가 요청 진입 시 세션을 확인한다. 이미 로그아웃/만료된 쿠키는 재사용 불가.
- 가드 진입 전에 계정 정지/권한 회수가 커밋됐으면 이미 읽은 JPA principal/계정이 있어도 거부한다.
- 잠금 순서: admin_account → admin_account_permission(BM) → business_account → presale_campaign.
- 계정과 BM grant는 FOR UPDATE로 보호한다. 권한 삭제만 계정 잠금 없이 수행돼도 grant 행 잠금이 경합을 보호한다.
- 관리자 상태·권한 관리 코드를 추가할 때도 이 잠금 순서를 지킨다. 세션 전역 일괄 취소 기능은 이번 변경에 새로 추가하지 않는다.
- 가드를 통과한 진행 중 작업은 DB 트랜잭션 경계에서 완료한다. 뒤늦은 로그아웃/회수로 이미 승인된 작업을 소급 취소하지 않는다.

## 보존·배포

- V55는 새 admin FK를 확장하고 과거 member FK/값/소재/감사를 유지한다. 재귀속·가짜 계정·자동 grant·repair/초기화 없음.
- 신규 생성/audit/revision actor는 admin만, 과거 actor는 member만. legacy row 수정 시 과거 member updater와 최신 admin updater가 함께 남을 수 있다.
- 환경별 Flyway 이력·체크섬/미적용 번호·백업/롤백 계획을 확인한 뒤 담당자가 별도로 배포한다. 이 작업은 운영 DB/계정/비밀 설정을 변경하지 않는다.
- 로컬 통합 테스트는 실제 로그인 컨트롤러/서비스/store/filter/guard/CSRF를 사용하며 Redis transport만 TTL 대역으로 격리한다. PostgreSQL에서도 같은 로그인 흐름과 FK/잠금/업그레이드를 검증한다.
- 운영 도메인 CORS/origin/HTTPS와 실제 관리자 권한·감사 이력은 배포 후 담당자와 최종 확인한다. 테스트 통과가 운영 개방이나 실제 광고 게시 완료를 뜻하지 않는다.
