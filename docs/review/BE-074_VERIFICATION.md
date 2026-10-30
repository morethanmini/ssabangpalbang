# BE-074 mock-only 재검증 기록

- 2026-10-30 사용자 확인: 제공자/계약 미정, 기존 mock 검증까지만 유지.
- 브랜치 `codex/S15P31F104-217-identity-mock-verification`. 최신 develop `8871820` + 세 BE 구현을 로컬 통합한 `ccf3023`에서 clean 전체 회귀 성공. 이후 문서만 변경.
- 기존 `IdentityVerificationAttemptTest` **38/38**, `IdentityVerificationCapabilitiesHttpTest` **20/20**, 합계 **58/58 통과·실패/skip 0**. 기존 구현을 재작성하거나 새 운영 동작을 추가하지 않았다.
- 다른 회원/제공자/요청 참조, 손상 결과·예외, 완료/만료 경계, 실패·취소·중복·동시 검증과 진단 문자열 비노출을 확인했다. mock의 VERIFIED는 내부 테스트 인스턴스 상태다.
- JWT 필수·관리자 쿠키 대체 거부, 고정 DISABLED, query 활성화 거부, 쓰기 405, 시작/콜백/mock 성공 경로 404, Provider/Attempt bean 미등록을 HTTP 회귀로 확인했다.
- 전체 검증: 일반 3,681 통과·기존 조건부 local 인프라 37 skip, 신규 PG 32 통과, 실패 0(14m58s). [명령·환경·범위](BE-4_INTEGRATION_2026-10-30.md).
- 실제 제공자 암호/서명·운영 요청/결과·DB/분산 replay·실명 암호화/심사 접근/파기·거주 신청/배지 연동은 **미구현/미검증**. 제공자/계약·비용·TTL/재사용 정책은 미정이다.
- 운영 Provider·인증 완료 API·개인정보 수집·배포는 추가하지 않았다. **전체 BE-074는 In Progress 유지**, 검증 기록 브랜치의 부분 MR로 자동 Done시키지 않는다.
