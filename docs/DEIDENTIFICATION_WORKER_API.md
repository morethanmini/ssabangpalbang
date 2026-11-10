# GPU 비식별화 처리기 폴링 API (AI-002 / S15P31F104-30)

GPU 서버는 EC2로 들어오는 연결을 받을 수 없어, GPU 쪽 워커가 주기적으로 백엔드에 작업을 물어보고(폴링) 가져간다.
백엔드는 `/internal/v1/deidentification/tasks` 창구만 연다. 가린 사본은 BE-009 공개 사본(`file_derivative`, PUBLIC_REDACTED)으로 원본과 별도 저장되고, READY 사본만 공개 경로에서 쓸 수 있다.

같은 GPU 워커가 쓰는 사진 관찰(AI-004) 창구 `/internal/v1/deidentification/observation-tasks`는 `docs/contracts/be-076-photo-draft-apply-DRAFT.md` 4장을 본다. 토큰과 켜고 끄는 설정이 같다.

## 동작 요약

- **작업 생성**: 공개 사본이 아직 없는 PHOTO 현장 기록 원본을 claim 시점에 찾아 작업을 만든다(최근 기록 우선). 기록 생성 흐름은 바꾸지 않는다.
- **중복 방지**: `FOR UPDATE SKIP LOCKED`로 처리기 여러 대가 같은 작업을 맡지 않는다.
- **임대**: 맡을 때마다 새 토큰과 만료 시각(기본 10분). 만료 후 다른 처리기가 다시 맡으면 이전 토큰은 무효. 아무도 다시 맡지 않았다면 만료 뒤에도 같은 토큰으로 완료를 받는다.
- **실패**: 재시도 가능 실패는 다시 대기, 시도 3회를 넘거나 재시도 불가면 FAILED. 원본이 지워진 작업은 `DEID_SOURCE_UNAVAILABLE`로 정리해 다른 작업을 막지 않는다.
- **검토 필요**: `reviewRequired=true`면 REVIEW_REQUIRED로 두고 공개하지 않는다.
- **설정**: `DEIDENTIFICATION_ENABLED`(기본 false), `DEIDENTIFICATION_INTERNAL_TOKEN`(켜면 32자 이상 필수), `DEIDENTIFICATION_LEASE_DURATION`(10m), `DEIDENTIFICATION_MAX_ATTEMPTS`(3). 미디어 게이트웨이가 켜져 있어야 한다.
- **DB**: `V46__add_file_derivative_lease.sql` (file_derivative에 임대·업로드·탐지 결과 컬럼 추가)

## API 계약 (schema v1)

공통

- 기본 주소: 설정값 `DEID_BASE_URL` (예: `https://<EC2 도메인>`), 경로 앞부분 `/internal/v1/deidentification/tasks`
- 인증: 모든 요청에 `Authorization: Bearer <DEID_TOKEN>` (설정값/환경 변수로만, 코드·로그에 남기지 않기)
- 요청·응답 JSON, 응답은 `{"success":true,"code":"...","message":"...","data":{...}}` 형태. 아래는 `data`만 적음.
- 401: 토큰 문제(재시도하지 말고 중단·알림), 409: 임대가 끝났거나 내 작업이 아님(그 작업은 버리고 다음 작업으로)

### 3-1. 작업 맡기

```
POST /internal/v1/deidentification/tasks/claim
{"workerId": "gpu-jupyter06-1"}          // 영문·숫자·._- 100자 이내
```

- 할 일이 없으면 **204 No Content** → 잠시 쉬었다가 다시 묻는다.
- 있으면 200:

```json
{
  "taskId": 12,
  "leaseToken": "5f0c…",
  "leaseExpiresAt": "2026-10-23T05:10:00Z",
  "attempt": 1,
  "sourceFileId": 300,
  "contentType": "image/jpeg",
  "sizeBytes": 2483021,
  "downloadUrl": "https://…(서명 URL)…",
  "downloadUrlExpiresAt": "2026-10-23T05:05:00Z"
}
```

