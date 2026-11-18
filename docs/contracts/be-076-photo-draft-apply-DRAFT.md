# BE-076 사진 분석 초안·선택 항목 일괄 적용 API (초안)

- Jira: S15P31F104-236 [BE-076] (담당 박진우)
- 함께 쓰는 이슈: S15P31F104-40 [FE-006] 화면(박진우), S15P31F104-41 [AI-005] 항목 추천(박효정), S15P31F104-39 [AI-004] 사진 관찰(박진우), S15P31F104-42 [AI-006] 리포트 반영(박효정), S15P31F104-237 [QA-014]
- 상태: **1단계 구현됨(2026-10-29)**, **2단계(AI 분석 연결) 백엔드 구현(2026-10-30)**. AI 연결 방식은 2026-10-30 박효정 님과 합의했습니다(4장). 새 분석 단계는 설정 `PHOTO_DRAFT_ANALYSIS_ENABLED`(기본 꺼짐)로 켜며, 꺼져 있으면 지금처럼 초안이 바로 `READY`이고 추천은 빈 목록입니다.
- 마이그레이션: **V83** `V83__create_field_photo_draft.sql`(1단계), **V89** `V89__add_photo_draft_analysis.sql`(2단계: `photo_job.draft_id`, 관찰문 표). 윤다인(Dani) 님 확인 필요.

## 1. 흐름

```
사진 1장 촬영·업로드(FIELD_PHOTO)
  → [1] 초안 접수: 항목을 고르기 전, 지금 참여자·임장에 묶인 "사진 초안" 1건
  → (AI-004 관찰 → AI-005 항목 추천)  ※ 없거나 실패해도 사용자가 직접 항목을 고를 수 있음
  → [2] 초안 조회: 상태 + 항목별 제안(관찰문·이유·불확실성)
  → 사용자가 항목 선택·관찰문 수정
  → [3] 일괄 적용: 고른 항목마다 사진 연결 + 관찰문 기록 + (선택 시) 체크 완료를 한 트랜잭션으로
```

- AI는 기록·체크 상태를 직접 바꾸지 않습니다. 제안은 미확정이고, 확정은 [3]에서 사용자 요청으로만 합니다(AI-005 정책).
- 초안은 리포트 근거가 아닙니다. 리포트·누적본은 지금처럼 `field_record`만 봅니다.

## 2. API

모든 경로 앞에 `/api/v1/studies/{studyId}/field-visit`가 붙습니다. 권한은 기존 현장 기록 API와 같습니다(활성 회원, 이 스터디 임장의 참여자, 참여 종료 전).

### [1] 초안 접수 `POST /photo-drafts`

```json
{ "clientRequestId": "uuid", "photoFileId": 901 }
```

- `photoFileId`: 본인이 올린 `FIELD_PHOTO` 파일, 업로드 완료(기존 `FieldPhotoValidator` 기준).
- 멱등: 같은 `clientRequestId` + 같은 사진이면 기존 초안을 200으로 돌려줍니다. 같은 키에 다른 사진이면 400 `FIELD_RECORD_IDEMPOTENCY_KEY_REUSED`(기존 기록 API와 같음).
- 키가 달라도 같은 사진의 취소하지 않은 초안이 있으면 그 초안을 200으로 돌려줍니다. 같은 사진을 초안 두 개로 두 번 적용하지 않게 사진마다 활성 초안은 하나입니다.
- 응답 201: `{ draftId, status: "ANALYZING" | "READY", photoFileId, analysis, suggestionVersion, suggestions, appliedRecords, createdAt, appliedAt }`(조회 응답과 같은 모양)
  - AI-005가 아직 없으면 바로 `READY`이고 제안은 빈 목록입니다.

### [2] 초안 조회 `GET /photo-drafts/{draftId}`

```json
{
  "draftId": 31,
  "status": "READY",
  "suggestionVersion": "sha256-hex 또는 null",
  "analysis": { "state": "SUCCEEDED | FAILED | FALLBACK | NOT_RUN", "failCode": null },
  "suggestions": [
    {
      "observationId": "obs-1",
      "checklistItemId": 501,
      "observationText": "주차장 입구 바닥에 물이 고여 있음",
      "reason": "배수 상태 항목과 관련",
      "uncertainty": "LOW | MEDIUM | HIGH"
    }
  ],
  "appliedRecords": []
}
```

