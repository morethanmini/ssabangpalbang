# Flyway Pre-merge Guard Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** Catch unsafe Flyway changes locally and in an independently trusted F104 MR gate before they can block CD.

**Architecture:** A standard-library Python snapshot/policy checker consumes Git blobs and a protected approval list. A trusted Jenkins adapter invokes it without executing MR code and records a migration-only GitLab status. An operator-only review entrypoint makes exact MR blobs eligible for the existing CD approval mechanism.

**Tech Stack:** Python 3.10+, Git CLI, pytest 8.x for tests, Jenkins, GitLab REST API.

**Spec:** `docs/superpowers/specs/2026-11-02-flyway-premerge-guard-design.md`

## Global Constraints

- Only F104 project 1456075, same-project MRs targeting develop.
- Existing migration bytes/modes/paths and existing production controller remain unchanged.
- No DB execution, automatic review approval, broad-token creation, production queue writes, app deployment, MR merge, or changes to other projects.
- Guard executable is Python 3.10+ standard library; pytest is test-only.
- Use protected exact-byte approval records; no MR-supplied code or approvals.
- Keep OPS-CICD-003/278 ownership and full-build scope unchanged.

## Review Focus

- Equal Flyway versions with different spellings; test aliases explicitly.
- Comment/string/dollar delimiters and malformed input; reject ambiguity without looping or leaking SQL.
- A valid hash beside forbidden SQL; review cannot bypass shape/additive checks.
- Source/target/ref changed during verification; never publish stale success.
- Network redirects/auth failures or an unavailable protected review source; fail closed, never expose tokens or leave a false success.

### Task 1: Immutable Git snapshots and SQL/review policy

**Files:**
- Create: `infra/cd/migration_guard.py`
- Create: `infra/cd/migration_sql_policy.py`
- Test: `infra/cd/test_migration_guard.py`, `infra/cd/test_migration_sql_policy.py`
- Existing reference: `infra/cd/flyway_history_gate.py`, `infra/cd/patch_controller.py` (do not weaken).

**Interfaces:**
- `check_snapshots(base: dict[str, bytes], head: dict[str, bytes], reviewed: set[str]) -> list[Finding]` returns stable codes/paths/hashes, not raw SQL.
- `load_git_snapshot(repo: Path, ref: str) -> tuple[str, dict[str, bytes]]` validates the commit, regular file modes and bounded input sizes.
- CLI: `python infra/cd/migration_guard.py --repo . --base origin/develop --head HEAD [--reviews PATH]` exits 0=PASS, 1=BLOCKED, 2=ERROR. Local supplied review records are explicitly advisory; strict CI validates protected ownership/path.
- `inspect_sql(sql: str, reviewed: bool) -> list[str]` conservatively enforces the CD-compatible trigger exception.

- [x] Write fixtures/tests first: unchanged/additive pass; modified/deleted/renamed/mode/symlink/alias/old versions/unsupported files fail; nonexistent base errors; literal/comment keywords do not become statements; malformed tokens fail; V97-like exact review passes and changed bytes/DO/DML still fail.
- [x] Run new tests and observe intended missing-implementation failures; retain output in this plan's workspace.
- [x] Implement minimal snapshot/lexer/policy/checker APIs and actionable non-secret CLI reporting.
- [x] Run new tests plus existing `test_flyway_history_gate.py` and `test_patch_controller.py`; all must pass.
- [x] Commit this task with the new Jira key; record RED/GREEN and interfaces in the ledger.

### Task 2: Operator review, local entrypoint and trusted MR/CI connection

**Files:**
- Create: `infra/cd/migration_mr_gate.py`
- Create: `infra/cd/export_migration_reviews.py`, `infra/cd/f104-migration-review-export.service`, `infra/cd/f104-migration-review-export.timer`
- Create: `infra/cd/ops/migration_review.py`
- Create: `infra/cd/Jenkinsfile.migration-guard`
- Create: `infra/cd/hooks/pre-push`
- Create: `docs/ops/FLYWAY_MIGRATION_GUARD.md`
- Modify: `.gitlab/merge_request_templates/Default.md` (append Flyway-specific evidence, preserve existing sections).
- Test: `infra/cd/test_migration_mr_gate.py`, `infra/cd/test_migration_operator_review.py`, `infra/cd/test_migration_review_snapshot.py`

**Interfaces:**
- Adapter consumes Task 1 APIs and exact source/target Git SHAs; no checkout/execution of MR scripts.
- `GitLabClient` uses the fixed HTTPS F104 API, environment credential, bounded pagination, no redirects and sanitized errors. Status context is `flyway-guard`; review/target/guard digests are part of freshness evidence.
- Operator CLI registers only an explicitly reviewed regular MR blob matching an expected SHA-256 in the root-owned list, after context/hash/policy validation; CI never calls the mutating registration path.
- Jenkins definition uses a protected installation, serial execution and timeout; no ready markers, production mounts, arbitrary branches, or whole-app builds. A protected public-hash input may be read without exposing credentials.
- Host root exports only its checked public review records every 30 seconds; a single root-owned JSON artifact expires after 90 seconds. This preserves host symlink/ownership checks without mounting `/etc` or giving Jenkins an SSH key. Missing/failed/stale exports block CI. The source-record digest, not the export timestamp, determines status freshness.

- [x] Write failure-first tests for stale/ref mismatch/API errors/redirects/untrusted review input; assert real HTTP protocol and state behavior using local fixtures, not source-text checks.
- [x] Implement the adapter, operator-only registration and optional local hook. Reuse existing credentials only if they satisfy required scopes; never silently mint or persist an account-wide token.
- [x] Run Task 1 + Task 2 tests, full `pytest infra/cd -q` and legacy backup/restore tests. Document any environment-dependent skips by name.
- [x] Exercise read-only F104 evaluation before live rollout. Install/activate only after protecting trusted code and satisfying credential boundaries; real PASS/FAIL + failed-MR rejection are required to claim enforcement. Otherwise record precisely what is still blocked, without setting Done.
- [x] Commit implementation/docs/tests; add evidence to S15P31F104-280. Keep completion code local until user requests push/MR, except the already-authorized kickoff push.

## Final gate

- [x] Independently review the whole branch against the spec and Review Focus; fix important findings with RED→GREEN evidence and rerun the entire scoped suite.
- [x] Confirm no `backend/src/main/resources/db/migration` file changed, no secrets were recorded, no unrelated Jira assignments/SP/sprints changed, and no production/CD controls were weakened.
- [x] Report executable verification separately from live enforcement; do not infer Done from a commit or MR alone.
