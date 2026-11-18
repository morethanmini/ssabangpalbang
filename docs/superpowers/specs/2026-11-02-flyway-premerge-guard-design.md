# Flyway pre-merge guard design

Jira: S15P31F104-280 (OPS-FLYWAY-001), 박재명, 5SP, active S03.
User approved local + MR/CI checks and blocking unreviewed SQL before merge on 2026-11-02.

## Intent and incident

V97 was valid additive billing DDL with immutable-evidence trigger functions. It needed an exact-byte human review entry, but that requirement was discovered only after develop merged. The existing controller correctly stopped; SQL was reviewed, a 12,158,476-byte backup and isolated migration passed, 118 table counts were preserved, production reached V98, and Flyway validated 89 migrations. The change must move feedback earlier, not weaken that controller.

## Approaches

1. Local check only: small but developers can omit or bypass hooks. Rejected as the only gate.
2. Local + mandatory MR check: same rules everywhere, protected review input, clear failure before merge. User selected this.
3. Remove the SQL gate or auto-approve review hashes: defeats the protection. Excluded.

Use Python 3.10+ standard library for the executable guard. pytest is a development/test dependency only. Reuse Jenkins; F104 currently has no available GitLab Runner. Full application MR builds remain Dani's S15P31F104-278, not part of this ticket.

## Required behavior

- Compare Git blobs against the latest protected develop snapshot, not working-tree line endings or just merge-base. A base migration's path, mode, and bytes are immutable. Never rewrite, rename, delete, repair, baseline, clean, or apply migrations.
- Detect duplicate/equivalent versions (leading/trailing zero aliases included), lower/out-of-order additions, malformed SQL and unsupported repeatable/callback/nested/symlink migration files. No missing-base fallback.
- Check SQL policy only for new files. Already-on-develop historical SQL is not retroactively forced through today's additive policy.
- Conservatively classify new SQL; quoted literals/comments are not SQL commands. Dollar bodies/functions/triggers need review. A protected exact SHA-256 record permits only the body-only PL/pgSQL trigger functions and plain triggers the current CD permits. It never permits a DO block, arbitrary function, DML, DROP, or other forbidden SQL merely because a hash was registered.
- Report codes, escaped filenames, SHA-256, and the operational review command. Do not print SQL, credentials, or application data. Exit nonzero on blocked/error, never a misleading PASS.
- Local CLI and optional pre-push integration do no network mutation or DB access. Do not overwrite existing hooks or globally change Git configuration.
- MR verification executes a protected, reviewed installation of the guard, not code from the MR. Source files are input bytes only. Only F104 project 1456075, same-project MRs targeting develop, and validated commit SHAs are eligible. Forks/unknown refs fail closed.
- Jenkins migration-only verification is low-load, serialized, bounded, and isolated from F104-backend-ci/CD ready markers and production data. Publish an MR commit status and enforce failed/missing verification via F104 project merge checks. Existing full MR build work and other projects are untouched.
- A pre-merge review registration path must read the exact MR Git blob after an operator has reviewed it; the existing post-develop-only migreview path otherwise creates a deadlock. No automated reviewer impersonation or auto-approval.
- Status freshness depends on source SHA, target SHA, approved-list digest and guard release. Recheck on changed inputs; never mark a newer commit successful using an older result. Document residual races if the current GitLab tier cannot require merged-results/merge-train pipelines.

## Trust, rollout, boundaries

The existing root-owned `/etc/f104-reviewed-migrations.sha256` remains the approval authority. Never accept an MR-controlled copy. Its ownership/mode/symlink checks are mandatory in CI; a local supplied copy is advisory and cannot establish authority. Secrets stay in intended credential stores/environment and are not put into source, chat, scratch files or test fixtures.

Repository implementation, fixtures, Jenkins integration definition, operator review entrypoint, MR checklist, and guide are in scope. Enabling live checks requires a tested status-write credential and verification that the guard cannot enqueue production deployment. Do not silently create a broad token, take over OPS-CICD-003, merge an MR, or deploy app/DB changes. If a credential/approval boundary cannot be satisfied, finish the executable parts and record the exact remaining condition rather than claiming enforcement or Done.

## Verification

Real temporary Git repositories and CLI subprocesses cover immutable snapshots, equivalent versions, missing bases, symlinks and CLI exits. SQL fixtures cover V97-like triggers, protected approval changes and forbidden statements even after review. HTTP protocol fixtures cover GitLab status payloads, pagination, redirect refusal, stale SHAs and API failures without sending real notifications. Run the entire infra/CD suite plus legacy backup/restore guard tests. One final independent whole-branch review is required. Real CI rollout needs both PASS/FAIL evidence and a failed-MR merge rejection, without touching production business data.
