# FE-041 Listing Detail Photos Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Preserve the approved direct implementation + one final independent review method. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Show registered listing photos on detail using the existing viewer, without activating public listings.
**Architecture:** Separate strict listing data from public detail media, retain verified listing/apartment linkage, pass that presentation through selection, and reuse AdPhotoGallery. Keep legacy single-image fallback separate from registered photo grants.
**Tech Stack:** Existing React Native/Expo/TypeScript, AdPhotoGallery/useAdPhotos, Node test runner; no new packages.
**Spec:** `docs/superpowers/specs/2026-10-27-fe041-listing-detail-photos-design.md`.

2026-10-28 approved execution: MR !93 is merged in develop53b76aa. This plan/spec were copied from the materials workspace into the new264 branch. Kickoff7ff5635 is pushed and actual Jira264 In Progress verified. The earlier planning-copy/To Do wording below is historical setup guidance.

## Global Constraints

- Jira S15P31F104-264 / FE-041 / 박재명 / 3SP / active S02. The issue stays To Do while its code prerequisite is unmerged.
- This is a materials-workspace planning copy. Copy into the new F104 branch after MR !93 is in develop; do not edit/push the existing241 branch for this work.
- Start branch `codex/S15P31F104-264-listing-detail-photos` from then-latest develop; kickoff commit → push → verify actual In Progress → implementation. Preserve original dirty worktrees.
- Detail top representative, previous/next, current/total; absent media means no frame/gap. Keep existing URL/expiry/error behavior and no fullscreen/zoom/swipe feature.
- Keep public DISABLED/404, auth/core/release boundaries; no schema/API/storage/upload/inquiry/billing/build/deploy change. Only264 is a future MR completion target.

## Review Focus

- A forged source ad or listing/apartment mismatch must not attach another property's media.
- All invalid/expired registered grants must not reappear through a legacy image fallback.
- A selected listing/photo order/representative/signed URL change must not reuse another listing's image/error state.
- Zero/one/multiple photos and missing representative IDs must preserve common viewer boundaries and absent-media layout.
- At320/390px, the gallery must not hide asking price/ad disclosure or restore removed controls; actual public route stays404.

### Task 1: Wire detail media, reuse the viewer and verify boundaries

**Files (paths relative to the actual F104 app repository):**
- Modify `frontend/src/features/advertising/listingModel.ts`: detail-only public presentation assembly.
- Modify `frontend/src/features/advertising/AdPreviewExperience.tsx`: retain selected item plus its own public media through existing navigation.
- Modify `frontend/src/features/advertising/ListingDetailScene.tsx`: existing gallery or single-image fallback before summary; no empty frame.
- Add `frontend/src/features/advertising/listingDetailMedia.test.mjs`; extend `testUtils/componentContracts.mjs` to exercise real selection/gallery prop expressions where needed; add test command to existing advertising script without deleting others.
- Reuse unchanged `AdPhotoGallery.tsx`, `adPhotos.ts`, `useAdPhotos.ts`. Change only if a reproduced bug is necessary for this accepted scope.
- Add/update app `docs/requirements/FE-041.md` and `docs/review/FE-041_VERIFICATION.md`; copy this spec/plan into the new branch.

**Interfaces:**
- Add `ListingDetailMedia = Pick<SponsoredContent, 'photos' | 'representativePhotoId' | 'imageUri' | 'imageSource'>`.
- Add `buildListingDetailPresentation(ad: SponsoredContent): { item: ListingCardModel; media: ListingDetailMedia } | null` beside existing listing assembly. Reuse `listingModelsFromSponsored` and `listingSponsoredCard` for link validation; copy only public media fields.
- `ListingDetailScene` consumes `{ item: ListingCardModel; media?: ListingDetailMedia; onBack: () => void }`. Existing item-only callers remain valid and show no empty photo area.
- `AdPhotoGallery` retains its existing `{photos: unknown; representativeId?: string|null; accessibilityLabel: string}` contract; use `media.representativePhotoId` for `representativeId`.

- [x] Confirm MR !93 code is in latest develop, no local changes are mixed, and new264 kickoff is pushed with actual Jira In Progress. Run baseline frontend tests/typecheck. Expected: clean baseline,0failures; otherwise report baseline failure before changing product code.
- [x] Write failing `listingDetailMedia.test.mjs` cases: matching LISTING411/apartment101 returns exact row and only its photos/representative/fallback; mismatched ID/apartment/category returns null; private extra metadata does not enter media; same money string survives. Run `node --test src/features/advertising/listingDetailMedia.test.mjs`. Expected: RED because the presentation function/wiring is absent, not environment/socket errors.
- [x] Write component-prop regressions before modifying selection/rendering: actual selection retains media; real detail gallery receives photos and representativeId; zero media renders no image region; 1/multiple/invalid/expired inputs use existing common behavior and cannot bypass it via fallback. Expected: concrete failed assertions against the pre-change source. Existing gallery unit tests pin index bounds, failures and expiry; do not claim untested native gestures.
- [x] Implement the presentation helper, selected presentation state and detail props. Render the existing gallery with a listing-specific key; legacy-only image uses existing image behavior with failure fallback and no invented multi-photo DTO. Do not mutate strict listing wire normalization or public endpoints.
- [x] Run focused new/detail/adPhotos tests. Expected: all GREEN, including target switches, first/last boundaries and no invalid/expired fallback bypass.
- [x] Run full `npm test`, `npm run typecheck`, changed TS/TSX/JS/MJS ESLint and `git diff --check` (lint paths must not be empty). Expected:0failure/error; previous194 is a baseline reference, not a substitute for a fresh count.
- [x] Build a clearly labeled isolated current-component preview. CUA verify320/390px: no photo/one/multiple, representative missing, previous/next counter and boundaries, source target change, image failure/expiry, retained price/ad disclosure, no removed controls. Controlled image transport fixtures may be used only in harness; do not relax production URL checks to show localhost images.
- [x] Record requirements/evidence and actual limits. One final independent whole-branch review, one TDD fix pass for Important/Critical; no re-review loop. Existing Java/API/schema are unchanged: run additional backend checks only if the implementation changes that boundary or finds a concrete regression.
- [x] Hand off tested work on264, leaving241/188/189/213 completion independent. Completion-code push/MR/merge/deploy follow the user's explicit authorization at that point; this request has approved the new task/design, not an operational release.

## Self-review / handoff

Spec coverage: representative, navigation/count, absence, failures/expiry and public boundary each map to a task step. Media field names match the common gallery through explicit representativePhotoId→representativeId mapping. The only added code responsibility is listing-detail presentation and UI consumption; no new gallery framework. Plan review and FE-040 merge are required before implementation.
