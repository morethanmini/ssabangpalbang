# Automatic Trigger Policy Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 검증 가능한 트리거 함수에 사람 승인 없이 동일한 MR/CD 자동 검사를 적용한다.

**Architecture:** 독립 표준-library 토큰/문법 모듈의 reducer를 MR 정책에서 호출하고, CD patch v5에 동일 소스를 내장한다. 보호 release의 모듈 검사·로드·digest를 확장한다.

**Tech Stack:** Python 3.10+, pytest, Git, 격리 Linux/Docker. 새 외부 dependency 없음.

**Spec:** ../specs/2026-11-05-automatic-trigger-policy-design.md

## Global Constraints

- 기존 !206/280 브랜치 재사용. 운영/CD 설치·권한·토큰·Jira 상태·!200/H1·migration SQL 변경 없음. 완료 코드 push는 별도 요청 전 하지 않는다.
- 자동 허용은 spec의 순수 트리거 부분집합만. 해시 승인으로 임의 본문을 우회하지 않는다.
- 현재 승인 export·MR 소스/target/pipeline 신선도, 백업·격리 복원·실제 Flyway 절차 유지.

## Review Focus

- 함수 본문 내부의 동적 SQL/서브쿼리/임의 호출이 리터럴·주석 뒤에 숨는 경우 → 거부.
- 함수 이름/schema·중복·트리거 연결이 어긋나는 경우 → 거부.
- 자동 함수/트리거만 있는 파일과 진짜 빈 파일 → 전자만 허용.
- 원래 CD 일반 SQL 정책·버전 검사와 자동 reducer의 연결 → 일반 SQL 및 이력 보호를 우회하지 않음.
- 새 모듈이 bootstrap/digest에 빠지거나 CD가 MR 경로 코드를 로드하는 경우 → 보호 경계 유지.

## Task 1: 순수 트리거 문법과 MR 정책

**Files:** 신규 infra/cd/trigger_sql_policy.py, test_automatic_trigger_policy.py; 수정 migration_sql_policy.py 및 기존 정책/guard 회귀.
**Interfaces:** reduce_automatic_triggers(sql: str) -> str | None: 검증된 함수·트리거만 제거한 원래 일반 SQL 반환, 미지원/잘못된 문법은 None. 실제 빈 입력은 빈 문자열을 반환하지만 호출자는 원본과의 차이로 유효한 자동 DDL 유무를 구분.

- [x] V76/V97 승인 없이 통과·함수/트리거 전용 파일·위험 본문 거부 테스트를 먼저 실행해 RED 확인.
- [x] 제한 토큰/재귀 문법·이름 연결 reducer 및 MR inspect_sql 연결 구현.
- [x] 관련 정책/버전 회귀 GREEN 및 기존 불변/중복/위험 SQL 차단 확인.

## Task 2: CD·보호 실행 계약 통합

**Files:** patch_controller.py(v5), Jenkinsfile.migration-guard, migration_mr_gate.py, test_migration_trusted_launch.py, 기존 CD differential tests.
**Interfaces:** CD patch가 공통 모듈의 원문을 보호된 컨트롤러에 내장. 기존 norm 생성 전에 원문을 reduce하고, 자동 DDL 전용 파일만 EMPTY_MIGRATION 예외 처리. 기존 검토 hash는 미지원 SQL 우회 불가.

- [x] 실제 검토 CD fixture에서 무승인 통과/위험 SQL 거부 테스트 RED.
- [x] patch v5와 새 모듈 lstat/source-only load/digest 연결.
- [x] 현재 bootstrap을 격리된 disposable /opt mount에서 실행하고 CD/MR 차등 회귀 GREEN.

## Task 3: 운영 문서·최종 회귀·독립 리뷰

**Files:** docs/ops/FLYWAY_MIGRATION_GUARD.md, FLYWAY_GUARD_REVIEW_20261102.md, 검증 기록.

- [x] 기존 사람 승인 설명과 function-only 제한을 현재 정책으로 갱신; live 적용 순서/기존 승인 이력/H1 한계 명시.
- [x] 격리 Linux 전체 infra/CD·백업/복원 회귀, git diff --check, migration 변경 없음 확인.
- [x] 새 독립 리뷰 후 중요 지적은 재현 RED→GREEN. 최종 검증한 파일만 로컬 커밋하며 push/서버 반영/Done은 하지 않는다.

## Ledger

- Base 268d8a68. 기존 격리 worktree fe020-ad-ui, 실제 F104 remote·브랜치 및 Jira280 In Progress 확인. 착수 commit/push 중복 생성하지 않음.
- Pre-flight: Task1 reducer를 Task2 CD가 동일 source로 소비하며 Task3 문서는 두 판정의 일치·한계를 기록한다.
- Ruling: 함수/트리거 쌍만 있는 유효 DDL은 자동 검사 후 허용 — 실제 빈 SQL은 계속 거부하며 기존 EMPTY_MIGRATION 예외를 유효한 자동 DDL에만 한정한다. 잘못 분류하면 빈 파일 통과 위험이 있으므로 MR/CD 차등 테스트로 고정한다.
- Ruling: 정적 문법 판정만으로 runtime dispatch를 승인하지 않음 — 독립 리뷰의 실제 PostgreSQL 재현에 따라 CD에 read-only catalog/정확한 tgfoid 검사를 추가한다. 현재 public schema·표준 타입/I/O 및 관련 callable/operator/cast 확실성만 허용하며 미지 확장은 실패한다. 비용은 무해한 사용자 확장도 자동 배포를 막을 수 있음이다. 표준 카탈로그와 배포 DDL 통제는 신뢰 전제로 명시한다.
- Task1 RED 40 failed/31 passed → MR parser51 passed. MR/CD 계약212 passed/1선택 fixture skip, 리터럴 remainder1건 RED→GREEN. 첫 전체317+백업24 통과.
- Final: Important3건(runtime dispatch, schema 혼용, transport 누락) 재현 후 한 번의 보완 pass. 관련96 passed 및 실제 PostgreSQL overload/operator/cast/type/trigger binding·원본 V76/V97 적용·실제 PrintOnly 패키지 검증 통과. 최종 전체 결과는 검증 문서에서 확인한다.
- Final: 현 소스 전체 infra/CD326 passed + 백업 복원24 passed =350건, 실패/skip0. PostgreSQL/패키지 최종 인자형 도구 재실행 PASS. migration diff 없음. 리뷰의 production/H1·범용 SQL/기존 CHECK/default 판단 보류는 검증 문서의 경계로 유지하며 과도한 안전성/운영 완료를 주장하지 않는다. Deferred minors 없음.