- 상태: `ANALYZING` → `READY` → `APPLIED`. 사용자가 취소하면 `CANCELED`.
- AI 실패는 `READY` + `analysis.state=FAILED`로 표시합니다. 확인되지 않은 기본 분류를 AI 성공처럼 보이지 않게 합니다(AI-005 AC).
- 본인 초안만 보입니다. 다른 사람·다른 임장 초안은 404로 숨깁니다.

### [3] 일괄 적용 `POST /photo-drafts/{draftId}/apply`

```json
{
  "applyRequestId": "uuid",
  "suggestionVersion": "조회 때 받은 값(제안을 썼을 때만)",
  "entries": [
    { "checklistItemId": 501, "observationText": "고친 관찰문", "observationId": "obs-1", "complete": true },
    { "checklistItemId": 517, "observationText": "직접 쓴 관찰문", "observationId": null, "complete": false }
  ]
}
```

한 트랜잭션에서 항목마다 다음을 합니다.

| 무엇 | 어떻게 |
| --- | --- |
| 사진 연결 | `PHOTO` 기록 1건(같은 `photo_file_id`). 사진 파일은 한 번만 저장 |
| 관찰문 | `TEXT` 기록 1건(`observationText`). 기존 메모는 덮어쓰지 않고 새로 추가 |
| 체크 완료 | `complete=true`면 완료. 이미 완료된 항목은 그대로(완료 시각 유지). `false`면 상태를 바꾸지 않음 |
| 출처 | 두 기록에 `source_photo_draft_id`(초안), `observationId`가 있으면 함께 저장 |

- **전부 아니면 전무:** 항목 하나라도 다음에 걸리면 400/409로 거절하고 아무것도 바꾸지 않습니다.
  - 본인·이 임장 체크리스트 항목이 아님, 같은 항목 중복, 빈 관찰문, 2000자 초과, 항목 50개 초과
  - 초안이 본인 것이 아님, `CANCELED`, 사진이 삭제됨, 임장 참여 종료, 권한 회수
  - `observationId`를 보냈는데 `suggestionVersion`이 지금 값과 다름(오래된 제안) → 409 `FIELD_PHOTO_DRAFT_STALE`
  - 비식별화 실패 사진(AI-002 단계가 생기면 적용)
- **멱등:**
  - 같은 `applyRequestId` + 같은 내용 → 처음 결과를 200으로 다시 줍니다.
  - 같은 `applyRequestId` + 다른 내용 → 409 `FIELD_PHOTO_DRAFT_APPLY_CONFLICT`
  - 이미 `APPLIED`인 초안에 새 `applyRequestId` → 409 `FIELD_PHOTO_DRAFT_ALREADY_APPLIED`(새로 만들지 않음). 이미 만든 기록은 초안 조회의 `appliedRecords`로 확인
  - 다른 초안에 이미 쓴 `applyRequestId` → 409 `FIELD_PHOTO_DRAFT_APPLY_CONFLICT`
  - 재요청 응답은 지금 상태를 보여 줍니다(그 사이 지운 기록은 빠지고, 완료를 풀었으면 `completed=false`)
  - 동시 요청은 초안 행 잠금(`SELECT ... FOR UPDATE`)으로 하나만 통과
- 응답 201: `{ draftId, status: "APPLIED", records: [{ checklistItemId, photoRecordId, textRecordId, completed }] }`
- 기존 API(항목별 사진/텍스트 기록, `PUT /checklist/answers`)는 그대로 둡니다.

### [4] 초안 취소 `DELETE /photo-drafts/{draftId}`

- `APPLIED`가 아니면 `CANCELED`. 파일 정리 시점은 아래 "합의할 것".

## 3. DB (V83 예정)

