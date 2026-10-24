# BE-039·BE-044 ↔ BE-071 관리자 계정 통합 설계

Jira: S15P31F104-176 (BE-044 후속 통합), 관련 S15P31F104-170/211.
기준일: 2026-10-24. 기준 HEAD 582af1a, develop 0522482.
상태: 사용자 “그럼 진행해줘”로 인증·업체 경로·정상 통합 테스트 작업 승인.
본 문서의 구체적 이력 보존/응답 전환안은 2026-10-24 사용자 “ㅇㅇ”로 승인. 구현 방식은 기존 직접 구현 + 마지막 독립 리뷰 유지.
독립 builder check: nothing important left. 현재 추가로 사용자 판단이 필요한 미해결 질문 없음.

## 의도·성공 기준

기존 관리자 웹에 로그인한 BM 권한 관리자가 업체와 분양/미분양 캠페인을 관리할 수 있게 한다.
앱 로그인에는 관리자 능력을 부여하지 않고 기존 독립 admin_account·쿠키 세션·CSRF를 그대로 사용한다.
새 로그인/관리자 계정/운영 권한을 생성하지 않는다.
정상 관리자 세션 CRUD·검수와 로그아웃/만료/정지/권한 회수·앱 토큰 거부를 통합 테스트로 입증한다.

## 현재 차이와 범위

- BE-071은 AdminPrincipal.adminId와 admin_account/admin_account_permission을 사용한다.
- BE-039/044는 AdminSessionVerifier.requireVerifiedMemberId(), member/admin_member 및 member FK를 사용한다.
  운영 verifier가 없어 정상 관리자도 서비스에서 차단된다.
- 업체 /api/v1/admin/businesses는 BM 경로 밖이다. 캠페인 /api/v1/admin/bm/presale-campaigns는 이미 올바르다.
- 운영 DB의 V37 확인은 이전 시점의 읽기 전용 증거일 뿐 새 DB 적용 승인이나 모든 환경의 상태 증명이 아니다.
- 범위: 권한 가드/행위자 참조·DB 전환/업체 경로·DTO/테스트/문서. 공개 피드·앱 광고·결제·가격 정책은 제외.

## Approaches

사용자가 승인한 방향은 실제 관리자 계정 기준 통일이다. 기존 로그인은 재사용한다.

1. 채택 제안: 독립 admin_account를 실제 동작의 유일한 행위자로 사용하고 기존 member 이력은 보존한다.
   신규 관리자 FK 컬럼을 추가하며 과거 ID를 자동 매핑하지 않는다.
   앱 회원에 의존하지 않아 기존 정책과 맞는다. 컬럼/DTO/테스트 전환이 필요하다.
2. 비채택: 관리자↔앱 회원 매핑 테이블로 기존 member FK를 계속 사용한다.
   앱 회원 가입/탈퇴에 관리자 기능이 결합되고 매핑·권한 수명 정책이 추가된다. 독립 계정 취지와 맞지 않는다.
3. 금지: adminId 숫자를 memberId로 그대로 전달하거나 기존 컬럼을 같은 숫자로 재해석한다.
   우연히 같은 번호의 다른 사람에게 이력이 귀속될 수 있다.

1번의 확장형 보존 방식은 구현자 제안이며 사용자에게 기존 자료 삭제/재귀속 승인을 받았다고 간주하지 않는다.

## 인증·권한과 잠금

- 기존 BE-071 SecurityFilterChain/세션 필터가 만든 현재 요청의 검증된 AdminPrincipal을 사용한다.
  앱 JWT/헤더/body actorId/role 또는 요청 밖에 남은 상태를 신원 근거로 받지 않는다.
- 기존 member 기반 verifier 포트는 실제 관리자 ID를 반환하는 명확한 계약으로 교체한다.
  관리자 ID를 memberId라는 메서드/필드 이름에 넣지 않는다. 테스트 전용 대역을 운영에 배치하지 않는다.
- 서비스 경계에서 admin_account 존재/ACTIVE 및 현재 BM 권한을 DB에서 재확인한다.
  HTTP 필터 검사만 믿지 않으며 BM 권한이 없는 관리자도 직접 서비스 호출로 우회하지 못한다.
