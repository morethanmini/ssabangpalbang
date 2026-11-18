# FE-042 Swipe Polish Implementation Plan

> For agentic workers: use superpowers:executing-plans. Direct implementation + one final read-only review; user requested the exact UI correction, no further design questions.

**Goal:** Swipe the presale photos with a small bottom-right count and remove redundant lower copy.
**Architecture:** Opt-in shared gallery mode using native RN ScrollView, unchanged default listing mode. Pure offset-to-index helper; current photo selected by stable ID.
**Tech Stack:** Existing React Native/TypeScript/node:test; no dependencies.
**Spec:** docs/superpowers/specs/2026-10-28-fe042-swipe-polish-design.md

## Global Constraints

- Continue existing isolated branch codex/S15P31F104-265-presale-detail, actual Jira In Progress already verified. BASE1fff8ff, no new kickoff.
- Only presale opts into swipe; no DB/API/publication/policy changes, no final-code push/MR.
- Exact user copy cleanup, retain small ad identity and source/asOf; no legal-compliance certification.

## Review Focus

- Representative at nonzero index, width changes and image failure must not show the wrong counter/photo.
- Scroll updates must not force a snap mid-gesture or interfere with vertical page scrolling.
- Expired/all-failed/one photo states must not leave an invented count or broken control.
- No visible arrows in swipe mode; accessibility still navigates without a touch gesture.
- Only presale changes; listing behavior and public feed restrictions remain intact.

## Task 1: Presale swipe and copy refinement

**Files:** frontend/src/features/advertising/{AdPhotoGallery.tsx,adPhotos.ts,adPhotos.test.mjs,PresaleDetailScene.tsx,presaleDetail.test.mjs,testUtils/componentContracts.mjs}; docs/requirements/FE-042.md and contracts/review.
**Interfaces:** `galleryIndexForOffset(offset:number,width:number,count:number):number|null`; AdPhotoGallery optional `swipe?:boolean` defaultfalse, presale passes true. Actual scroll and accessibility callbacks use these calculations and validated available photos only.
1. Add failing offset/clamp/invalid inputs, real ScrollView callbacks/accessibility and presale mode tests. `node --test ...adPhotos.test.mjs ...presaleDetail.test.mjs` in frontend: expected RED missing helper/mode/handler.
2. Minimal native horizontal paging with measured width, image error fallbacks, counter overlay; keep original default mode. Remove presale lower advertiser/disclaimer blocks and put compact identity in header. Same focused tests expected GREEN.
3. Update requirement/contract/verification. `npm test`, home7, `npm run typecheck`, changed TS/TSX eslint: expected exit0. Browser390/320 and horizontal page change/empty/error states, screenshot proof. No external link opening.
4. Local commit `fix(S15P31F104-265): 분양 사진 스와이프·상세 문구 정리`; task-done full frontend gate, one final review of1fff8ff..HEAD, archive ledger, keep branch for later integration request.