- 원본은 `downloadUrl`로 **GET**해서 메모리로 받는다. URL은 짧게만 유효하다.
- 임대 시간(기본 10분) 안에 완료/실패를 보내야 한다. 넘기면 다른 처리기가 다시 맡는다.

### 3-2. 가린 사본 업로드 주소 받기

```
POST /internal/v1/deidentification/tasks/{taskId}/upload
{"leaseToken": "5f0c…", "contentType": "image/jpeg", "sizeBytes": 1834402}
```

```json
{
  "uploadFileId": 451,
  "uploadUrl": "https://…(서명 URL)…",
  "method": "PUT",
  "requiredHeaders": {"Content-Type": "image/jpeg"},
  "uploadUrlExpiresAt": "2026-10-23T05:05:00Z"
}
```

- `uploadUrl`에 **PUT**으로 가린 사본 바이트를 그대로 올린다. `requiredHeaders`를 정확히 넣고, `sizeBytes`와 실제 크기가 같아야 한다.
- 허용 형식: image/jpeg, image/png, image/webp / 최대 10MB

### 3-3. 완료 제출

```
POST /internal/v1/deidentification/tasks/{taskId}/complete
{
  "leaseToken": "5f0c…",
  "uploadFileId": 451,
  "reviewRequired": false,
  "pipelineVersion": "deid-v1",
  "faces":  [{"box": [410, 2614, 75, 99], "score": 0.93}],
  "plates": [{"box": [1200, 3010, 220, 60], "score": 0.88}],
  "reviewReasons": []
}
```

- `box`: **원본 픽셀 기준** `[x, y, w, h]` 정수, `score`: 0~1
- (선택, 2026-11-10~) 상자마다 "가리기 취소" 판단 정보: `detector`(`egoblur`/`yunet`/`both`), `releasable`(true/false), `releaseCheck`(`none`/`recheck`). 예전 워커처럼 빼도 된다. 다른 값이면 400.
- `reviewRequired=true`면 공개하지 않고 사람 확인 대기. `reviewReasons` 예: `LOW_CONFIDENCE_FACE`, `LOW_CONFIDENCE_PLATE`, `DARK_IMAGE` (대문자·숫자·_ 50자 이내)
- 같은 내용을 다시 보내도 안전하다(멱등).
- 응답 `data.status`: `READY`(공개 가능) 또는 `REVIEW_REQUIRED`

### 3-4. 실패 제출

```
POST /internal/v1/deidentification/tasks/{taskId}/fail
{"leaseToken": "5f0c…", "failCode": "GPU_OOM", "retryable": true}
```

- `retryable=true`: 백엔드가 다시 맡을 수 있게 둔다(최대 시도 횟수 3회, 넘으면 실패 확정).
- `retryable=false`: 사진 자체 문제(디코딩 불가 등). 다시 시도하지 않는다.
- failCode 예: `DOWNLOAD_FAILED`(재시도 O), `GPU_OOM`(O), `TIMEOUT`(O), `INVALID_IMAGE`(X), `UPLOAD_FAILED`(O)

### 3-5. 가리기 취소 작업 (S15P31F104-289, 2026-11-10~)

사진 작성자가 잘못 가린 상자를 골라 "가리기 취소"를 요청하면, 백엔드는 같은 큐에 **가리기 취소 작업**을 넣는다.
API는 3-1~3-4 그대로이고, 아래 두 필드만 더해진다.

**claim 응답 `release`** (일반 작업이면 `null`)

```json
"release": [
  {"kind": "FACE",  "box": [410, 2614, 75, 99], "score": 0.61, "detector": "yunet",   "releaseCheck": "none",    "carried": false},
  {"kind": "PLATE", "box": [1200, 3010, 220, 60], "score": 0.4, "detector": "egoblur", "releaseCheck": "recheck", "carried": false},
  {"kind": "FACE",  "box": [90, 40, 60, 60], "score": null, "detector": null, "releaseCheck": null, "carried": true}
]
```