- 잠금 순서: admin_account 행 → 해당 BM 권한 행 → business_account → presale_campaign.
  관리자 행 잠금은 같은 관리자의 생성 재시도를 직렬화한다.
- 관리자 행과 BM 권한 행을 트랜잭션 동안 보호한다. 권한 컬렉션을 단순히 읽는 것만으로 회수 경합을 막았다고 주장하지 않는다.
  상태/권한 변경 경로가 생기면 같은 순서를 사용하도록 계약에 명시한다.
- 세션은 기존 필터가 요청 진입 시 검사한다. 그 시점에 만료/로그아웃된 세션은 거부.
  필터 통과 후 가드 전에 권한/상태가 회수되면 DB 재검사로 거부.
  가드 통과 후 시작된 DB 변경은 잠금 경계에서 일관되게 완료한다. 이미 승인되어 진행 중인 작업을 소급 취소하지 않는다.
- 쿠키 Secure/HttpOnly/SameSite, CSRF, 경로별 권한, 기존 로그인 제한은 약화하지 않는다.
  새 운영 계정 생성·기존 계정 권한 부여·설정 변경·키 발급은 하지 않는다.

## 데이터 전환 (제안: 확장형 보존)

기존 V48~V54 실행 SQL을 수정/삭제하지 않고 다음 미사용 Flyway 버전으로 추가한다.
현재 예상 V55이며 작성 직전 최신 develop 및 열린 MR과 재대조한다.
개발·검증 DB에서만 시험하며 운영 적용/repair/초기화는 별도 절차다.

- business_account, presale_campaign에 created_by_admin_id/updated_by_admin_id/deleted_by_admin_id를 추가,
  모두 admin_account를 FK로 참조한다.
- 기존 *_by_member_id 컬럼/FK와 값은 과거 기록으로 보존하며 자동 관리자 매핑·임의 기본 관리자·가짜 member를 만들지 않는다.
  새 admin 기반 행을 위해 legacy member NOT NULL 요구와 프로필/삭제 관련 CHECK를 호환 전환한다.
- 신규 생성은 실제 admin 컬럼을 채우고 legacy member 컬럼은 비운다. 과거 행은 기존 member 값만 가진다.
  생성 행위자는 admin 또는 legacy member 중 정확히 하나여야 한다.
- 과거 업체/캠페인을 새 관리자가 수정하면 이전 생성자/소재/감사는 그대로 두고 현재 수정 admin ID와 새 감사를 기록한다.
  과거 updated member 값은 전환 전 기록으로 보존되며 현재 admin 수정자와 혼동하지 않도록 문서화한다.
- 삭제 시각이 있으면 admin/legacy member 삭제 행위자가 정확히 하나 필요하고, 삭제 전에는 둘 다 비어야 한다.
- business_audit_log, presale_campaign_audit에 actor_admin_id를 추가하고 기존 actor_member_id를 보존.
  신규 감사는 admin ID만 저장, 과거 감사는 기존 member ID만 유지한다. 둘 중 정확히 하나 필수.
- presale_campaign_revision에 created_by_admin_id를 추가하고 기존 생성 member 값은 보존한다.
  과거 JSON 자료·검수 정보·revision 번호는 덮어쓰지 않는다.
- 신규 요청 유일성은 (created_by_admin_id, client_request_id). 기존 member 요청 유일성도 보존한다.
  같은 숫자의 admin/member라도 생성 재시도 키 공간을 공유하지 않는다.
- 과거 자료는 관리자 권한으로 조회/정리 가능하다. member 기반 생성 요청을 신규 admin 재시도로 매칭하지 않는다.
- 자료·소재·감사와 FK·UUID·rowVersion·상태를 보존하는 V54→신규 버전 업그레이드 테스트를 둔다.
  새 DB 전체 마이그레이션과 실제 PostgreSQL CHECK/FK/유일성/경합/감사 롤백도 검증한다.

## HTTP·DTO 계약

