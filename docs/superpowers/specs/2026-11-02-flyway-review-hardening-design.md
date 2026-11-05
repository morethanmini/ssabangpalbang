# Flyway MR !206 review hardening

User approved proceeding with the verified review findings. Continue S15P31F104-280 on its existing clean worktree/branch; no new Jira, kickoff, SP, assignment or sprint change.

## Intent and approach

Stop repeated identical failed statuses without weakening fresh verification, enforce the runtime trust boundary before importing release code, and make limitations and recovery operable. Keep the existing Python standard-library implementation and separate Jenkins job.

- M1: suppress an identical bot-owned failed verdict on the current pipeline only after actual snapshot/policy reevaluation and a fresh source/target/review/pipeline check. Unlike unconditional caching, changed verdicts, author, pipeline or inputs still write a new status.
- M4: an inline isolated-Python bootstrap in the trusted Jenkins definition validates the fixed release path, all ancestor directories and all four imported core modules (root owner, no group/world write, no symlink, correct regular/directory type) before exec. Do not rely on a checker loaded from the release it is meant to trust. Test the actual inline bootstrap as executable code.
- H1: coordinate option1 with Dani in the existing MR review thread; do not edit her 278 branch. Same source SHA/ref/current pipeline and trusted guard author must be checked before full-CI success. Presence of an old success is not liveness proof: require fresh trusted verification/health. End-to-end H1 remains pending until the owner implementation and scenario test are verified.
- M2/M3/M5/M6/M7: document stale-PASS limitations, completed-poll/export freshness checks, recovery/rollback, token rotation and review revocation; distinguish policy failure from worker failure. Confirmed observations are Developer+Maintainer merge access, GLOBAL secret credential, two executors. Permission narrowing, credential relocation, new nodes, merge-method changes, real alerts and bypass activation require separate operational decisions; no silent changes.
- Low: keep function+trigger-only rejection because actual reviewed CD rejects its empty reduced body. Add its differential regression and explain conservative filenames/placeholders/SQL policy, advisory locking, durable approvals and closed-MR fetch behavior.

## Boundaries and verification

No migration, production DB, existing CD controller, protected-branch rule, credential value/scope, node allocation or MR merge change. No automatic review approval/revocation or fail-open. Existing MR threads are replied to with evidence, not auto-resolved. Final code push and live guard installation remain separate from local remediation.

RED→GREEN tests for repeated failed verdicts and changed/provenance inputs; real isolated Linux permission/symlink/ancestor/isolated-launch tests; exact reviewed-controller differential test. Run the full infra/CD and backup/restore suite, then one independent final review. Keep the work incomplete where H1 or live rollout needs external evidence.
