# BE-041 검증 기록

- 기준: 최신 develop 4e13283에 BE-018/BE-040을 로컬 통합한 a44da4f. V88→V89→V90, 기존 적용 migration 변경 없음.
- RED: 성과 서비스 미구현, 늦은 노출 재귀속/지표 동의 철회 파기 2건, 독립 리뷰 4-event 연쇄 귀속 및 과도한 동기 설정 회귀 2건 실패 확인 후 수정.
- GREEN: `gradlew test --tests '*BusinessPerformance*' --tests '*ServiceMetrics*' --tests '*Inquiry*' postgresTest --tests '*BusinessPerformancePostgresTest' --tests '*ServiceMetricsPostgresTest' --tests '*InquiryWorkflowPostgresTest' --tests '*InquiryRecipientHttpPostgresTest'` 성공(3m20s). 일반 55 + PostgreSQL 32 = 87건, 실패 0.
- 실제 Spring 관리자 쿠키/CSRF·grant 부여/회수·앱 JWT 소유 범위·현재 승인 소스·자가 클릭·동의 철회 파기까지 실제 PostgreSQL 통합. 원문/운영 계정/외부 사업자 제공은 사용하지 않음.
- 테스트/알려진 자동화·낮은 가시성·중복 UUID/내용 충돌·자가 클릭·KST 자정·노출당 클릭 unique·CTR 50%/100%·노출 만료 연쇄 클릭 파기를 검증.
- 독립 리뷰 Important: 늦은 새 노출이 비운 옛 노출까지 재귀속 연쇄를 보완. 같은 4개 이벤트의 정상/지연 순서가 모두 2노출·2귀속클릭·100%가 되는 PG 회귀 GREEN. 현재 귀속 기간·비율≤256 보호 하에서 처리, 조용한 부분 성공 대신 이상 상태 503 롤백.
- `git diff --check`, `bash -n infra/cd/ops/retentioncheck.sh` 성공. 최신 develop `8871820` + 최종 통합 `ccf3023`에서 clean 전체 test와 네 PG 클래스 성공(14m58s): 일반 3,681 통과·조건부 local 인프라 37 skip, PostgreSQL 32 통과, 실패 0. 자세한 명령/경계는 [최종 통합 기록](BE-4_INTEGRATION_2026-10-30.md).
- 주의: 앱 보고 측정이며 완전한 부정 트래픽/실사용자 보증이 아님. 수집/기간/동의/측정 기준 미승인 기본 off. 금전 정산 원장·운영 grant·실광고 활성·배포 아님.
