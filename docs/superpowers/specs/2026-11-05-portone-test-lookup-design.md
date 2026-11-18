# BE-074 PortOne V2 테스트 서버 조회 설계

## 의도·범위

2026-11-05 사용자가 PortOne 테스트 채널·서버 API 시크릿을 준비하고 BE-074 진행을 요청했다. 같은 이슈 S15P31F104-217의 잔여 범위로 진행하고 신규 Task/SP를 만들지 않는다. 기존 착수 커밋/원격 push 및 In Progress를 재사용한다. !206·!200과 운영 설정은 수정하지 않는다.

실제 키를 사용한 개인정보 없는 연결 점검은 무인증 401 / 인증된 임의 미존재 ID 404 `IDENTITY_VERIFICATION_NOT_FOUND`를 확인했다. 이는 키의 조회 인증 확인이지 실제 본인확인 성공 검증이 아니다.

## 접근 비교·선택

- 선택: 기존 Java17/Spring RestClient와 IdentityVerificationProvider 포트에 **TEST 채널 전용 서버 조회 어댑터**를 추가한다. 프로토콜/오류/채널 바인딩을 지금 검증할 수 있고 기존 비출시 정책을 지킨다.
- 미선택: 지금 운영 시작·완료 API/실명 저장/배지까지 활성화. 실제 계약·TTL/재사용·영속 요청·심사 데이터 수명주기가 준비되지 않아 운영 인증을 잘못 열 수 있다.
- 미선택: SDK 성공 콜백만 신뢰. 클라이언트 위조/다른 회원의 결과 재사용을 막지 못한다.

## 정확한 경계

- `PortOneTestIdentityVerificationProvider`는 제공자 코드 `PORTONE_V2_TEST`, `lookup(String)`으로 기존 메타데이터 LookupResult를 만든다. VERIFIED 반환은 내부 테스트용 메타데이터일 뿐 회원 인증/거주 배지가 아니다.
- 상점 ID/테스트 채널 키/API Secret은 생성자 주입. 실제 값·기본 TTL·계약 금액을 Git에 넣지 않는다. Spring bean, profile/env 활성화, HTTP 시작/완료/콜백 경로를 추가하지 않는다. 기존 capabilities는 항상 DISABLED 유지.
- 고정 HTTPS `https://api.portone.io/identity-verifications/{id}?storeId=...` GET만 사용. Authorization `PortOne <secret>`. 참조는 1~128자의 안전한 영숫자/underscore/hyphen만 허용. 임의 URL/경로/헤더 주입은 조회 전에 거부.
- TLS 기본 검증, redirect 금지, connect3초/read5초, 자동 재시도 없음. JSON 응답 최대64KiB. HTTP200/application-json만 파싱하며 모든 네트워크/오류 응답은 민감한 본문/예외 cause를 남기지 않고 FAILED.
- 응답 id 정확 일치, version V2, channel.type TEST, channel.key 설정 값 일치, pgProvider INICIS_UNIFIED를 모두 요구한다. 공식 응답에서 channel/key는 optional이지만 없는 결과는 안전하게 거부한다.
- READY→PENDING, FAILED→FAILED, VERIFIED는 유효한 requestedAt/verifiedAt 및 requestedAt≤verifiedAt를 요구해 SUCCEEDED. 알 수 없는 상태·중복 JSON key·trailing JSON·손상된/과대한 응답은 FAILED. 회원/현재시각/만료/종료 후 중복 판정은 기존 Attempt가 담당하며 운영 분산 replay를 대신하지 않는다.
- 개인 이름·생년월일·CI/DI·전화번호·PG 원문은 필요한 메타데이터 DTO에 매핑/저장/출력하지 않는다. HTTP로 받은 원문은 제한된 파싱 동안 메모리에만 있고 외부 예외/로그로 노출하지 않는다.

## 검증·남는 조건

TDD로 고정 요청/헤더, 정상 세 상태, 채널·id·version 불일치, 모호/악성 JSON, 네트워크/HTTP 오류·상한, 기존 Attempt와의 회원/시간/중복 차단, 실제 로컬 redirect 비추종, capabilities 비출시를 확인한다. 합성 테스트 값만 사용한다.

실제 사람의 본인확인 테스트는 수행하지 않는다. 실제 계약/동의·TTL/재사용·영속 회원 바인딩/다중 인스턴스 replay·이름 암호화/접근/파기·거주 신청 연결 및 실제 앱 흐름이 남아 전체 BE-074 Done은 아니다. 앱 UI·Flyway/ERD 물리 스키마·운영 설정을 변경하지 않는다.

## 근거

- https://developers.portone.io/api/schema/v2/openapi.json
- https://developers.portone.io/api/rest-v2/overview
- https://developers.portone.io/opi/ko/extra/identity-verification/readme-v2
- [기존 정책](../../requirements/PM-025.md), [BE-074](../../requirements/BE-074.md)