```sql
CREATE TABLE field_photo_draft (
    id                   BIGSERIAL PRIMARY KEY,
    session_id           BIGINT NOT NULL REFERENCES field_session(id),
    member_id            BIGINT NOT NULL REFERENCES member(id),
    photo_file_id        BIGINT NOT NULL REFERENCES file_meta(id),
    client_request_id    VARCHAR(100) NOT NULL UNIQUE,
    status               VARCHAR(20) NOT NULL,          -- ANALYZING, READY, APPLIED, CANCELED
    analysis_state       VARCHAR(20) NOT NULL,          -- NOT_RUN, SUCCEEDED, FAILED, FALLBACK
    analysis_fail_code   VARCHAR(100),
    suggestion_version   VARCHAR(64),
    apply_request_id     VARCHAR(100) UNIQUE,
    apply_fingerprint    VARCHAR(128),
    applied_at           TIMESTAMPTZ,
    canceled_at          TIMESTAMPTZ,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE field_photo_draft_suggestion (
    id                 BIGSERIAL PRIMARY KEY,
    draft_id           BIGINT NOT NULL REFERENCES field_photo_draft(id),
    observation_id     VARCHAR(50) NOT NULL,
    checklist_item_id  BIGINT NOT NULL REFERENCES checklist_item(id),
    observation_text   VARCHAR(2000) NOT NULL,
    reason             VARCHAR(500),
    uncertainty        VARCHAR(10) NOT NULL,
    display_order      INT NOT NULL,
    UNIQUE (draft_id, checklist_item_id)
);

ALTER TABLE field_record
    ADD COLUMN source_photo_draft_id BIGINT NULL REFERENCES field_photo_draft(id),
    ADD COLUMN source_observation_id VARCHAR(50) NULL;
```

- 되돌리기: 새 표 두 개와 새 열 두 개만 추가하므로, 롤백은 열·표 삭제로 끝납니다. 기존 행은 바꾸지 않습니다.
- `field_record.source_type`은 `TEXT`/`PHOTO` 그대로입니다(계약 보존).

## 4. AI 분석 연결 (2026-10-30 박효정 님과 합의)

### 흐름

```
[1] 초안 접수 (분석 켜짐이면 status=ANALYZING, analysis.state=RUNNING)
  → photo_job(draft_id, stage=OBSERVATION) 발행            ── AI-004: 사진을 보고 관찰문 작성
  → 결과 COMPLETED: 관찰문을 field_photo_draft_observation에 저장
  → photo_job(draft_id, stage=ITEM_SUGGESTION) 발행        ── AI-005: 관찰문을 후보 항목에 연결만
  → 결과 COMPLETED: 제안을 field_photo_draft_suggestion에 저장, suggestionVersion 계산
  → 초안 READY. 사용자가 확인하고 [3] 일괄 적용
```

- **GPU 연결(2026-11-02 변경):** GPU 서버는 EC2에서 들어오는 연결과 운영 Kafka를 쓸 수 없어, 관찰(OBSERVATION)은 Kafka가 아니라 **GPU 워커 폴링**입니다. 아래 "관찰 폴링 API"를 봅니다. 항목 추천(ITEM_SUGGESTION)은 EC2 AI 서버가 Kafka로 처리합니다(박효정 님 확인 필요).
- 기존 사진 작업 큐(BE-015)에 단계 두 개를 추가합니다. 접수 때는 작업만 등록하고 결과는 [2] 초안 조회로 받습니다. 앱은 `status=ANALYZING`인 동안 다시 조회합니다.
- `photo_job`은 기록(`field_record_id`)이나 초안(`draft_id`) 중 **하나에만** 연결합니다. 분석 단계(OBSERVATION·ITEM_SUGGESTION)는 초안에, 품질 점검(QUALITY_CHECK)은 기록에 연결합니다. 임시 현장 기록은 만들지 않습니다.
- **AI-004 관찰문 저장 위치:** 백엔드 DB `field_photo_draft_observation`(초안·관찰 ID별 관찰문). AI-005 요청은 이 표에서 만들어 보내므로, AI-005는 사진을 다시 받지 않습니다.
- 관찰문이 하나도 없으면 AI-005를 부르지 않고 `READY` + `SUCCEEDED` + 빈 제안입니다.
- AI는 제안만 하고 자동 선택하지 않습니다. 사용자가 적용한 것만 기록됩니다.

