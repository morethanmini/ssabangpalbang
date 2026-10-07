---
title: 'Generation spinner backend progress and visual correction'
type: 'feature'
created: '2026-08-04'
status: 'done'
baseline_commit: '68ce46f'
review_loop_iteration: 0
context:
  - 'AGENTS.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 체크리스트 생성 게이지는 실제 작업 상태와 무관한 850ms 타이머로 증가하며, 리포트 화면의 달 방향도 디자인 의도와 반대다. 체크리스트 스프라이트는 원본 프레임보다 크게 렌더링되고 고밀도 화면용 픽셀이 부족해 흐릿하게 보인다.

**Approach:** 기존 동기식 생성 응답은 유지하되 백엔드가 진행 단계를 별도 저장·조회하도록 하고, 프론트는 생성 요청 중 상태 API를 폴링해 게이지와 문구를 갱신한다. 달 이미지는 `scaleY: -1`로 세로 반전하며 스프라이트 에셋 자체는 이번 변경에서 수정하지 않는다.

## Boundaries & Constraints

**Always:** 기존 리포트 진행률 계약과 체크리스트 생성 응답 호환성을 유지한다. 체크리스트 퍼센트는 실제 백엔드 단계 전환으로만 변경한다. 동일 회원·동일 임장 세션의 중복 생성과 fallback 경로를 안전하게 처리한다. 원래 작업 폴더의 미커밋 변경은 건드리지 않는다.

**Ask First:** 체크리스트 생성 API를 비동기 작업 API로 변경하거나, 스프라이트 이미지 파일을 재생성·교체해야 하는 경우.

