# BE-039 ↔ BE-071 관리자 세션 연동 계약

담당 경계: BE-039 박재명 / BE-071 이상민. Jira S15P31F104-170 / S15P31F104-211.

## 지금 적용되는 차단

BE-039은 관리자 로그인·세션 발급을 구현하지 않는다. 운영 코드에 AdminSessionVerifier 구현 빈이
없으므로 업체 API는 사용할 수 없다. 앱 JWT를 가진 관리자도 예외가 아니다.
기존 SecurityFilterChain이 인증 없는 요청은 401로 거부하고, 인증된 앱 요청이 서비스에 도달하더라도
ADMIN_SESSION_REQUIRED(403)로 거부한다. 이 경계를 느슨하게 하는 임시 헤더/role/프로필 설정은 없다.

## BE-071 제공 지점

`com.ssafy.ssabangpalbang.admin.security.AdminSessionVerifier` 인터페이스의
`Long requireVerifiedMemberId()`를 구현한 Spring 빈 **정확히 1개**를 제공한다.

- 현재 HTTP 요청의 서버 검증 완료 관리자 웹 세션에서 회원 ID를 가져온다.
- 일반 앱 토큰, 클라이언트 전달 ID·role·X-Admin 등은 관리자 인증 근거가 아니다.
- 만료·로그아웃·회수된 세션은 거부한다. 실패 시 BusinessException으로 인증 오류를 전달한다.
- null 또는 0 이하 ID는 BE-039에서 ADMIN_SESSION_REQUIRED로 차단한다.
- 세션 유효성 검증과 별개로 BE-039은 매 작업마다 ACTIVE 회원·deleted_at·admin_member를 확인한다.
- BE-039 컨트롤러/서비스는 외부에서 actor ID를 받지 않는다. 감사 행위자는 이 검증 결과다.
- 구현체는 요청 간 세션 정보를 공유하는 싱글턴 필드에 저장하지 않는다.

## 함께 연결해야 할 보안 설정

빈 등록만으로 운영 개방이 완료되지 않는다. BE-071에서 다음을 함께 구현·검증해야 한다.

1. 관리자 웹용 SecurityFilterChain/인증 필터와 /api/v1/admin/businesses 경로 보호.
2. 일반 JWT 필터가 관리자 인증을 덮어쓰지 않도록 체인 분리/순서 검증.
3. 쿠키를 선택할 경우 CSRF, SameSite/Secure/HttpOnly 및 CORS origin 제한.
4. bearer를 선택할 경우 관리자 전용 토큰의 audience/type·서명·만료·회수 검증.
5. 세션 회수/관리자 권한 회수와 진행 중 요청의 경계. 기존 DB 권한 잠금 순서는
   member → admin_member → business_account이므로 반대 순서의 잠금을 추가하지 않는다.

쿠키/토큰 방식, 세션 기간, 추가 인증 및 상세 관리자 역할 정책은 **팀 합의 필요**.
BE-039은 이를 임의 지정하지 않는다.

## 연결 검증 체크리스트

- 인증 없음·일반 사용자 앱 JWT·관리자 계정 앱 JWT 모두 거부.
- 정상 관리자 웹 세션만 CRUD/상태 변경/삭제 가능.
- 관리자 A의 세션과 B의 앱 토큰/요청 ID가 섞여도 앱/본문 ID가 감사 행위자가 되지 않음.
- 만료·로그아웃·세션 회수·DB 관리자 권한 회수·회원 탈퇴 시 거부.
- 적용한 인증 방식에 맞는 CSRF/CORS 및 세션 고정·토큰 혼동 테스트.
- 테스트 소스의 Mockito verifier는 테스트에만 사용. 이를 운영 빈으로 복사하지 않음.

실제 BE-071 세션 E2E가 통과하기 전에는 BE-039 전체 완료/운영 개방으로 간주하지 않는다.