- `box`는 이전 사본의 complete에서 받은 원본 픽셀 좌표 그대로다. GPU는 다시 탐지한 상자와 겹침(IoU)으로 맞춘다.
- `carried=true`: 이전 가리기 취소에서 이미 풀린 상자다. 새 사본에서도 풀려야 하므로 같이 보낸다(안전 검사는 다시 해도 된다).
- GPU 처리: 원본을 평소처럼 다시 가리되, `release` 상자는 **안전 검사**(제안서 5장 기준)를 통과한 것만 가리지 않는다. 통과 못 한 상자는 계속 가린다.

**complete 요청 `releaseResults`** (가리기 취소 작업일 때 `release` 상자마다 하나, 최대 40개)

```json
"releaseResults": [
  {"kind": "FACE",  "box": [410, 2614, 75, 99], "released": true},
  {"kind": "PLATE", "box": [1200, 3010, 220, 60], "released": false, "reason": "LIKELY_PLATE"}
]
```

- `kind`: `FACE`/`PLATE`, `box`: claim에서 받은 값 그대로, `released`: 가리지 않았으면 true.
- `reason`(선택): 풀지 못한 이유 코드(대문자·숫자·_ 50자). 예: `LIKELY_FACE`, `LIKELY_PLATE`, `NOT_MATCHED`.
- `faces`/`plates`에는 **새 사본에서 실제로 가린 상자만** 넣는다(풀린 상자는 빼기). 다음 가리기 취소의 기준이 된다.
- `releaseResults`를 빼면 백엔드는 모든 상자를 "풀지 않음(`NOT_SUPPORTED`)"으로 본다.
- 가리기 취소 작업이 끝내 실패하면(재시도 불가 fail 또는 시도 횟수 초과) 백엔드가 같은 사진의 **일반 가리기 작업**을 새로 넣는다. GPU는 평소처럼 처리하면 된다.

## GPU 워커 동작 (의사 코드)

```python
while True:
    task = claim(worker_id)                # 204면 None
    if task is None:
        sleep(IDLE_SECONDS)                # 기본 5~10초
        continue
    try:
        original = http_get(task.downloadUrl, timeout=30, max_bytes=10MB)
        masked, faces, plates, review, reasons = deidentify(original)
        up = request_upload(task.taskId, task.leaseToken, "image/jpeg", len(masked))
        http_put(up.uploadUrl, masked, headers=up.requiredHeaders)
        complete(task.taskId, task.leaseToken, up.uploadFileId, review,
                 "deid-v1", faces, plates, reasons)
    except LeaseLost (409):
        pass                               # 다른 처리기가 맡음. 버리고 다음 작업
    except Unauthorized (401):
        stop_and_alert()
    except RetryableError as e:
        fail(task.taskId, task.leaseToken, e.code, retryable=True)
    except PermanentError as e:
        fail(task.taskId, task.leaseToken, e.code, retryable=False)
```

- 한 번에 한 건씩. 할 일이 있으면 쉬지 않고 다음 claim, 없으면 IDLE_SECONDS 대기.
- 네트워크 오류로 claim 자체가 실패하면 점점 길게 쉬었다가 재시도(최대 1분).
- 워커가 죽어도 임대가 끝나면 백엔드가 다시 맡기므로, 재시작만 하면 된다.

## 비식별화 규칙

- 가리기: **사각형 전체** + 사방 여백 25% (타원 마스크 X), 모자이크 1/16 + 블러. 복원 안 될 정도로.
- 저장 형식: JPEG 품질 90, **EXIF·GPS 모두 제거**(OpenCV `imencode`로 새로 인코딩).
- 애매한 탐지(신뢰도 기준 근처, 야간·옆얼굴 등)는 **가리고** `reviewRequired=true`.
- 원본·가린 사진·서명 URL·토큰을 디스크나 로그에 남기지 않기. 로그에는 taskId·처리 시간·탐지 개수만.
- 원본을 외부 API(클라우드 VLM 등)로 보내지 않기.
