# 긴 음성 분할·구간별 받아쓰기 (AI-007, S15P31F104-43)

기존 STT Kafka 경로(`field-visit.stt.request.v1` → AI 워커 → `field-visit.stt.result.v1`)를 그대로 쓴다. 새 큐·토픽은 없다.

## 1. 처리 순서 (AI 워커)

1. 원본을 작업용 임시 폴더에 내려받고 ffmpeg로 16 kHz 모노 WAV로 정규화한다.
2. `STT_MAX_AUDIO_SECONDS`(기본 0 = 제한 없음)보다 길면 다시 시도하지 않는 실패 `AUDIO_TOO_LONG`으로 끝낸다.
3. 길이가 `STT_CHUNK_SECONDS`(기본 600초) 이하면 한 번에 받아쓴다.
4. 더 길면 앞뒤를 `STT_CHUNK_OVERLAP_SECONDS`(기본 10초)만큼 겹쳐 나눈다. 예: 150초, 조각 60초, 겹침 10초 → `0~60`, `50~110`, `100~150`.
   마지막 조각이 새로 듣는 부분이 1초 미만이면 앞 조각에 합친다.
5. 조각마다 받아쓰고, 조각 기준 시각을 녹음 기준 시각으로 바꾼다.
6. 겹친 부분은 한 번만 남긴다. 각 조각은 겹침의 가운데에서 나눈 "자기 몫" 범위를 가진다.
   - faster-whisper는 **단어 시각**(`word_timestamps=True`)을 받아, 단어마다 중간 시각이 자기 몫에 드는 조각만 남긴다.
     단어는 겹침의 절반(5초)보다 훨씬 짧아 그 조각이 단어를 끝까지 들었으므로, 겹친 말이 두 번 저장되거나 잘린 쪽만
     남지 않는다. 겹침보다 긴 문장은 경계에서 두 구간으로 나뉠 수 있다.
   - 시각을 주지 않는 STT(OpenAI)는 겹친 말을 가려낼 수 없어 **겹침 없이** 나눈다(경계의 단어 하나가 잘릴 수 있다).
7. 일시 실패(`retryable`)한 조각만 `STT_CHUNK_MAX_ATTEMPTS`(기본 2)번까지 다시 시도한다. 그래도 실패하거나 재시도하면
   안 되는 실패면 작업 전체를 기존처럼 `FAILED`로 보낸다(작업 재시도는 백엔드 attempt가 맡는다).
8. 조각 파일은 받아쓰자마자 지우고, 작업이 끝나면(성공·실패 모두) 임시 폴더째 지운다. 백엔드는 성공 시 원본 음성 삭제
   작업을 기존대로 등록한다.

전체 작업 시간 제한은 기존 `STT_TIMEOUT_SECONDS`(기본 600초) 하나다. 모든 조각·재시도가 이 안에 끝나야 하므로, 최대 길이를
정하면 `STT_TIMEOUT_SECONDS`를 그 길이의 실측 처리 시간보다 크게 잡고 `STT_KAFKA_MAX_POLL_INTERVAL_MS`·
`STT_REDIS_LEASE_SECONDS`를 그보다 크게 둔다(설정 검증이 이 순서를 강제한다). 길이 상한·업로드 크기는 GPU 실측 뒤 정한다.

## 2. 결과 계약

`DONE`에 선택 필드 `segments`가 붙는다(`schemaVersion`은 1 그대로). 예시: `contracts/ai-007/stt_done_segments.json`.

| 필드 | 타입 | 설명 |
| --- | --- | --- |
| `segments[].startMs` | int | 녹음 시작부터 구간 시작까지 밀리초, 0 이상 |
| `segments[].endMs` | int | 구간 끝, `startMs` 이상 |
| `segments[].text` | string | 1~2000자, 앞뒤 공백 제거 |

- `textContent`는 구간 문장을 시작 시각 순으로 이은 전체 문장이다(기존과 같은 필드).
- 구간은 시작 시각 오름차순, 최대 5000개다. `PROCESSING`·`FAILED`에는 넣을 수 없다.
- 시각 정보를 주지 않는 STT(OpenAI)는 한 번에 받아쓸 때 `segments`가 빈 목록이고, 나눠 받아쓸 때는 조각마다 그 조각
  범위를 한 구간으로 보낸다.
- 보내기 전에 계약에 맞춘다(`app/services/stt_segments.py`): 음수 시각은 0으로, 2000자가 넘는 구간은 띄어쓰기에서 나누고
  시간을 글자 수 비율로 나눈다. 5000개가 넘거나 구간 문장 합계가 400KB를 넘으면 `segments` 없이 `DONE`을 보낸다.
  검증에 실패해도 `segments`만 빼고 보낸다(같은 메시지를 끝없이 다시 처리하지 않게). `textContent`는 항상 보낸다.

## 3. 저장 (백엔드)

- `V51__add_field_record_transcript_segment.sql`: `field_record_transcript_segment(field_record_id, seq, start_ms, end_ms, text_content)`.
  녹음 1개 = 현장 기록 1개는 그대로이고, 구간은 그 기록에 딸린다. 같은 기록·순서 중복은 고유 키로 막는다.
- STT 성공 처리(`SttResultHandler.handleSuccess`)와 같은 트랜잭션에서 한 번에(batch) 저장한다. 중복 결과는 기존처럼 무시하므로 구간도
  두 번 저장되지 않는다.
- 기록 문장을 고치거나 기록을 지우면 구간을 지운다(고친 문장과 구간이 맞지 않으므로).
- 구간 글자 수는 AI·PostgreSQL과 같게 글자(코드 포인트) 기준 2000자다.
- 구간 조회 API·화면 표시와 구간별 체크리스트 분배는 AI-008(S15P31F104-44)·FE-007(S15P31F104-45)에서 한다.
- 알려진 제약(기존): 현장 기록 문장 수정 API는 2000자까지만 받는다. 2000자가 넘는 긴 STT 기록은 문장을 고칠 수 없다.

## 4. 배포 순서

1. 백엔드(V51 포함)를 먼저 배포한다. 이전 백엔드는 모르는 필드(`segments`)가 오면 결과를 거부한다.
2. AI 워커를 배포하고 `STT_EMIT_SEGMENTS=true`로 켠다. 꺼 두면 분할 받아쓰기는 하되 `segments`는 보내지 않는다.

| 환경변수 | 기본 | 설명 |
| --- | --- | --- |
| `STT_CHUNK_SECONDS` | 600 | 30 이상 |
| `STT_CHUNK_OVERLAP_SECONDS` | 10 | 0 이상, 조각 길이의 절반 미만 |
| `STT_CHUNK_MAX_ATTEMPTS` | 2 | 조각별 시도 횟수, 1 이상 |
| `STT_EMIT_SEGMENTS` | false | 결과에 `segments` 포함 |
| `STT_MAX_AUDIO_SECONDS` | 0 | 녹음 최대 길이(초), 0이면 제한 없음 |

되돌릴 때: `segments`를 켠 뒤 백엔드를 이전 버전으로 되돌려야 하면, 먼저 `STT_EMIT_SEGMENTS=false`로 끄고 진행 중인 STT가 끝난
뒤 되돌린다(AI는 완료 결과를 Redis에 7일 보관하고 같은 시도가 다시 오면 그대로 다시 보낸다).

## 5. 남은 것

- 15분 예시·합의한 최대 길이의 실제 음성으로 GPU(faster-whisper large-v3-turbo) 측정. 지금 검증은 합성 WAV와 가짜
  인식기로 순서·경계·재시도·임시 파일 삭제를 확인한 것이다.