### Kafka 메시지 (schemaVersion 2)

토픽은 기존 `field-visit.photo-job.request.v1` / `result.v1`을 그대로 씁니다. **분석 단계만 `schemaVersion: 2`**이고, 품질 점검은 지금처럼 1입니다. 모르는 필드는 양쪽 모두 거부합니다.

요청 ITEM_SUGGESTION (AI-005, 사진 정보 없음):

```json
{"schemaVersion":2,"jobId":"pjob-…","attemptNo":1,"stage":"ITEM_SUGGESTION",
 "draftId":31,"photoVersion":"…",
 "observations":[{"observationId":"obs-1","text":"주차장 입구 바닥에 물이 고여 있음"}],
 "candidates":[{"checklistItemId":501,"category":"주차·차량","question":"비 온 뒤 배수 상태"}]}
```

- `candidates`는 이 참여자의 이 임장 체크리스트 항목 전체(최대 200개)입니다. `question`은 항목 제목입니다.

결과(공통 필드 `schemaVersion`·`jobId`·`attemptNo`·`stage`·`status`, PROCESSING·FAILED는 품질 점검과 같음):

```json
{"schemaVersion":2,"jobId":"pjob-…","attemptNo":1,"stage":"ITEM_SUGGESTION","status":"COMPLETED","completedAt":"…",
 "suggestion":{"state":"SUCCEEDED","suggestions":[{"observationId":"obs-1","checklistItemId":501,
               "observationText":"…","reason":"…","uncertainty":"LOW"}],
               "meta":{"model":"…","promptVersion":"sug-v1"}}}
```

- `state`: `SUCCEEDED`(맞는 항목이 없으면 빈 목록) 또는 `FALLBACK`(대체 방식으로 만든 결과). 실패는 `status: FAILED` + `failCode`.
- `uncertainty`: `LOW | MEDIUM | HIGH`만 씁니다(숫자 신뢰도 없음).
- 추적은 `jobId`·`attemptNo`로 합니다. `meta.model`·`meta.promptVersion`(각 100자 이내)은 단계별로 `photo_job`에 저장하며, `suggestionVersion`과는 별개입니다.
- 크기 제한: 관찰문 최대 20개·각 1000자, 제안 최대 50개, `reason` 500자, `observationText` 2000자, 관찰 ID 50자.

### 관찰 폴링 API (GPU 워커)

경로 `/internal/v1/deidentification/observation-tasks`. 가리기 창구와 같은 `Authorization: Bearer <DEID_TOKEN>`, 같은 `DEIDENTIFICATION_ENABLED`, 같은 공통 응답을 씁니다.

| 동작 | 요청 | 응답 `data` |
| --- | --- | --- |
| `POST /claim` | `{"workerId":"gpu-jupyter06-1"}` | 200 `{jobId, attemptNo, draftId, photoVersion, contentType, sizeBytes, downloadUrl, downloadUrlExpiresAt}`, 할 일이 없으면 204 |
| `POST /{jobId}/complete` | `{attemptNo, state, observations:[{observationId, text}], model, promptVersion}` | null |
| `POST /{jobId}/fail` | `{attemptNo, failCode, failReason, retryable}` | null |

- `downloadUrl`은 **원본 사진**입니다. 워커는 메모리에서 가린 뒤 VLM에 넣고, 원본·가린 사본을 디스크와 로그에 남기지 않습니다.
- 맡은 작업은 `PROCESSING`이 되어 다른 워커가 맡지 않습니다. 시간 안에 안 끝나면 워치독이 FAILED로 끝냅니다(기본 5분). 맡은 워커가 없을 때도 5분 뒤 FAILED입니다.
- 지난 attempt의 결과는 409 `DEID_LEASE_INVALID`, 없는 작업은 404 `DEID_TASK_NOT_FOUND`입니다. 같은 결과 재전송과 취소된 작업은 200이며 반영하지 않습니다.
- `retryable`은 기록만 합니다. 관찰이 실패하면 초안은 바로 READY + FAILED이고 자동 재시도는 없습니다.

