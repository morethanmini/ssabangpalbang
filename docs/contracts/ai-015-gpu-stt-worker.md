# AI-015 GPU STT 워커 계약 (v1)

녹음 변환(STT)을 EC2 ai 서버 대신 GPU 서버에서 처리할 때 쓰는 백엔드 내부 API다.
GPU 서버는 EC2로 들어오는 연결과 Kafka를 쓸 수 없으므로, 사진 관찰 작업(`observation-tasks`)과 같이 **GPU 워커가 백엔드를 폴링**한다.

## 1. 흐름

```
앱 → 백엔드: 녹음 업로드 + STT 요청
백엔드: stt_job(PENDING) + 아웃박스 → (GPU 모드) 큐에 올림(last_dispatched_at 기록)
GPU 워커 → POST /claim          → 작업 + 녹음 다운로드 주소(잠깐만 유효)   [stt_job: PROCESSING]
GPU 워커: 녹음 받기 → 변환 → 구간(segments) 만들기
GPU 워커 → POST /{sttId}/complete → 기록·구간 저장, 녹음 삭제 예약          [stt_job: DONE]
         또는 POST /{sttId}/fail  → 실패 기록(retryable이면 사용자가 다시 요청 가능) [stt_job: FAILED]
```

- 결과는 Kafka 결과(`field-visit.stt.result.v1`)와 **같은 처리기**(`SttResultHandler`)로 저장한다. 그 뒤 항목 분배(AI-007) 같은 흐름은 바뀌지 않는다.
- 아무도 맡지 않으면 `STT_PENDING_TIMEOUT`(기본 5분) 뒤, 맡고 끝내지 않으면 `STT_PROCESSING_TIMEOUT`(기본 15분) 뒤 워치독이 재시도 가능한 실패로 끝낸다.
  워커는 **15분 안에 complete/fail**을 보내야 한다.

## 2. 설정 (백엔드)

| 키 | 기본 | 설명 |
|---|---|---|
| `STT_GPU_WORKER_ENABLED` | false | 켜면 요청을 Kafka로 보내지 않고 GPU 큐에 올린다. 아래 API가 열린다 |
| `STT_KAFKA_ENABLED` | false | GPU 모드에서도 켜 두면 전환 중 EC2에서 오는 결과를 계속 받는다 |
| `STT_RELIABILITY_ENABLED` | `STT_KAFKA_ENABLED` 값 | Kafka 없이 GPU만 쓰면 `true`로 직접 켜야 한다 |
| `DEIDENTIFICATION_ENABLED`, `DEIDENTIFICATION_INTERNAL_TOKEN` | - | 가리기 워커와 같은 보안 체인·토큰을 쓴다 |

되돌리기: `STT_GPU_WORKER_ENABLED=false`로 바꾸면 다음 요청부터 다시 EC2(Kafka)로 간다.

## 3. API

모든 요청에 `Authorization: Bearer <DEIDENTIFICATION_INTERNAL_TOKEN>` 헤더가 필요하다. 응답은 공통 `ApiResponse`(`data` 안에 내용).

### 3-1. `POST /internal/v1/deidentification/stt-tasks/claim`

요청 `{"workerId": "gpu-1"}` (`[A-Za-z0-9._-]{1,100}`)

- `204`: 맡을 작업 없음 → 잠시 뒤 다시 폴링
- `200`:
```json
{ "data": {
  "sttId": "…", "attemptNo": 1,
  "contentType": "audio/webm", "language": "ko-KR",
  "downloadUrl": "https://…", "downloadUrlExpiresAt": "2026-11-09T12:00:00Z"
} }
```
- `language`는 BCP-47이다. Whisper 계열에는 앞부분(`ko`)만 넘긴다.
- 녹음이 지워졌거나 만료된 작업은 백엔드가 재시도 불가 실패(`AUDIO_NOT_FOUND`)로 끝내고 다음 작업을 준다.

### 3-2. `POST /internal/v1/deidentification/stt-tasks/{sttId}/complete`

```json
{
  "attemptNo": 1,
  "textContent": "전체 받아쓰기 문장",
  "segments": [ {"startMs": 0, "endMs": 1200, "text": "엘리베이터가 깨끗해요"} ],
  "model": "faster-whisper-large-v3"
}
```
- `segments`: 최대 5000개, `startMs` 오름차순, `0 ≤ startMs ≤ endMs`, `text`는 공백 아님·2000자(코드 포인트) 이하. 없으면 빈 배열.
- `model`: 비교용으로 백엔드 로그에만 남긴다(100자 이하).
- 같은 결과를 다시 보내도 `200`이고 한 번만 저장된다.

### 3-3. `POST /internal/v1/deidentification/stt-tasks/{sttId}/fail`

```json
{ "attemptNo": 1, "failCode": "MODEL_ERROR", "failReason": "CUDA out of memory", "retryable": true }
```
- `failCode` 100자, `failReason` 500자 이하. `failReason`에 받아쓰기 내용·녹음 주소를 넣지 않는다.

### 3-4. 오류

| 상태 | 코드 | 뜻 | 워커 동작 |
|---|---|---|---|
| 400 | `COMMON_INVALID_REQUEST` | 필드·구간 규칙 위반 | 고쳐서 다시 보내거나 fail |
| 401/403 | - / `DEID_INTERNAL_ACCESS_DENIED` | 토큰 없음·틀림, 기능 꺼짐 | 멈추고 사람에게 알림 |
| 404 | `DEID_TASK_NOT_FOUND` | 모르는 sttId (GPU 모드가 꺼졌으면 경로 자체가 404) | 버림 |
| 409 | `DEID_LEASE_INVALID` | 지난(또는 미래) attemptNo | 버림 |
| 5xx | `MEDIA_GATEWAY_UNAVAILABLE` 등 | 일시 장애 | 잠시 뒤 재시도 |

## 4. 지켜야 할 것

- 녹음·받아쓰기 내용·다운로드 주소·토큰을 로그에 남기지 않는다. 처리 후 녹음 파일은 지운다.
- 시간 구간은 녹음 시작 기준 밀리초다. 길게 잘라 변환하면 겹친 부분이 두 번 나오지 않게 합친다(EC2 구현: `ai/app/services/audio_chunking.py`, 600초 조각·10초 겹침).
