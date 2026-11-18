# 2026-10-30 BE 순차 구현 최종 통합 검증

## 기준과 실제 결과

- 실제 저장소: `lab.ssafy.com/s15-final/S15P31F104`. Java17, Windows, Gradle, 로컬 Docker PostgreSQL Testcontainers.
- 최신 develop `8871820` + BE-018/040/041 로컬 통합 `ccf3023`. 이후 검증 문서만 변경하며 운영 코드/테스트/SQL은 동일하다.
- `clean`으로 브랜치 전환 전의 생성 클래스·복사 리소스를 제거한 후 실행. **BUILD SUCCESSFUL, 14m58s, 종료 코드 0.**

```text
gradlew clean test postgresTest
  --tests '*BusinessPerformancePostgresTest'
  --tests '*ServiceMetricsPostgresTest'
  --tests '*InquiryWorkflowPostgresTest'
  --tests '*InquiryRecipientHttpPostgresTest'
  --console=plain
```

`--tests`는 postgresTest에만 적용한다. 일반 test는 필터 없이 전체 실행하며 프로젝트 기본 제외 태그(postgres/stt-kafka-e2e/matching-eval)는 유지했다.

| 대상 | 통과 | skip | 실패 |
| --- | ---: | ---: | ---: |
| 일반 test, 491 suites / 3,718 cases | 3,681 | 37 | 0 |
| PostgreSQL, 4 suites / 32 cases | 32 | 0 | 0 |
| 합계 | **3,713** | **37** | **0** |

- skip 37건은 기존 `*LocalIntegrationTest`/`LocalInfrastructureConnectionTest`의 조건부 로컬 인프라 테스트다. 이를 통과로 세지 않는다. 선택형 STT Kafka 왕복·매칭 평가 전체를 실행한 것으로도 해석하지 않는다.
- 본인확인 기존 내부 모델 38건 + 차단 HTTP 20건 = **58/58 통과**, 운영 Provider/실제 본인확인 검증 아님.
- 새 PostgreSQL 테스트는 새 DB에 migration을 적용하고 실제 서비스·회원 잠금/멱등·파기·쿠키/CSRF/권한·현재 수신 소스·성과 귀속을 검증한다. 실제 제3자 제공/운영 DB 조작은 없다.
- 원 실행 로그: 자료 작업공간 `tmp/be4-full-validation.log`. XML/HTML: 해당 작업 트리 `backend/build/test-results/{test,postgresTest}` / `backend/build/reports/tests`.

## 브랜치와 병합 순서

1. `codex/S15P31F104-64-service-metrics` — BE-018, V88.
2. `codex/S15P31F104-172-inquiry-workflow` — BE-040, V89. BE-018 선행 포함.
3. `codex/S15P31F104-173-business-performance` — BE-041, V90. 앞의 두 업무 선행 포함.
4. BE-074는 별도 검증 기록 브랜치만 사용. 공식 제공자/계약 미정, mock-only 범위 유지, 전체 원 이슈 자동 Done MR 금지.

V88→V89→V90 순서다. 원격 전체 브랜치 점검 시 88 이상 충돌 없음. 기존 migration은 변경/삭제/번호 이동하지 않았다. 완료 코드 push·MR·원격 병합·배포는 이번 실행에서 하지 않았다.

## 구현 판단·운영 경계

- **지표:** 원문/임의 속성을 받지 않고 동의와 현재 회원 상태를 검증한다. 기존 사실은 60초/500건 재조정으로 복구해 기존 업무 트랜잭션 변경을 줄였다. 비용/한계: 실시간·회계 원장 아님. 다음 주기 전에 소스가 삭제되면 누락 가능.
- **문의:** 현재 승인된 선택 업체 1곳과 UUID/버전을 고정하고 원문은 AES-GCM 암호화한다. 실제 외부 발송 대신 관리자 수동 전달 사실만 기록한다. 비용/한계: 외부 전달과 서버 취소의 원자성을 보장하지 않으며 이미 전달한 사본은 실제 삭제 요청/확인이 별도로 필요하다.
- **성과:** 서버가 업체/소스를 해석하고 명시적 조회 전용 grant로 업체별 접근을 제한한다. 운영자는 계약 상대와 기존 회원의 연결을 직접 확인해야 한다. 앱이 사업자·자가/봇 제외 여부를 지정하지 못한다. 알려진 자동화 제외이지 모든 봇 탐지 보장은 아니다.
- **CTR:** 해당 기간의 유효 노출에 귀속된 클릭 기준이며 기간 내 클릭 수는 별도다. 늦은 노출은 비워진 이전 노출까지 연쇄 재귀속한다. 비용/한계: 귀속/중복 기간 비율 256 이하 설정만 허용하고 이상 상태는 부분 성공 대신 롤백한다. 더 큰 비율·과거 정책 변경 재판정은 별도 설계가 필요하다.
- **개인정보:** 동의 철회·탈퇴 파기·기간 만료가 원장과 집계에 재반영된다. 문의 업체 삭제 확인 전 최소 후속 증빙 보류의 상한/근거는 미정. 동의 문구·보관 기간·정리 허용·측정/귀속 기준이 승인되기 전 기본 차단을 유지한다.
- **없는 전환 소스:** 업체 수락/유효 상담은 정책 미정, 계약·청구·입금은 미구현 소스로 명시한다. 클릭을 계약/수익으로 만들거나 자동 과금하지 않는다.
- **본인확인:** 사용자 재확인에 따라 기존 mock만 검증했다. 실제 제공자 어댑터·서명/암호 검증·영속/분산 replay·식별정보 심사/파기·거주 신청 연동은 미완료다.

## 문서/완료 판정

API.md, ERD.md, 개인정보 보존 인벤토리, 업무별 요구사항·검증 기록을 갱신했다. 독립 리뷰에서 발견한 중요 사항은 실패 테스트로 재현 후 수정했으며 남긴 코드 리뷰 지적은 없다. 미정 운영 정책·제공자 조건은 구현 결함과 구분해 위에 기록했다.

세 구현의 병합 전까지 Jira는 In Progress 유지. BE-074는 mock 테스트 통과만으로 전체 완료하지 않는다. 테스트 성공은 운영 공개 승인·실광고 활성·실제 업체 전송·과금·배포를 뜻하지 않는다.
