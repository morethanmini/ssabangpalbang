# BE-077 BM 문의 동의·수동 중계 상태 계약과 차단 API

- Jira: [S15P31F104-267](https://ssafy.atlassian.net/browse/S15P31F104-267)
- 담당: 박재명(jaemyungp47), 3SP, F104 S02(58953).
- 관련: BE-040/172의 독립 구현 선행, PM-018/169·BE-016/55 관련.
- 승인: 2026-10-28 설계·계획 및 분리 Task 생성/구현/테스트 범위 승인.
- 코드 기준: develop `24ed286`, 브랜치 `codex/S15P31F104-267-inquiry-foundation`.
- 보존·파기 계약: [DATA_RETENTION_INVENTORY.md](../privacy/DATA_RETENTION_INVENTORY.md) 5-3절(172). 기간 정본은 인벤토리이고, 172가 테이블을 만들 때 그 문서 6절 체크리스트를 같은 MR에서 처리한다.

## 구현 범위

1. `InquiryKind`: PRESALE / MOVING / INTERIOR / BROKER_LISTING.
2. `InquiryAgreement`: 양수 수신 업체 ID, 종류, 필수 동의 버전(공백만 불가/최대 100자), 동의 시각. 실제 동의 원문이나 개인정보 값은 저장하지 않는다.
3. `ManualInquiryState`: 네트워크·DB 없는 불변 전이 규칙. ACTIVE/CANCELLED/WITHDRAWN/EXPIRED, UNVERIFIED/REACHABLE/UNREACHABLE, NOT_DELIVERED/DELIVERED를 구분한다.
4. 앱 JWT 하위 `GET /api/v1/advertising/inquiries/capabilities`: 항상 비활성 상태 조회. 실제 접수 성공이 아니다.

## 상태 규칙·인수 조건

| 조건/행동 | 결과 |
| --- | --- |
| 최초 모델 생성 | ACTIVE / UNVERIFIED / NOT_DELIVERED |
| 동의 시각이 접수보다 미래, 시각 누락/역행 | 입력 거부, 입력 원문을 오류에 포함하지 않음 |
| 미확인 또는 연락 불가능 | 전달 거부, 미전달 상태라면 재확인 가능 |
| 확인 성공 | REACHABLE만 됨. 전달·업체 수락·유효 상담·과금으로 자동 전환 안 함 |
| 선택하지 않은 업체로 전달 | 거부 |
| 미전달 접수 +정확히 30일 이후 | 명시적 만료 실행 전이라도 확인·전달 거부 |
| 미전달 접수 +30일 이후 만료 | EXPIRED. 전달 완료 자료에는 이 만료 규칙 미적용 |
| 전달 후 취소/철회 | 전달 업체·시각 유지, 업체 삭제 후속 확인 필요로 표시 |
| 종료 후 확인·전달·다른 종료 상태 전환 | 거부. 같은 종료 동작 재요청은 원래 모델 유지 |

상태 이중 기록 방지는 실제 전송 멱등성/DB 고유 제약이 아니다. 모델의 합성 자료 테스트를 실제 개인정보 전달 테스트로 보고하지 않는다.

## HTTP 인수 조건

- 정상 앱 Bearer 인증: 200/no-store, `INQUIRY_CAPABILITIES_SUCCESS`.
- `availability=DISABLED`, 접수·전달·과금 플래그 모두 false.
- `deliveryMode=ADMIN_MANUAL`, `contactCheckMode=ADMIN_REACHABILITY_CHECK`, `unprocessedMaxDays=30`.
- 차단 이유 `DATA_LIFECYCLE_CONTRACT_PENDING`, `INTAKE_NOT_IMPLEMENTED`.
- 관리자 쿠키만 또는 미인증/잘못된 앱 토큰: 401. 임의 쿼리(빈 값·반복 포함): 400/COMMON_INVALID_REQUEST, 원문 미반영.
- 같은 경로 POST 미등록: 인증 후 405. 활성화 설정·우회 분기 없음.

## 이미 합의된 초기 제품 정책

- 사용자는 전화번호를 최종 재확인하고, 관리자가 연락 가능 여부 확인 후 선택·동의한 업체에 수동 전달한다.
- 초기 SMS·별도 본인인증 연동 없음. 연락 가능 확인을 본인인증이라고 표시하지 않는다.
- 공통 제공 항목은 표시 이름(실명 또는 닉네임)·휴대전화·상담 종류. 분양/중개는 문의한 단지·광고·매물 맥락, 이사/인테리어는 구 단위 희망 지역과 선택 일정.
- 상세 집 주소·동호수·GPS 이력·원본 임장 사진은 기본 제공하지 않는다. 찜/광고 클릭은 제공 동의가 아니다.
- 원본은 목적 달성 또는 취소·철회로 불필요해지면 삭제하고, 미처리는 최대 30일. 전달 완료만으로 목적 달성을 자동 판정하지 않는다.
- 업체 사본의 삭제 요청과 실제 삭제 확인을 구분한다.

## 미정·후속과 완료 경계

- 증빙 보존 항목/기간, 업체 수락·미응답 기준, 영업상 중복·이의제기 기간, 가격은 팀 합의 필요.
- BE-016 데이터/삭제/백업 계약과 함께 실제 문의 원본·증빙 저장, 삭제, 사용자 소유권, 전용 관리자 권한/CSRF, 현재 업체/광고 적격성, 동시 취소/전달, DB 영속 멱등성을 검증한다.
- 실제 접수·전달 API, SMS, 업체 포털, 관리자/앱 입력 화면, 업체 수락·유효성·정산, 실제 삭제 배치는 미구현이다.
- 이번에는 기존 광고 피드·문의 버튼·앱 UI·인증 public matcher·DB/Flyway·운영 설정을 변경하지 않는다.
- BE-077 완료는 위 기반 범위만 뜻한다. **BE-040 전체 담당/8SP/스프린트/미완료 상태는 유지**하며 전체 인수 검증 전 Done 처리하지 않는다.

## 설계·계획·검증

- [설계](../superpowers/specs/2026-10-28-bm-inquiry-foundation-design.md)
- [구현 계획](../superpowers/plans/2026-10-28-bm-inquiry-foundation.md)
- [검증 기록](../review/BM-INQUIRY-FOUNDATION_VERIFICATION.md)
