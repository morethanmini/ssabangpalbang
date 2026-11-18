# BE-040·BE-041 문의 응답·유효성 잔여 구현

## 목적과 접근

기존 문의 원장과 관리자 수동 처리 API를 확장한다. 별도 업체 포털/자동 발송은 계약과 인증 범위를 늘리므로 제외하고, 화면 열람·기간 경과를 수락으로 간주하는 방식도 사용하지 않는다. 기존 업무의 잔여 범위이며 SP·담당·스프린트를 변경하거나 새 티켓을 만들지 않는다. 사용자의 자율 구현 지침에 따라 기존 Spring/JDBC·관리자 쿠키/CSRF·PostgreSQL 구조를 유지한다.

## 확정 기준

- `RECIPIENT_ACCEPT`, `RECIPIENT_REJECT`는 전달된 ACTIVE 문의의 PENDING 응답에만 가능. 관리자 명시 확인·동일 업체·최신 version·행동 UUID 필수. 서버 기록 시각을 사용하고 미응답 만료/자동 수락 없음.
- `REVIEW_VALID`는 수락·연락 가능·전달 완료·ACTIVE/COMPLETED 조건, 일치 업체, 현 승인 정책 버전, `duplicateChecked`·`exclusionsChecked` 확인을 모두 요구한다. `exclusionsChecked`는 지역/종류 일치 및 허위·내부 테스트 제외의 수동 검토 확인이다. 자동 중복 판정 기간/알고리즘은 만들지 않는다.
- `app.inquiry.qualification-enabled=false`, `qualification-policy-version` 미설정이 기본. 해당 버전은 중복 식별·기간/이의 처리 등 팀 승인 규칙을 가리켜야 하며 단순 임의 문자열이 운영 승인을 대신하지 않는다. 테스트의 synthetic 버전은 운영 정책이 아니다.
- `REVIEW_INVALID`의 사유는 DUPLICATE/FRAUDULENT/INTERNAL_TEST/REGION_OR_KIND_MISMATCH/CONTACT_UNREACHABLE. 계약 미성사만으로 무효 처리 불가. `DISPUTE`는 VALID 문의에 한해 허용, 즉시 과금 후보 제외. 분쟁 해소 후 VALID/INVALID 재심 가능.
- 거절은 INVALID/RECIPIENT_REJECTED로 기록. 취소·철회·만료·탈퇴 문의는 유효 후보 불가. 목적 달성은 계약 성사와 다르며 유효 판정을 자동 취소하지 않는다.
- `billingCandidate`는 현재 승인 정책과 일치하는 VALID이면서 수락/전달/연락 가능·ACTIVE/COMPLETED·활성 회원인 경우만 true. 과금 실행·청구·가격 확정은 아니며 `billingEnabled=false` 유지.
- 응답/심사 상태와 사유·정책 버전·시각을 원장에, 행동별 확인값을 기존 감사 이력에 저장. 평문 연락처·자유 사유/증빙 원문은 추가 수집하지 않는다. 기존 파기·업체 사본 삭제 후속을 유지한다.
- 수락/최초 유효 단계는 현재 지표 동의가 있을 때 같은 트랜잭션에서 안정 UUID 지표로 기록. 이후 무효/분쟁은 그때 발생한 이력 지표를 지우지 않으며 BE-041 현재 유효 집계와 구분한다.
- 회원 종료 요청에는 관리자 심사 필드를 허용하지 않는다. 최초 유효 지표는 첫 판정 시 한 번만 수집 시도하며 재심으로 미동의·철회·기간 만료 이전의 사실을 새로 수집하지 않는다. 최근 재심 시각 갱신은 현재 상태 집계에만 사용한다.

## BE-041 집계

실제 원장 시각으로 KST 날짜별 수락/거절/현재 유효/무효/분쟁을 집계한다. 유효 집계는 현재 VALID, ACTIVE/COMPLETED, 활성 회원, 현재 승인 정책 버전 일치 조건을 사용한다. 분쟁·철회 후 과거 날짜의 현재 유효 건수가 감소할 수 있으며 원장 기준 현재 상태 집계임을 명시한다. 계약·청구·입금은 실제 소스가 없어 NO_IMPLEMENTED_SOURCE 유지. 관리자 전체/명시적 업체 조회 권한 유지. 기존 관리자 성과 표에는 새 단계의 한글 표시만 연결한다(새 관리 화면 기능 추가 없음).

## 검증·배포 경계

기존 V1~V95 불변. 최신 remote migration 사용 현황을 확인한 새 V96만 추가. 실제 PG migration·권한 쿠키/CSRF HTTP·중복/동시성/철회/정책 미승인/정책 교체 회귀를 검증한다. 배포·실제 개인정보 전달·광고/지표 운영 활성화·실청구·MR 병합은 하지 않는다.