### 백엔드 검증과 처리

- 제안의 `checklistItemId`는 요청 `candidates` 안에만, `observationId`는 저장한 관찰문 안에만 있어야 합니다. 벗어나면 그 제안만 버리고 로그에는 ID·개수만 남깁니다. 같은 항목 중복 제안은 첫 번째만 씁니다.
- `suggestionVersion` = 저장한 제안 목록의 SHA-256(관찰 ID·항목 ID·관찰문 순서대로).
- 어느 단계든 `FAILED`(시간 초과·발행 실패 포함)면 초안은 `READY` + `analysis.state=FAILED` + `failCode`입니다. 기본 항목을 채우지 않고 직접 선택은 그대로 둡니다.
- 적용·취소된 초안에는 늦게 온 결과를 반영하지 않습니다. 적용·취소 때 남은 분석 작업은 취소합니다.
- 결과는 지금처럼 현재 `attemptNo`일 때만 반영합니다.

### 배포 순서

1. **AI 쪽 먼저:** EC2 AI 서버는 항목 추천 `schemaVersion: 2`를 받게, GPU 워커는 관찰 폴링을 돌게 배포합니다. 품질 점검(v1)은 그대로입니다.
2. **백엔드:** 이 변경을 배포합니다(분석 설정 꺼짐이라 동작은 그대로).
3. **분석 켜기:** 백엔드 `PHOTO_DRAFT_ANALYSIS_ENABLED=true`(사진 작업 큐 `PHOTO_JOB_ENABLED=true` 필요).
4. 되돌리기: 설정을 끄면 새 초안은 바로 `READY`입니다. 이미 분석 중인 초안은 결과가 오면 반영되고, 안 오면 시간 초과로 `FAILED`가 됩니다.

## 4-2. 전체 목록 추천 (2026-11-06 박진우·박효정 합의)

내 체크리스트에 맞는 항목이 없을 때 전체 체크리스트 목록(300개)에서도 추천합니다. 사용자가 고른 항목만 진행 중 임장 체크리스트에 추가되고, 자동으로 추가하지 않습니다.

### 흐름

```
초안 접수 → 관찰(OBSERVATION, 그대로)
  → ITEM_SUGGESTION 1건 발행: candidates(내 체크리스트) + catalogCandidates(전체 목록) 함께
      AI 1차: 관찰문 → candidates 에서 찾기 (지금과 같음)
      AI 2차: 1차에서 어느 항목에도 안 붙은 관찰문만 → catalogCandidates 에서 찾기
  → 결과 저장, READY
앱: inChecklist=false 카드를 고르면
  POST /checklist/items {itemCode} → checklistItemId 받기 → [3] 일괄 적용 (기존 그대로)
```

- 일은 지금처럼 **한 번만** 발행합니다. 1차·2차 나누기는 AI 안에서 합니다.
- 2차는 관찰문 단위입니다. 1차에서 항목에 붙은 관찰문은 2차에 넣지 않습니다.
- 내 체크리스트 후보가 0개여도 `catalogCandidates`가 있으면 발행합니다. AI는 그때 2차만 돕니다.

### 요청 ITEM_SUGGESTION (schemaVersion 3)

```json
{"schemaVersion":3,"jobId":"pjob-…","attemptNo":1,"stage":"ITEM_SUGGESTION",
 "draftId":31,"photoVersion":"…",
 "observations":[{"observationId":"obs-1","text":"…"}],
 "candidates":[{"checklistItemId":501,"category":"주차·차량","question":"비 온 뒤 배수 상태"}],
 "catalogCandidates":[{"itemCode":"TRN_001","category":"교통","question":"…"}]}
```

