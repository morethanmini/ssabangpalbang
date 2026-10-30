# BE-018 서비스 지표 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. 각 단계는 테스트 우선으로 실행한다.

**Goal:** 개인정보 원문을 받지 않는 동의 기반 이벤트 수집·삭제·관리 집계 제공.

**Architecture:** JDBC 원장과 (회원, 요청 UUID) 고유 제약으로 재전송을 제거한다. 사용자 행동과 서버 사실을 구분하고 관리자 BM 세션에서만 집계를 제공한다. 운영 수집은 보관 기간·동의 버전 승인 설정 전 기본 차단한다.

**Tech Stack:** Java 17 / Spring Boot / PostgreSQL / Flyway.

**Spec:** Jira S15P31F104-64, docs/privacy/DATA_RETENTION_INVENTORY.md, PM-002.

## Global Constraints

- 전화·GPS·이미지·질문 원문 및 자유 속성 없음. 광고 클릭·문의·계약·입금은 서로 다른 이벤트.
- 신규 V88만 추가. 기존 마이그레이션 불변. 운영 활성화·정책 확정·배포 제외.
- 미정 보존 기간을 임의 확정하지 않으며 기본 차단, 합성 테스트에서만 기간을 지정한다.

## Review Focus

- 같은 UUID의 본문 변경은 충돌이어야 한다.
- 동의 철회와 수집의 경합은 같은 회원 잠금으로 직렬화한다.
- 앱이 계약·입금을 위조하지 못해야 한다.
- 기간의 끝 경계는 제외하고 KST 일자를 사용한다.
- 탈퇴 파기는 원장·동의 행을 모두 제거한다.

### Task 1: 이벤트 원장과 HTTP 계약

**Files:** metrics 패키지, V88 migration, MemberDataPurgeRepository, docs/API.md·ERD.md.

**Interfaces:** recordClient(memberId, MetricRequest), recordServer(memberId, type, requestId), consent(memberId, version), revoke(memberId), summary(from,to).

- [x] 실패 테스트: 미동의 거부, 재시도 1건, UUID 충돌, 서버 이벤트 위조 거부, 철회 삭제, 기간 집계.
- [x] RED 확인: gradlew test --tests '*ServiceMetrics*'.
- [x] 최소 구현과 기존 업무 서비스 연결, 관리자 권한·no-store.
- [x] GREEN: 대상 테스트·PostgreSQL 동시성·전체 test(최종 통합 스택).
- [x] 문서와 검증 증거를 기록하고 커밋.
