# BE-078 본인확인 제공자 연동 규격·서버 검증 기반과 차단 조회 API

- Jira: [S15P31F104-269](https://ssafy.atlassian.net/browse/S15P31F104-269).
- 담당: 박재명(jaemyungp47), 3SP, F104 S02(58953).
- 선행: PM-025/210·BE-017/56. 후속: 전체 BE-074/217 → BE-075/218·FE-038/219.
- 승인: 2026-10-28 설계·구현 계획. 기준 develop `91b2f3a`, 브랜치 `codex/S15P31F104-269-identity-verification-preparation`.

## 목적·확정 정책

- PM-025 #1에 따라 제공자를 지금 정하지 않고 어댑터 규격과 테스트 전용 목업까지만 준비한다. 실제 본인확인/거주 인증은 미출시.
- 본인확인은 거주 인증을 신청한 회원에게만 적용할 예정이다. 가입·탐색·스터디·일반 리뷰에는 강제하지 않는다.
- 본인확인은 신원을 확인하는 절차이며 아파트 거주 사실을 보증하지 않는다. 거주 증빙 심사는 별도다. 자체 SMS나 입력 이름도 공식 본인확인이 아니다.
- PM-025 #2: 심사 중 검증 이름은 암호화해 지정 심사 관리자만 접근하고, 심사 확정 후 30일에 증빙과 함께 파기한다. 이 정책은 유지하지만 이번 준비 단계는 이름 자체를 수집하지 않는다.

## 내부 모델·인수 조건

`IdentityVerificationProvider`는 제공자 코드/서버 조회 포트다. 결과는 제공자 코드·요청 참조·상태·완료 시각 메타데이터만 포함한다. 클라이언트 성공 여부를 받는 HTTP DTO나 실제 제공자 어댑터가 아니다.

| 상황 | 내부 검증 결과 |
| --- | --- |
| 최초 요청 | PENDING, 검증 완료 시각 없음 |
| 다른 회원·제공자 또는 제공자 없음 | 조회 전 거부, 원 PENDING 유지 |
| 다른 제공자/요청 참조·미확인/손상된 결과·조회 예외 | 성공 금지. 손상/불일치/예외는 FAILED |
| 제공자 PENDING | 성공 금지, 나중에 같은 모델에서 재조회 가능 |
| 제공자 FAILED/CANCELLED | 각각 FAILED/CANCELLED, 재검증 거부 |
| 명시 만료 시각과 정확히 같거나 이후 | EXPIRED, 조회 전 거부 |
| 완료 시각이 생성 전/검증 시각보다 미래/만료 이상 | FAILED |
| 유효한 서버 조회 메타데이터 | VERIFIED와 완료 시각 기록. 실제 회원/배지에는 반영하지 않음 |
| 검증 완료·실패·취소·만료 후 같은 모델 재검증 | 거부. 같은 인스턴스의 동시 검증도 한 번만 성공 |
| PENDING에서 취소 | CANCELLED. 종료 상태에 대한 취소는 false/상태 유지 |

생성/만료 시각은 명시 입력이며 기본 TTL을 만들지 않는다. 제공 시각은 향후 서버 어댑터 책임이며 사용자 입력을 받지 않는다. 오류/진단 문자열에 참조를 노출하지 않는다. 테스트 목업은 test 클래스 안에만 있다.

## 앱 조회 계약

- `GET /api/v1/identity-verifications/capabilities`, 앱 Bearer JWT 필수. 관리자 쿠키만으로 대체 불가.
- 항상 200/no-store와 `IDENTITY_VERIFICATION_CAPABILITIES_SUCCESS`.
- data: `availability=DISABLED`, `verificationEnabled=false`, `residencyVerificationEnabled=false`.
- blockedReasons: `PROVIDER_NOT_CONFIGURED`, `LIVE_VERIFICATION_NOT_IMPLEMENTED`, `RESIDENCY_VERIFICATION_NOT_RELEASED`.
- 모든 query는 400/COMMON_INVALID_REQUEST(빈 값·반복 포함), 쓰기 메서드는 인증 후 405.
- 인증 시작·완료·콜백·목업 성공 경로 없음. 운영 Provider/Attempt bean 없음. 쿼리/profile/환경변수로 성공 처리할 수 없음.

## 미정·후속·완료 경계

- 미정: 실제 제공자/서비스 계약·비용, 본인확인 TTL/결과 재사용 기간. 테스트의 10분은 합성 픽스처이며 정책이 아니다.
- 실제 제공자 인증/서버 응답 암호 검증, 영속/분산 replay 방지·재시작/다중 인스턴스 안전성, 실명 암호화·접근/파기, 실제 거주 증빙 연동은 미구현/미검증.
- 단일 객체의 상태 규칙만으로 실제 본인확인 토큰이나 인증 상태를 발급하지 않는다. 운영 공개에는 위 후속 관문과 정책 확인이 필요하다.
- 신규 entity/repository/DB/Flyway·회원/리뷰/거주 배지·앱 UI·운영 설정·배포 변경 없음.
- 이 준비 Task가 완료돼도 원 **BE-074(박재명·5SP·S03·To Do)는 전체 인수 전 완료하지 않는다.** 부분 MR은 신규 269 키만 자동 완료 대상으로 사용한다.
- **INF-004 In Progress 유지:** APK39 정적 검증과 달리 최신 core AAB·실기기 설치/로그인·업데이트/데이터 유지·OAuth/앱 링크/FCM 인수는 별도다.

## 근거·검증

- [PM-025](PM-025.md)
- [설계](../superpowers/specs/2026-10-28-identity-verification-preparation-design.md)
- [계획](../superpowers/plans/2026-10-28-identity-verification-preparation.md)
- [검증 기록](../review/IDENTITY-VERIFICATION-PREPARATION_VERIFICATION.md)