- `candidates`: 지금과 같음(내 체크리스트 항목, 최대 200개).
- `catalogCandidates`: 전체 목록의 활성 항목 중 **사진으로 기록할 수 있는(`evidenceTypes`에 `PHOTO`) 항목만**, 그중 **내 체크리스트에 같은 제목이 없는 것**만(최대 300개, v3 목록 기준 사진 가능 226개). 서버가 미리 걸러서 AI는 중복을 신경 쓰지 않습니다. 돌아온 전체 목록 제안도 같은 후보 안에서만 받습니다. `itemCode` 최대 64자.
  - 거리·시간·소리처럼 사진으로 답할 수 없는 항목을 새 항목으로 권하지 않으려고 뺍니다(2026-11-06 박진우·박효정 합의). `candidates`(내 체크리스트)에는 이 조건을 걸지 않습니다.
- 필드가 새로 생겨 버전을 3으로 올립니다. 모르는 필드는 거부하는 규칙 때문입니다. 품질 점검은 1, 관찰은 2 그대로입니다.
- AI는 2·3을 모두 받습니다. 2인데 `catalogCandidates`가 있으면 잘못된 요청으로 봅니다.

### 결과 (schemaVersion 3)

```json
{"schemaVersion":3,"jobId":"pjob-…","attemptNo":1,"stage":"ITEM_SUGGESTION","status":"COMPLETED","completedAt":"…",
 "suggestion":{"state":"SUCCEEDED","suggestions":[
   {"observationId":"obs-1","inChecklist":true,"checklistItemId":501,"itemCode":null,
    "observationText":"…","reason":"…","uncertainty":"LOW"},
   {"observationId":"obs-3","inChecklist":false,"checklistItemId":null,"itemCode":"TRN_001",
    "observationText":"…","reason":"…","uncertainty":"MEDIUM"}],
   "meta":{"model":"…","promptVersion":"…"}}}
```

- 3이면 모든 제안에 `inChecklist`가 붙습니다. `true`면 `checklistItemId`만, `false`면 `itemCode`만 채웁니다. 둘 다 있거나 둘 다 없으면 그 제안은 버립니다.
- AI는 null 필드를 빼고 보냅니다(1차 제안에는 `itemCode` 키가 없음). 서버는 빠진 필드를 null로 받습니다.
- **2차가 실패하거나 시간(24초)을 넘기면** AI는 1차 결과만 `SUCCEEDED`로 보냅니다. 서버에서는 "2차 결과 없음"과 구분되지 않습니다.
- 2차를 돌린 결과의 `meta.promptVersion`은 `photo-item-suggestion-v3+photo-catalog-suggestion-v1` 형식입니다(1차만이면 1차 버전만).
- 2차(전체 목록) 제안 규칙: 관찰문당 1개, 전체 3개 이하, `uncertainty=HIGH`는 내지 않습니다.

### 백엔드 검증과 처리 (추가)

- `checklistItemId`는 `candidates` 안에, `itemCode`는 `catalogCandidates` 안에만 있어야 합니다. 벗어나면 그 제안만 버립니다.
- 1차는 지금처럼 관찰문 하나를 여러 항목에 붙일 수 있습니다(곰팡이 → 습기·외벽).
- 전체 목록 제안은 서버도 한 번 더 지킵니다: `HIGH`는 버리고, 관찰문당 1개, 1차 제안에 쓴 관찰문에는 붙이지 않고, 앞에서부터 3개까지만 저장합니다.
- `suggestionVersion` 계산에 `itemCode`도 넣습니다(관찰 ID·항목 ID 또는 itemCode·관찰문 순서).

### 초안 조회 `GET /photo-drafts/{draftId}` (추가 필드)

```json
{"observationId":"obs-3","inChecklist":false,"checklistItemId":null,"itemCode":"TRN_001",
 "itemCategory":"교통","itemTitle":"…",
 "observationText":"…","reason":"…","uncertainty":"MEDIUM"}
```

- `inChecklist=false` 제안은 앱이 제목을 모르므로 서버가 전체 목록에서 `itemCategory`·`itemTitle`을 채워 줍니다(저장하지 않고 조회 때 붙임).
- 그 사이 사용자가 같은 항목을 추가했으면 제안은 그대로 `inChecklist=false`로 보이고, 앱이 `POST /checklist/items`를 부르면 기존 항목이 200으로 돌아옵니다.

### 일괄 적용

