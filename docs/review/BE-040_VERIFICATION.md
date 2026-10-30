# BE-040 검증 기록

- 후속 문의 지표 연결: 실제 업무 3단계/멱등·미동의/롤백 PG 회귀 2건 추가. RED 14건 중1 실패(원장0건) 재현 → 실제 행/안정 UUID 포트 연결 → 일반 Inquiry/ServiceMetrics 및 PG 3클래스 BUILD SUCCESSFUL(2m14s). 전체 test는 앱/관리자 연결 후 새 최종 통합으로 재실행한다. 운영 설정 변경·자동 외부 발송·신규 migration 없음.

- 기준: develop ba9d76b, BE-018 선행 로컬 통합 3815b34. 2026-10-30.
- RED: workflow 미구현, PG 시각/interval 추론 오류, 취소 확인/수신자·다음 날/새 동의 버전 재시도·존재하지 않는 구·탈퇴 즉시 차단·삭제 필요와 실제 요청 혼동을 실패 테스트로 재현.
- GREEN: `gradlew test --tests '*Inquiry*' --tests '*ServiceMetrics*' postgresTest --tests '*InquiryWorkflowPostgresTest' --tests '*ServiceMetricsPostgresTest' --tests '*InquiryRecipientHttpPostgresTest'` 성공(2m15s), 일반 52 + PG 23 = 75건, 실패 0.
- 추가 실세션 교차 검증: `postgresTest --tests '*InquiryRecipientHttpPostgresTest'` 성공(1m26s), 3건. 실제 관리자 로그인 쿠키·CSRF, BM 권한 회수, 연락처/지표 no-store, 원래 업체 불일치·현재 업체 중지·계약 만료·프로필 중지·공개 게이트 차단을 실제 서비스/DB로 검증. Redis 네트워크만 기존 메모리 fixture, 실제 사람/운영 업체/제3자 제공 없음.
- 원문 암호화·AAD 변조 거부, 문의 접수/행동 UUID 멱등·version·동시 취소/전달·타 회원 소유권·목적 달성/철회·계정 파기·증빙 만료/업체 삭제 미확인 보류 검증.
- 독립 리뷰 Important 4건 및 지역/안내 문구 개선 반영. 정리 플래그 기본 false, 수집에도 정리 허용 필요. 운영 설정 변경 없음.
- 프론트 탈퇴 안내 문구 `tsc --noEmit`·`eslint app/(app)/settings.tsx` 0, 변경 문서 diff check/운영 스크립트 bash 문법 검사 0.
- 최종 전체 회귀: 최신 develop `8871820` + 세 BE 통합 `ccf3023`에서 clean 후 일반 test와 네 PG 클래스 실행 성공(14m58s). 일반 3,681 통과·조건부 local 인프라 37 skip, PostgreSQL 32 통과, 실패 0. 실제 관리자 세션·문의 수신자 HTTP PG 테스트 4건(성과 권한 교차 회귀 포함). 이전 대상 75건 검증과 별도의 최종 스택 증거다. 운영 배포·실제 전송/수신·과금 검증 아님.
- 미정: 동의 문구, Q8 증빙 기간과 미확인 업체 삭제 증빙 보류 상한·근거, 가격/상업 중복/업체 수락. 키 교체는 기존 원본 재암호화/멱등 지문 전환 계획 없이는 하지 않는다.
