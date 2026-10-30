# BE-018 검증 기록

- 기준: develop ba9d76b, 착수 be189b2, 2026-10-30.
- RED: 타입/원장/재조정 미구현 컴파일 실패 확인. 독립 리뷰 온보딩 오집계·만료/재시도 경쟁 회귀 2건 실패 확인 후 수정.
- GREEN: `gradlew test --tests '*ServiceMetrics*' postgresTest --tests '*ServiceMetrics*'` 성공(1m13s). 일반 5건(도메인 2·HTTP 3), PostgreSQL 8건. 합계 13건, 실패 0.
- 실제 로컬 Docker PostgreSQL(기존 Testcontainers 확장 이미지)에서 V1~V88 적용, 동의·철회·원본 재조정·중복 경쟁·만료 경쟁·KST 경계·탈퇴 파기 검증.
- 독립 리뷰 Important 온보딩 갱신 오집계 수정: V88 최초 완료 시각, 일반 프로필 변경 무관. Minor 만료 경쟁은 500 영향으로 Important 재평가 후 같은 회원 SKIP LOCKED 적용.
- `git diff --check`, `bash -n infra/cd/ops/retentioncheck.sh` 성공.
- 최종 통합 검증: 최신 develop `8871820` + BE-018/040/041 통합 `ccf3023`에서 `clean test postgresTest --tests '*BusinessPerformancePostgresTest' --tests '*ServiceMetricsPostgresTest' --tests '*InquiryWorkflowPostgresTest' --tests '*InquiryRecipientHttpPostgresTest'` 성공(14m58s). 일반 3,718건 중 3,681 통과·37 조건부 local 인프라 테스트 skip, PG 32/32 통과, 실패 0. 본인확인 기존 mock/차단 API 58건 포함. 이 브랜치 단독 전체 실행이 아니라 최종 스택의 회귀 증거다. 앞선 중단 실행은 증거로 사용하지 않음.
- 운영 서버·실 사용자·실광고·과금·배포 변경 없음.
- 운영 수집에 필요한 보존 기간·동의 버전 승인은 미정. 설정 전 기본 차단이며 코드 테스트 성공과 운영 출시를 구분한다.
- 정리 배치 기본 off와 수집 gate 연동을 별도 보완. BE-040을 포함하지 않는 독립 BE-018 브랜치에서 V1~V88 및 대상 13건을 다시 실행해 성공(2m6s). 실제 BM 쿠키·권한 회수 교차 검증은 BE-040 통합 테스트 3건의 별도 증거를 참고한다.
