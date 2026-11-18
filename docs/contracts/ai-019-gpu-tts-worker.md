# AI-019 GPU 팔방이 음성(TTS) 워커 계약

- Jira: S15P31F104-291
- 백엔드 설정: `ssabangpalbang.tts.enabled` (`TTS_GPU_WORKER_ENABLED`, 기본 false)
- 같은 GPU 워커 창구(`/internal/v1/deidentification/**`)의 보안 체인·토큰(`DEIDENTIFICATION_INTERNAL_TOKEN`)을 쓴다. `ssabangpalbang.deidentification.enabled`도 켜져 있어야 한다.

## 1. 흐름

```
앱 POST …/speech  ─→ 백엔드: 문장 만들기 → tts_job (같은 목소리+문장이면 같은 행)
GPU 워커 ─ claim ─→ 문장·목소리 받기 → 로컬 GPT-SoVITS(127.0.0.1:9880 /tts)로 WAV 생성
         ─ upload ─→ 서명 PUT 주소 받기 → 게이트웨이(S3, tts-audio/)에 PUT
         ─ complete ─→ 백엔드가 파일 확인 후 DONE
앱이 다시 POST …/speech → READY + 재생 주소(서명 GET)
```

문장은 서비스가 만든 안내문만 들어 있다(AI 요약·관찰문, 기본·AI 체크리스트 제목, 개수). 사용자 글·녹음 내용·주소는 없다. 그래도 워커는 **문장·주소·토큰을 로그에 남기지 않는다**(taskId·attemptNo·길이·시간만).

## 2. API

인증: `Authorization: Bearer <DEIDENTIFICATION_INTERNAL_TOKEN>`

```
POST /internal/v1/deidentification/tts-tasks/claim               {"workerId":"gpu-1"}
  204 → 일 없음(1초 뒤 다시)
  200 → data: {taskId, leaseToken, attemptNo, leaseExpiresAt, voice: "CALM"|"PLAYFUL", text}

POST /internal/v1/deidentification/tts-tasks/{taskId}/upload
  {"leaseToken":"…", "contentType":"audio/wav", "sizeBytes": 123456}
  200 → data: {uploadFileId, uploadUrl, method:"PUT", requiredHeaders:{…}, uploadUrlExpiresAt}

POST /internal/v1/deidentification/tts-tasks/{taskId}/complete
  {"leaseToken":"…", "uploadFileId": 42, "model":"palbangi-gsv-v2:starty_v1"}

POST /internal/v1/deidentification/tts-tasks/{taskId}/fail
  {"leaseToken":"…", "failCode":"SYNTHESIS_ERROR", "retryable": true}
```

- 형식: `audio/wav` 또는 `audio/mpeg`, 10MiB 이하. 게이트웨이가 파일 머리(RIFF/WAVE, ID3)를 확인한다.
- 임대: claim 뒤 **2분**(`TTS_LEASE_DURATION`) 안에 upload까지 끝낸다. 지나면 다른 워커가 다시 맡을 수 있다. complete는 토큰이 그대로면 조금 늦어도 받는다.
- 횟수: 한 문장 최대 3번(`TTS_MAX_ATTEMPTS`). `retryable=true`면 다시 대기로, 아니면 FAILED.
- 맡는 순서: 가장 최근에 요청된 작업부터. 30분 넘게 아무도 다시 요청하지 않은 대기 작업은 맡지 않는다.
- `failCode`: 대문자·숫자·밑줄만(`[A-Z0-9_]{1,100}`). 예: `SYNTHESIS_ERROR`, `ENGINE_UNAVAILABLE`, `CUDA_OOM`, `TEXT_REJECTED`, `UPLOAD_FAILED`.

| 응답 | 워커 동작 |
|---|---|
| 200 | 끝(같은 complete를 다시 보내도 200) |
| 409 `DEID_LEASE_INVALID` | 임대를 잃음. 결과를 버리고 다음 작업 |
| 409 `DEID_UPLOAD_INVALID` / 422 | 올린 파일이 맞지 않음. fail(`UPLOAD_FAILED`, retryable=true) |
| 404 `DEID_TASK_NOT_FOUND` | 버린다 |
| 401/403 | 워커를 멈추고 알린다(토큰·설정 문제) |
| 5xx·네트워크 | 잠시 뒤 같은 요청을 다시 |

## 3. 목소리(voice) → 참조 음성

| voice | 감정 | ref_audio | prompt_text | temperature / top_k / top_p / speed |
|---|---|---|---|---|
| `CALM` | 차분 | `starty_001.wav` | 가을 하늘이 유난히 높고 푸르러서 산책하기에 참 좋은 날씨입니다. | 0.70 / 3 / 0.85 / 0.95 |
| `PLAYFUL` | 장난 | GPU 워커 설정(`~/tts_worker`) 기준 | GPU 워커 설정 기준 | GPU 워커 설정 기준 |

`BASIC`은 2026-11-10부터 쓰지 않는다.

모르는 voice(빈 값 포함)가 오면 `CALM`으로 읽는다. 같은 문장이라도 voice가 다르면 다른 음성이라 캐시 키(`text_hash`)에 voice가 들어간다.

GPT-SoVITS `/tts` 요청(바탕화면 `sp/ttstest.py`와 같은 값):

```json
{"text": "<text>", "text_lang": "all_ko", "ref_audio_path": "<절대 경로>", "prompt_text": "<위 표>",
 "prompt_lang": "ko", "top_k": 10, "top_p": 0.95, "temperature": 0.95, "text_split_method": "cut2",
 "fragment_interval": 0.12, "batch_size": 1, "speed_factor": 1.0, "media_type": "wav", "streaming_mode": false}
```

## 4. 앱 쪽 (참고)

| 시점 | API | 목소리 |
|---|---|---|
| 리포트 요약 듣기(화면 열 때 미리 준비, 누르면 재생) | `POST /api/v1/reports/{reportId}/speech/summary` | CALM |
| 사진 분석 성공 후 추천이 나올 때(없으면 "추천 없음", 실패·대체면 말하지 않음) | `POST /api/v1/studies/{studyId}/field-visit/photo-drafts/{draftId}/speech` | CALM |
| 임장 종료 → "리포트 보러가기"로 리포트 생성 화면에 들어갈 때 | `POST /api/v1/reports/{reportId}/speech/wrap-up` | PLAYFUL |

응답 `data.state`: `DISABLED`(기능 꺼짐, 문장만) · `NONE`(말할 것 없음) · `PREPARING` · `READY`(+`audioUrl`) · `FAILED`.
앱은 2초 간격으로 최대 60초 다시 묻는다.