- 업체 새 기본 경로: /api/v1/admin/bm/businesses. 기존 /api/v1/admin/businesses를 권한 예외/alias로 허용하지 않는다.
- 캠페인 경로는 /api/v1/admin/bm/presale-campaigns 유지.
- 요청 body에 행위자 ID는 계속 받지 않는다. 기존 version/revision·사유·멱등성·검수·논리 삭제 계약을 유지한다.
- 응답은 createdByAdminId/updatedByAdminId로 실제 관리자 ID를 명확히 표현한다.
  기존 createdByMemberId/updatedByMemberId에 admin ID를 넣지 않는다.
  이 변경은 내부 관리자 계약의 변경이므로 FE-036용 API.md/연동 문서와 테스트를 함께 갱신한다.
- 과거 생성자의 admin ID는 null로 두고 legacyActorHistory=true를 제공한다.
  member ID와 admin ID의 “둘 다 될 수 있는 actorId” 필드를 만들지 않는다.
- 미인증/만료는 BE-071의 401, BM/CSRF 거부는 403. 서비스의 관리자 맥락 없음도 거부한다.
  기존 업체·캠페인의 400/404/409 규칙과 저장 원자성은 유지한다.
- APPROVED는 실제 게시가 아니다. externalDisplayEnabled와 eligibility.displayEligible는 계속 false다.
  노출 수·빈도·가격·과금·보관/중복/이의제기 기간은 팀 합의 필요를 유지한다.

## 검증과 기록

TDD로 먼저 실패를 확인하고 최소 구현 후 통합/전체 회귀를 돌린다.

- 실제 로그인 엔드포인트 → 쿠키/CSRF 발급 → 업체 생성·목록·수정·중지·삭제 → 캠페인 초안·검수 흐름.
  실제 AdminAuthService·AdminSessionStore의 생성/조회/만료/삭제 동작과 실제 필터/권한/가드를 사용한다.
  외부 Redis I/O만 테스트 대역 또는 격리 인스턴스로 대체할 수 있다. store.touch를 고정 성공시키는 목업을 정상 로그인 통합 증거로 쓰지 않는다.
  테스트에 사용하는 비밀번호·토큰은 가상 값, 운영 자격증명 사용 금지.
- 동일 숫자 member/admin 및 서로 다른 관리자 계정에서 실제 admin FK와 멱등성/감사 귀속 검증.
- 앱 JWT·X-Admin·본문 ID·BM 없는 관리자·로그아웃/만료·정지·권한 회수·CSRF 누락/불일치 거부.
- 이전 member-only 기록 업그레이드 후 보존, 신규 admin-only 저장, 과거 기록 수정 시 새 admin 감사 추가.
- 동시 생성 1행/1감사, stale version/revision 거부, 수정/검수/업체 중지 경합, 감사 실패 전체 롤백.
- 백엔드 전체 suite, 기존 업체/캠페인 PostgreSQL suite 및 신규 전환 통합 suite.
- API.md·ERD·BE-039/044 요구사항·admin-session-be071 계약·검증 기록 업데이트.
- 독립 최종 리뷰. 운영 배포/실제 계정 로그인 테스트는 수행한 것으로 표현하지 않는다.

## 진행 경계

현재 MR !41 브랜치를 재사용하고 새 작업 시작 커밋을 중복 생성하지 않는다.
담당자·SP·스프린트·Jira 상태를 임의 변경하지 않는다.
최종 푸시/MR 갱신 범위는 기존 사용자 지침에 따라 처리하되, Draft 해제/병합/Done/배포는 자동으로 하지 않는다.
필요한 정상 연동 테스트가 통과해도 실제 광고 게시가 완성됐다고 표현하지 않는다.

## 구현자에게 맡기는 사항

클래스·메서드의 명확한 admin 명칭, DTO의 legacy 표시 계산, 이력 컬럼을 설명하는 주석,
권한 행 잠금을 위한 최소 repository 모델/쿼리, 테스트 fixture와 고정 Clock 구성은 구현자가 정한다.
DB/HTTP 제약과 경합 결과를 바꾸는 정책은 임의 결정하지 않는다.