- 바꾸지 않습니다. 앱이 먼저 `POST /checklist/items`로 항목을 만들고 받은 `checklistItemId`와 그 제안의 `observationId`로 적용합니다. 적용은 관찰 ID가 지금 추천에 있는지만 보므로 그대로 통과합니다.

### DB (새 마이그레이션, 번호는 작업 때 예약)

```sql
ALTER TABLE field_photo_draft_suggestion
    ALTER COLUMN checklist_item_id DROP NOT NULL,
    ADD COLUMN item_code VARCHAR(64) NULL,
    ADD CONSTRAINT ck_field_photo_draft_suggestion_target
        CHECK ((checklist_item_id IS NULL) <> (item_code IS NULL));
CREATE UNIQUE INDEX uk_field_photo_draft_suggestion_item_code
    ON field_photo_draft_suggestion (draft_id, item_code) WHERE item_code IS NOT NULL;
```

- 기존 `UNIQUE (draft_id, checklist_item_id)`는 NULL을 서로 다르게 보므로 그대로 둡니다.
- 되돌리기: `item_code`가 찬 행을 지운 뒤 열·제약을 지우고 `NOT NULL`을 되돌립니다.

### 배포 순서

1. AI: schemaVersion 2·3을 모두 받게 배포(3일 때만 2차 추천).
2. 백엔드: 마이그레이션(V107) + 조회 필드 추가. 설정 `PHOTO_DRAFT_CATALOG_SUGGESTION_ENABLED`(기본 false)가 꺼져 있으면 지금처럼 2로 보냅니다.
3. 앱: `inChecklist=false` 카드 → 항목 추가 후 적용. **앱이 배포된 뒤** 설정을 켜서 3으로 보냅니다(옛 앱은 `checklistItemId`가 null인 카드를 처리하지 못합니다).
4. 되돌리기: 설정을 끄면 다시 2로 보내 1차만 동작합니다.

### 담당

- 박진우: 마이그레이션, 후보 만들기(`PhotoDraftAnalysisService`), 서버 검증, 조회 필드, 앱 화면, 이 문서
- 박효정: AI 1차·2차 추천, 시간 실측(photo_job 시작·완료 시각)

## 5. 합의할 것

1. ~~AI 작업 연결 방식~~: 4장으로 합의(2026-10-30).
2. **품질 점검(AI-003)·비식별화(AI-002) 중복:** 품질 점검은 2026-10-30 구현(같은 초안·같은 사진의 PHOTO 기록은 작업 하나를 함께 씀). 비식별화 단계는 AI-002 연결 때 같은 방식으로.
3. **취소·방치 초안과 임시 파일 보관 기간:** 2026-11-04 결정(담당 박진우). 작성자의 임장 참여가 끝나고 7일이 지나도록 적용·취소되지 않은 초안(`ANALYZING`·`READY`)은 `PhotoDraftExpiryScheduler`가 1시간마다 `CANCELED`로 바꾸고 남은 분석 작업도 취소합니다. 끝난 참여에서는 사용자가 적용·취소할 수 없어 초안이 영원히 열려 있기 때문입니다. 어디에도 연결되지 않은 사진 파일은 기존 미디어 정리 규칙을 따릅니다. 스키마 변경은 없습니다.
4. **제안 없이 적용:** AI 전이나 실패 때도 사용자가 직접 항목을 골라 적용할 수 있습니다([3]이 이미 허용).
5. **화면(FE-006):** `ANALYZING`인 동안 초안을 다시 조회해 제안이 오면 보여 줍니다.

## 6. 테스트 계획

- 단위: 적용 검증(항목 소유·중복·빈 문장·길이·개수), 멱등(같은 키 같은 내용·다른 내용·새 키 재적용), 오래된 제안, AI 응답 검증(후보 밖 ID 버림, 중복 제안)
- PostgreSQL: 2항목 적용 시 PHOTO 2·TEXT 2·완료 반영, 미선택 항목 불변, 중간 실패 시 전체 롤백, 동시 적용 1건만 성공, 종료 세션·삭제 사진·타인 항목 거절
- 기존 기록·체크 API 회귀
