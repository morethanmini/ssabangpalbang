# BE-074 mock 회귀 검증 계획

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. 사용자 승인 범위 안에서 직접 순차 실행.

**Goal:** 제공자 미선정 상태에서 기존 내부 모델·차단 API의 안전 경계를 재검증하고 전체 완료와 구분한다.

**Architecture:** BE-078의 테스트 내부 mock과 순수 모델을 그대로 사용한다. 새 Provider/HTTP 인증 경로·DB·배지·운영 설정은 추가하지 않는다.

**Tech Stack:** Java17 / Spring Boot / JUnit. 다른 세 업무의 최종 통합 회귀는 실제 PostgreSQL Testcontainers 포함.

**Spec:** docs/requirements/BE-074.md, IDENTITY-VERIFICATION-PREPARATION.md, 사용자 2026-10-30 mock-only 확인.

## Global Constraints

- 실명·CI/DI·키·원본 증빙 수집 없음. 실제 인증/거주 인증은 미출시.
- 제공자·계약/비용·TTL/재사용은 미정 유지. 기존 구현 중복 작성 없음.
- 실제 제공자 검증 전 원 이슈 Done 금지. 완료 코드 푸시/MR/병합/배포 없음.

### Task 1: 기존 mock·차단 계약 및 최종 통합 검증

**Files:** 기존 IdentityVerificationAttemptTest·IdentityVerificationCapabilitiesHttpTest는 검증 대상(수정 예정 없음), docs/requirements/BE-074.md·docs/review/BE-074_VERIFICATION.md.

- [x] 원 이슈와 기존 코드/테스트·차단 경계 확인, 착수 브랜치 push와 In Progress 확인.
- [x] 제공자 미정 유지와 전체 완료에 남은 조건 문서화.
- [x] 최신 develop + BE-018/040/041 스택에서 clean 전체 test 및 신규 PostgreSQL 통합 회귀 실행.
- [x] 실제 결과·잔여 조건을 기록하고 로컬 커밋. 상태는 미완료 유지.
