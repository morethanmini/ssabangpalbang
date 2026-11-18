# FE-043 Fullscreen Photo Implementation Plan

> For agentic workers: superpowers:executing-plans, direct implementation + one final independent review. User approved local-first exception and requested feature directly.

**Goal:** Tap the presale photo to open a full-screen, swipeable viewer preserving the selected photo on close.
**Architecture:** Reuse opt-in SwipeGallery/PhotoPager, selected photo ID and failure state; add a native Modal with safe areas, black background, contain sizing. Recreate the inline pager on viewer visibility changes and initialize at the retained selection after layout, never per scroll counter update. This avoids web Modal focus restoration scrolling an old thumbnail back into view.
**Tech Stack:** Existing React Native/TypeScript/node:test, no new dependencies.
**Spec:** docs/superpowers/specs/2026-10-28-fe043-fullscreen-design.md

## Global Constraints

- Branch codex/S15P31F104-266-ad-photo-fullscreen, local base9444e11 and local kickoff123c299. Jira In Progress via normal transition. No remote code push, MR, deploy or latest-develop claim.
- User approved bypass of latest develop/kickoff push for this task only; reintegrate/test after connection recovery.
- Presale swipe gallery only; original listing default, public DISABLED/404, image validation/expiry and all policies unchanged. No pinch/storage/sharing/new dependency.

## Review Focus

- Opening photo2, swiping to1 then closing/reopening must preserve the visible ID and inline scroll position.
- Width changes and repeated open/close must not remount into the representative unexpectedly or snap while dragging.
- Failed/expired/replaced photos must not stay visible in a previously opened modal or produce a fake count.
- Native back and close affordance must close modal rather than leave stale viewer state or capture underlying navigation.
- Fullscreen must contain the whole image, not crop to thumbnail, and safe-area controls must remain reachable at320/390px.

## Task 1: Fullscreen presale viewer

**Files:** modify frontend/src/features/advertising/AdPhotoGallery.tsx, testUtils/componentContracts.mjs, adPhotos.test.mjs; docs/requirements/FE-043.md, contracts, review.
**Interfaces:** PhotoPager props height:number=190, fit:'cover'|'contain'='cover', onPhotoPress?:(photoId:string)=>void; SwipeGallery openPhoto/closeViewer/setActiveId handlers. Modal visibility belongs to same validated gallery lifecycle as inline, not global state.
1. Add failing tests of actual openPhoto(valid ID only), closeViewer, fullscreen/inline selection and modal/onRequestClose wiring, PhotoPager selected ID tap. Run focused adPhotos/presaleDetail/listingDetailMedia node tests: expected RED missing handlers/props.
2. Minimal opt-in fullscreen implementation, reuse measured pager with contain viewport height, safe close button and small count. Inline pager repositions on close using current photo only. Run focused tests: expected GREEN, existing listing/initial-position regressions unchanged.
3. Run full `npm test`, home7, typecheck, changed-file eslint: expected exit0. Browser actual tap/open/current page/swipe/close/reopen/resize/single/failed/empty and screenshot proof, no external navigation. Update requirement/UI contract/review docs.
4. Commit `feat(S15P31F104-266): 분양 사진 전체화면 뷰어`; task-done full frontend gate. Review-package9444e11..HEAD with one fresh reviewer, fix Important/Critical via RED→GREEN if any; archive ledger and preserve branch. Keep both265/266 non-Done pending integration.

## Task 2: User review — uncropped inline photos

**Superseded by user's final clarification:** Whole-photo contain applies only after opening fullscreen. Restore inline190px/cover, retaining fullscreen contain/swipe/current selection. Task2 records the intermediate review, not the final inline specification.

**User refinement:** Both portrait and landscape photos must show the whole source rather than filling/cropping. A consistent fixed frame is acceptable. Keep fullscreen contain as implemented.
**Files:** same gallery/test utility/tests, requirements/contract/verification.
**Interfaces:** SwipeGallery passes PhotoPager explicit fit='contain', height=width*3/4; the parent uses aspectRatio4/3 so each inline page shares a stable frame. Legacy button gallery is unchanged.
1. Test actual inline pager props for contain and4:3 dimensions at320/390; expected RED missing contain/height.
2. Use a4:3 fixed-ratio frame with soft neutral background. Center/contain photo with blank space as needed, no stretch, no aspect-based cropping. Expected GREEN and unchanged selection/swipe behavior.
3. Actual component browser check portrait and landscape samples in inline and fullscreen. Full npm test/home/type/lint gate exit0. Commit fix with266 key, task-done, then resume the one interrupted final review on updated full range (not a second reviewer).
