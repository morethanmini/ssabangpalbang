# Flyway Review Hardening Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Address MR !206's verified repeat-status, trust-boundary and operational-documentation findings without changing protected infrastructure policy.

**Architecture:** Fresh verdict computation remains authoritative. A trusted inline Jenkins bootstrap verifies the protected release before importing it. H1 is coordinated with its existing owner rather than duplicated.

**Tech Stack:** Python 3.10+ standard library, POSIX permissions, pytest, Jenkins/GitLab.

**Spec:** `docs/superpowers/specs/2026-11-02-flyway-review-hardening-design.md`

## Global Constraints

- Same Jira280/branch/MR206; no new kickoff, duplicate ticket or unrelated work changes.
- No SQL/DB/controller/permission/credential-scope/node/merge-method/live bypass mutations.
- No execution of MR-supplied guard code; no secret output or task-file persistence.
- H1 owner remains Dani/278; external coordination is not proof of implementation.
- No final code push or live guard upgrade without separate request; preserve existing review threads.

## Review Focus

- A matching failed status must not hide a changed snapshot, error code or bot author.
- A target, review or pipeline change during deduplication must never reuse stale evidence.
- Every trusted import and every writable/symlink ancestor must be rejected before execution.
- Python environment/current-directory injection must not override protected imports.
- Recovery instructions must never auto-disable security controls, approve SQL or revoke already-applied history.

### Task 1: Deduplicate fresh failed verdicts

**Files:** Modify `infra/cd/migration_mr_gate.py`; Test `infra/cd/test_migration_mr_gate.py`.

**Interfaces:** `evaluate_mr(...) -> GateResult` unchanged; only identical bot-owned current-pipeline status POSTs are suppressed after fresh validation.

- [ ] Add tests: identical failed twice has no second POST; different failure/author/pipeline/review snapshot posts again; reinspection and stale-input failures remain observable.
- [ ] Run new tests RED with existing real-Git/API-protocol fixtures.
- [ ] Compute expected verdict/description once and reuse success or failure only with fresh matching provenance and actual blob inspection.
- [ ] Run all adapter tests GREEN and commit with Jira280.

### Task 2: Trusted bootstrap, differential contract and operations handoff

**Files:** Modify `infra/cd/Jenkinsfile.migration-guard`, `infra/cd/migration_sql_policy.py` (explanatory comment only), `infra/cd/test_migration_sql_policy.py`, `.gitlab/merge_request_templates/Default.md`, `docs/ops/FLYWAY_MIGRATION_GUARD.md`; Create `infra/cd/test_migration_trusted_launch.py`, `docs/ops/FLYWAY_GUARD_REVIEW_20261102.md`.

**Interfaces:** Inline bootstrap accepts fixed release path, repo path and export path; execs isolated Python only after protection checks. Exact current SHA/pipeline/bot/fresh-verification integration contract is handed to Dani in the existing H1 thread.

- [ ] Write Linux subprocess tests for actual Jenkins inline payload: protected launch passes, writable file/directory/ancestor, symlink module/release/ancestor, wrong owner/path/missing module fail before marker execution; injected PYTHONPATH is ignored. Observe RED.
- [ ] Implement minimal inline bootstrap with fixed release root/40hex SHA and lstat checks on ancestors/four core files, isolated exec; run GREEN.
- [ ] Add function+trigger-only differential case against exact reviewed CD; both reject, with explicit reason comment.
- [ ] Expand runbook: monitoring freshness, retained-PASS caveat, controlled stop/recovery/rollback, separately approved bypass, token rotation/revocation, confirmed access/executors and deferred decisions; do not activate any procedure.
- [ ] Reply to H1 with agreed owner boundary and exact contract; record proof separately from pending external implementation.
- [ ] Run complete infra/CD + legacy backup/restore suite in isolated Linux, commit evidence/docs and update own Jira. No Done/resolve until end-to-end conditions are met.

## Final gate

- [ ] One independent review of this delta; fix Important/Critical findings with RED→GREEN and full-suite evidence.
- [ ] Report local implementation vs external H1 and live rollout distinctly; leave no implied automatic approval or deployment.