**Never:** 시간 경과만으로 진행률을 흉내 내지 않는다. 리포트 단계별 퍼센트를 변경하지 않는다. 체크리스트 생성 실패를 성공 또는 100%로 표시하지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|----------|---------------|----------------------------|----------------|
| 신규 생성 | 체크리스트 없음 | 준비 10 → 개인화 30 → AI 생성 55 → 결과 정리 80 → 저장 90 → 완료 100 | 생성 실패 시 폴링 중단 후 기존 오류 상태 표시 |
| fallback | 개인화 부족 또는 AI 장애 | 실행된 단계만 전진하고 fallback 저장 후 100 | 진행률 역행 없음 |
| 기존 체크리스트 | 동시 생성 또는 이미 생성됨 | 기존 결과 반환 및 완료 처리 | 중복 행 생성 없음 |
| 상태 지연 | POST 시작 직후 상태 행 미생성 | 프론트는 0%를 유지하고 다음 폴링 재시도 | 생성 요청 자체는 취소하지 않음 |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/service/ChecklistService.java` -- 접근 검증, 개인화, AI 생성, 저장의 실제 단계 경계.
- `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/controller/ChecklistController.java` -- 생성 및 진행 상태 HTTP 계약.
- `frontend/src/features/checklist/useChecklist.ts` -- 생성 요청 수명과 화면 상태 관리.
- `frontend/src/features/checklist/ChecklistSheet.tsx` -- 스피너에 진행률과 메시지 전달.
- `frontend/src/features/generation/GenerationSpinnerScreen.tsx` -- 게이지 표시와 달·스프라이트 렌더링.

## Tasks & Acceptance

**Execution:**
- [x] `backend/src/main/resources/db/migration/V29__add_checklist_generation_progress.sql` -- 세션·회원별 최신 생성 상태를 저장한다.
- [x] `backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/**` -- 단계 enum/저장소/서비스/응답 DTO와 상태 조회 API를 추가하고 실제 서비스 경계에서 상태를 갱신한다.
- [x] `backend/src/test/java/com/ssafy/ssabangpalbang/fieldvisit/**` -- 정상·fallback·기존 결과·실패·권한 경로를 검증한다.
- [x] `frontend/src/features/checklist/api/checklist.ts` -- 상태 조회 타입과 API 함수를 추가한다.
- [x] `frontend/src/features/checklist/useChecklist.ts` -- 생성 중 폴링하고 진행률·문구를 노출하며 완료/실패/언마운트 시 정리한다.
- [x] `frontend/src/features/checklist/ChecklistSheet.tsx` -- 백엔드 진행률을 스피너에 전달한다.
- [x] `frontend/src/features/generation/GenerationSpinnerScreen.tsx` -- 체크리스트 타이머 fallback을 제거하고 달을 세로 반전한다.

**Acceptance Criteria:**
- Given 신규 체크리스트 생성이 실행 중일 때, when 백엔드 단계가 변경되면, then 1초 이내에 게이지와 문구가 해당 단계값으로 전진한다.
- Given AI 호출이 fallback으로 전환될 때, when 결과가 저장되면, then 진행률은 역행하지 않고 완료된다.
- Given 리포트 스피너를 열었을 때, when 배경 천체가 렌더링되면, then 달만 세로 반전되고 태양과 궤도 동작은 유지된다.
- Given 체크리스트 스프라이트가 렌더링될 때, when 이번 변경을 적용해도, then 에셋과 프레임 순서는 변경되지 않는다.

## Spec Change Log

## Design Notes

체크리스트 생성은 현재 단일 동기식 POST 안에서 `접근 검증 → 기존 결과 확인 → 개인화 입력 조회 → AI/fallback 결정 → DB 저장`을 수행한다. POST 계약을 깨지 않고 별도 GET 상태 API를 폴링하면 실제 단계 표시가 가능하다. 진행 상태 쓰기는 생성 본 트랜잭션과 분리해 폴링 요청에서 즉시 관찰할 수 있어야 한다. 동시 요청은 클라이언트가 생성한 시도 ID로 상태 행과 폴링을 격리한다.

스프라이트 시트는 2205×3360px, 7×6 격자로 프레임당 315×560px이다. 현재 프레임 높이는 최대 640dp이고 단일 1x 에셋이므로 mdpi에서도 확대될 수 있으며, 고밀도 기기에서는 표시 픽셀 수가 원본 픽셀 수를 크게 초과한다. 비정수 sheet 크기/translate와 `resizeMode="stretch"` 재샘플링도 프레임 경계 블리딩과 흐림을 강화한다.

## Verification

**Commands:**
- `./gradlew test --tests '*Checklist*'` -- 체크리스트 백엔드 단위·컨트롤러 테스트 통과.
- `npm run typecheck` -- 변경 파일 오류는 없으나 기존 홈 아이콘 `require.context` 타입 오류 4건으로 전체 명령 실패.
- `npm run lint -- --no-cache` -- 오류 없이 통과(기존 미사용 변수 경고 2건).
- `prettier --check <변경 프론트 파일>` -- 통과.
- `./gradlew postgresTest --tests '*FieldVisitChecklistPostgresConstraintTest'` -- 기존 V27 빈 DB 마이그레이션 검증 오류로 V29 실행 전 중단.

**Manual checks (if no CLI):**
- 신규 생성에서 단계별 숫자가 실제 서버 단계에 맞춰 전진하고 완료 시 화면이 닫히는지 확인한다.
- 리포트 화면에서 달만 상하 반전됐는지 확인한다.

## Suggested Review Order

**백엔드 진행 상태 계약**

- 실제 생성 경계가 단계값을 올리는 전체 흐름의 진입점이다.
  [`ChecklistService.java:43`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/service/ChecklistService.java#L43)

- 시도별 상태 행이 동시 요청 간 덮어쓰기를 차단한다.
  [`V29__add_checklist_generation_progress.sql:1`](../../backend/src/main/resources/db/migration/V29__add_checklist_generation_progress.sql#L1)

- 원자적 UPSERT가 역행과 완료 후 실패 덮어쓰기를 막는다.
  [`ChecklistGenerationProgressRepository.java:11`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/repository/ChecklistGenerationProgressRepository.java#L11)

- 조회 서비스가 시도 ID에 해당하는 최신 단계만 반환한다.
  [`ChecklistGenerationProgressService.java:56`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/service/ChecklistGenerationProgressService.java#L56)

- 생성과 상태 조회가 동일 시도 헤더를 공유한다.
  [`ChecklistController.java:90`](../../backend/src/main/java/com/ssafy/ssabangpalbang/fieldvisit/controller/ChecklistController.java#L90)

**프론트 폴링과 화면 연결**

- 폴링 수명주기와 terminal 정리가 오래된 요청의 간섭을 막는다.
  [`useChecklist.ts:101`](../../frontend/src/features/checklist/useChecklist.ts#L101)

- API 계층이 생성 시도 ID로 POST와 GET을 연결한다.
  [`checklist.ts:153`](../../frontend/src/features/checklist/api/checklist.ts#L153)

- 체크리스트 시트가 실제 진행률과 문구를 스피너로 전달한다.
  [`ChecklistSheet.tsx:161`](../../frontend/src/features/checklist/ChecklistSheet.tsx#L161)

**스피너 시각 변경**

- 체크리스트 타이머를 제거하고 전달받은 퍼센트만 표시한다.
  [`GenerationSpinnerScreen.tsx:69`](../../frontend/src/features/generation/GenerationSpinnerScreen.tsx#L69)

- 리포트 달 이미지에만 세로 반전 transform을 적용한다.
  [`GenerationSpinnerScreen.tsx:294`](../../frontend/src/features/generation/GenerationSpinnerScreen.tsx#L294)

**회귀 검증**

- 정상·fallback·실패 단계 순서를 서비스 경계에서 검증한다.
  [`ChecklistServiceTest.java:167`](../../backend/src/test/java/com/ssafy/ssabangpalbang/fieldvisit/service/ChecklistServiceTest.java#L167)

- AI 실패 fallback도 55%를 거쳐 완료되는지 검증한다.
  [`ChecklistServiceTest.java:228`](../../backend/src/test/java/com/ssafy/ssabangpalbang/fieldvisit/service/ChecklistServiceTest.java#L228)

- PostgreSQL에서 시도 격리와 단조 증가를 검증한다.
  [`FieldVisitChecklistPostgresConstraintTest.java:333`](../../backend/src/test/java/com/ssafy/ssabangpalbang/fieldvisit/repository/FieldVisitChecklistPostgresConstraintTest.java#L333)
