# BE-074 → BE-075 본인확인 연결 계약

대상: S15P31F104-217(박재명) →218(이상민). 218 호출자는 `ResidenceApplicationService`(V109 `residence_application`, 2026-11-07): 제출·재제출 때 claim, 승인·반려 때 finalize, 취소·보완 기한 초과 때 cancel을 같은 트랜잭션에서 부른다. 본인확인 행이 없으면(복원) 승인을 막고 보완 사유 IDENTITY_REVERIFY로 새 본인확인을 받는다. 테스트용 임의 신청 ID를 받는 앱 API를 만들지 않는다.

## 앱

1. 별도 거주 인증 동의 후 `/identity-verifications/requests`에 RESIDENCY/동의 true/승인 문구 버전을 보낸다. 서버가 UUID와10분 기한을 발급한다. SDK에는 응답의 공개 store/channel/identityVerificationId만 사용한다. API Secret·암호키는 앱에 두지 않는다.
2. SDK 종료/redirect 결과는 참고 신호다. `/requests/{id}/complete`로 서버 재조회를 요청하고 VERIFIED를 확인한다. 클라이언트 이름/성공 여부/다른 회원 ID는 전송하지 않는다. TEST는 화면/데이터에 테스트로 표시하고 실제 거주 신청에 쓰지 않는다.
3. BE-075 제출 요청에는 서버 requestId를 연결하되 이름은 받지 않는다. 만료/취소/다른 회원/이미 다른 신청에 사용한 결과는409/404다.

## BE-075 내부 호출 (MANDATORY transaction)

`IdentityVerificationFlow.claimForResidence(memberId, requestId, applicationId)` → `Claim(requestId,applicationId,verifiedAt)`.

- **BE-075가** 신청 ID 생성·회원/신청 상태·증빙 소유권을 먼저 확인한다. 잠금 순서는 회원→신청→본인확인 요청으로 고정하고 `claimForResidence`와 신청 INSERT/UPDATE를 같은 Spring 트랜잭션에 둔다. 검증 이름은 반환/복사하지 않는다.
- LIVE/VERIFIED/기한 내/현재 회원만 소비 가능. 같은 신청의 재시도만 멱등이고, 다른 신청은 거부한다. 신청 저장이 실패하면 소비도 rollback된다. 아무 트랜잭션 없이 호출하면 실패한다.
- 검증한 신청이 승인·반려로 **확정**되는 같은 트랜잭션에서 `finalizeResidence(applicationId, decisionInstant)` 호출. 최초 확정 시각+30일을 사용하며 재호출로 기간을 연장하지 않는다. 보완 요청은 확정이 아니므로 이 메서드를 호출하지 않는다.
- 신청 취소/철회 트랜잭션에서는 `cancelResidence(applicationId)`로 이름을 즉시 지운다. 검증 실패/회수에 따른 실제 배지·리뷰 표시 처리는218의 책임이다.
- 확정/취소 hook은 신규 인증 API를 잠시 꺼도 계속 사용한다. storage 스위치를 끄면 파기도 멈추므로 기존 이름이 모두 파기되기 전에는 storage를 끄지 않는다.

## 심사 이름·원본 증빙

기존 지정 심사자 allowlist(`residence-evidence.reviewer-admin-ids`)와 관리자 REVIEW 세션/CSRF를 모두 충족해야 한다. name API의 requestId는 신청에 소비된 서버 ID만 사용한다. 이름은 no-store로 심사 화면에만 표시하고 브라우저 저장소·일반 프로필·리뷰·에러·분석 로그에 복사하지 않는다. 접근 기록 저장 실패 시 응답은 실패이며 이름을 받았다고 처리하지 않는다. 증빙 원본은 INF-007의 별도 저장소 규격을 그대로 사용한다.

## 출시 전 실제 확인

PortOne 실제 성공 응답/채널, 실제218 호출자·rollback·취소/심사 확정 연동, 처리방침·동의 버전·실계약 승인, 암호키/백업 복구 후 파기 절차를 검증해야 한다. 합성 PG/HTTP 테스트와 실제 인증·실거주 배지 출시를 구분한다. develop `5b32a8b7`의 기존 V103/V104/V105는 그대로 두고 본인확인 신규 SQL은 V106을 쓴다. 운영 적용 전 실제 DB 이력과 배포 순서를 별도 확인한다.

## 백업·복원 계약

- `identity_verification_request`는 임시 인증 저장소다. DB 백업에는 스키마만 남기고 행 전체(암호화 이름 포함)를 제외한다. 이름 없는 접근 감사는1년 정책대로 별도 유지한다.
- 복원하면 진행 중 거주 신청의 본인확인 연결이 없어질 수 있다. BE-075는 누락을 인증 성공으로 처리하지 말고 새 본인확인을 안내한다. 신청 테이블에서 이 임시 행에 복원 필수 FK를 만들지 않으며, 확정된 거주 배지는 신청의 검증 이력·결정 스냅샷으로 관리한다. 이름을 별도 신청 열에 복제하지 않는다.
- 운영 담당자는 외부 CD controller를 포함한 모든 덤프 생성 경로·기존 사본을 확인한 뒤에만 `backup-exclusion-verified=true`를 승인한다. 해당 확인·실제 운영 변경은 이번 로컬 구현에서 실행하지 않았다.
