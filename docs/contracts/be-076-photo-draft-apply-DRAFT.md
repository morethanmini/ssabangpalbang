# BE-076 사진 분석 초안·선택 항목 일괄 적용 API (초안)

- Jira: S15P31F104-236 [BE-076] (담당 박진우)
- 함께 쓰는 이슈: S15P31F104-40 [FE-006] 화면(박진우), S15P31F104-41 [AI-005] 항목 추천(박효정), S15P31F104-39 [AI-004] 사진 관찰(박진우), S15P31F104-42 [AI-006] 리포트 반영(박효정), S15P31F104-237 [QA-014]
- 상태: **1단계 구현됨(2026-10-29)**. 초안 접수·조회·일괄 적용·취소와 V83 스키마는 구현했습니다. 아래 "합의할 것" 1~3(AI 작업 연결, 품질 점검 중복, 보관 기간)은 합의 뒤 2단계로 합니다. 지금 초안은 바로 `READY`이고 추천은 빈 목록입니다.
- 마이그레이션: **V83** `V83__create_field_photo_draft.sql`(2026-10-29 기준 develop·원격 브랜치 최고 V82). 윤다인(Dani) 님 확인 필요. `photo_job.draft_id`는 합의 뒤 별도 마이그레이션으로 추가합니다.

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

## 4. AI-005 계약(박효정 님과 합의할 부분)

BE → AI 요청(관찰문은 AI-004 결과):

```json
{
  "draftId": 31,
  "photoVersion": "file sha256",
  "observations": [{ "observationId": "obs-1", "text": "주차장 입구 바닥에 물이 고여 있음" }],
  "candidates": [{ "checklistItemId": 501, "code": "PRK-012", "category": "주차·차량", "question": "비 온 뒤 배수 상태" }]
}
```

AI → BE 응답:

```json
{
  "state": "SUCCEEDED | FAILED | FALLBACK",
  "suggestions": [{ "observationId": "obs-1", "checklistItemId": 501, "observationText": "...", "reason": "...", "uncertainty": "LOW" }]
}
```

- BE 검증: `checklistItemId`는 요청 `candidates` 안에만, `observationId`는 요청 `observations` 안에만 있어야 합니다. 벗어나면 그 제안만 버리고 로그에는 ID·개수만 남깁니다.
- 같은 항목 중복 제안은 첫 번째만 씁니다. 후보 없음은 빈 목록(`SUCCEEDED`)입니다.
- `suggestionVersion` = 저장한 제안 목록의 SHA-256(관찰 ID·항목 ID·관찰문 순서대로).

## 5. 합의할 것

1. **AI 작업 연결 방식(박효정 님):** 기존 사진 작업 큐(BE-015 `photo_job`)에 `ITEM_SUGGESTION` 단계를 추가하는 안을 제안합니다. 지금 `photo_job.field_record_id`가 필수라서, 초안에 쓰려면 `draft_id`를 추가하고 둘 중 하나만 있게 바꿔야 합니다(이것도 V83). 동기 HTTP 호출로 할지도 정해야 합니다.
2. **품질 점검(AI-003)·비식별화(AI-002) 중복:** (품질 점검은 2026-10-30 구현: 같은 초안·같은 사진의 PHOTO 기록은 작업 하나를 함께 쓰고, 작업을 가진 기록이 지워지거나 사진이 바뀌면 다른 기록이 이어받음. 스키마 변경 없음. 비식별화 단계는 AI-002 연결 때 같은 방식으로.) 지금은 PHOTO 기록마다 품질 점검 작업이 생깁니다. 한 사진을 항목 3개에 적용하면 같은 파일을 3번 점검합니다. 안: 초안 접수 때 한 번만 하고, 적용으로 만든 PHOTO 기록은 같은 파일의 기존 결과를 이어받게(`photo_file_id`로 재사용).
3. **취소·방치 초안과 임시 파일 보관 기간:** 안: 적용·취소되지 않은 초안은 임장 종료 뒤 7일에 `CANCELED`로 바꾸고, 어디에도 연결되지 않은 파일은 기존 미디어 정리 규칙을 따릅니다.
4. **제안 없이 적용:** AI-005 전이나 실패 때도 사용자가 직접 항목을 골라 적용할 수 있게 하는 안입니다(위 [3]이 이미 허용).
5. **화면(FE-006):** 지금의 사진 캡션 목업(`USE_PHOTO_CAPTION_MOCK`)을 이 초안 조회·적용으로 바꿉니다.

## 6. 테스트 계획

- 단위: 적용 검증(항목 소유·중복·빈 문장·길이·개수), 멱등(같은 키 같은 내용·다른 내용·새 키 재적용), 오래된 제안, AI 응답 검증(후보 밖 ID 버림, 중복 제안)
- PostgreSQL: 2항목 적용 시 PHOTO 2·TEXT 2·완료 반영, 미선택 항목 불변, 중간 실패 시 전체 롤백, 동시 적용 1건만 성공, 종료 세션·삭제 사진·타인 항목 거절
- 기존 기록·체크 API 회귀
