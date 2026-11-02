# FE-023 Presale Inquiry Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Native execution, one fresh whole-branch review at the end.

**Goal:** Finish existing FE-023 consent-based consultation flow without enabling live delivery.
**Architecture:** Server-resolved campaign terms → screen-local session controller → existing idempotent inquiry POST. Existing RN styles and public detail route retained.
**Tech Stack:** React Native/Expo, TypeScript, Node test runner, Spring/JDBC, MockMvc/PostgreSQL.
**Spec:** docs/superpowers/specs/2026-11-02-presale-inquiry-design.md

## Global Constraints
- Existing 5SP, same assignee. Scope is FE-023 residual only. No new issue/schema/production activation or commercial policy decision.
- App JWT only, authenticatedFetch expectedSessionVersion, no-store/credentials omit, no automatic POST retries.
- Contact in screen memory only; no Query cache/URL/telemetry/storage; clear on lifecycle exit/success.
- Ambiguous submission: same UUID/exact frozen payload explicit retry; coalesce double taps.
- Preserve existing detail/official link/gallery UI; success means received, not delivered/completed.

## Review Focus
- Terms/recipient changed after consent must not send to a different business silently.
- Unknown POST result must not create a new UUID or falsely claim delivery/success.
- Blur/background/logout or rapid reopen must clear contacts and ignore old responses.
- CTA must respect live campaign/session state, core gating and existing detail refresh.
- Client clicks must not fabricate server inquiry conversion or leak contact data.

### Task 1: Server-resolved terms and screen-local inquiry controller
**Files:** backend InquiryWorkflowController/Service; new frontend `presaleInquiry.ts`, `presaleInquiry.test.mjs`; backend `PresaleInquiryHttpPostgresTest.java` or focused existing workflow tests.
**Interfaces:** `presaleTerms(long campaignId)` returns existing terms plus kind/resourceId; `createPresaleInquirySession({campaignId,sessionVersion,transport,id,isCurrent})` exposes subscribe/getSnapshot/load/update/submit/retry/dispose, no external persistence.
- [ ] Write missing-controller/model RED tests; compare literal recipient/payload/UUID/result/abort outcomes via real model/local HTTP, no copied component logic.
- [ ] Implement exact-target terms validation, local contact consent state, refresh-before-submit, single-flight idempotent submission/recheck, stale/abort guards and safe messages. Prove focused GREEN.
- [ ] Add real authenticated PG HTTP owner/eligibility/consent/replay tests, prove RED then minimal backend extension GREEN. Preserve original API/tests.
- [ ] Commit locally with Jira key and ledger evidence.

### Task 2: RN sheet, production route, UI/telemetry and documentation
**Files:** new `PresaleInquirySheet.tsx`; existing PresaleDetailScene and `app/(app)/presale/[id].tsx`; model/component runtime tests; package.json test command; docs API/requirements/review.
**Interfaces:** sheet consumes Task1 controller and screen activity/session; detail scene `onRequestInquiry?`; route owns sheet visibility/current guard, closes on blur/background/session/campaign invalidation; official open callback records consent-gated AD_CLICK only.
- [ ] Write real action-wiring/component behavior RED tests, implement matching existing style sheet/CTA and lifecycle integration, prove GREEN.
- [ ] Run frontend full npm test/typecheck/targeted eslint, actual local component rendering and route/session HTTP flows; backend focused PG + normal tests for changed boundary.
- [ ] Commit and one fresh whole-branch review. Important findings get one RED→GREEN fix pass, then all relevant suites green. Record exact evidence and remaining external-only gates.
- [ ] Final docs/Jira evidence; keep local branch. Completed code push/MR on separate request.

Expected verification: all frontend tests and typecheck pass; no new lint errors; selected PG tests zero skipped/failures; no original migration changes. Use elevated local HTTP execution because sandbox loopback EACCES is a known environmental restriction, not a product bug.
