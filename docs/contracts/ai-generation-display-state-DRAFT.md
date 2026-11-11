# AI 생성 표시 상태 계약 (DRAFT)

> **상태: DRAFT — FE 표시 문구·위치는 확정 전입니다.** 2단계(2026-11-09)에서 리포트 상세·체크리스트 조회 응답에 `aiGeneration: {state, aiCall}`을 선택 필드로 붙였습니다(`docs/API.md` 「리포트 상세 조회」 `aiGeneration` 절). 3단계(2026-11-10)에서 챗봇 대화 이력의 assistant 메시지에도 같은 필드를 붙였습니다(`docs/API.md` 「AI 생성 표시 (`aiGeneration`)」 절). 화면 문구는 FE 담당자(박효정, FE-013·014)와 확인한 뒤 확정합니다.
> 작성: 윤다인(S15P31F104-121, AI-014 1단계 2026-10-26, 2단계 2026-11-09, 3단계 2026-11-10). 근거: Jira 121 본문, ADMIN-002 A0·B1 실행 기록(`ai_execution_run`).

## 1. 목적

AI가 만든 결과와 기본 양식으로 제공된 결과를 사용자가 구분해서 볼 수 있게, **실행 기록이 보장하는 사실만** 표시 상태로 바꾸는 규칙입니다. 기록이 없거나 서로 맞지 않으면 추측하지 않고 `UNKNOWN`("이력 확인 불가")으로 둡니다.

구현(1단계): `AiGenerationDisplay.of(...)`(`backend/.../aiexecution`) — 순수 판정 함수와 단위 테스트.

구현(2단계): `AiGenerationDisplayService`가 리포트·체크리스트 응답에 붙입니다.
- 리포트: 완료 때 Worker의 `generation.mode`를 Run에 기록합니다(`LLM` → `ai_called=true`·`result_adopted=true`·`fallback_tier=NONE`, `STATIC` → `ai_called=false`·`result_adopted=true`·`fallback_tier=DETERMINISTIC`, 없음 → 비워 둠). `result_adopted`는 "이 실행의 결과가 저장·표시됐다"는 뜻으로 체크리스트 기본 양식(adopted=true, tier≠NONE)과 같게 맞췄습니다(관리자 집계에서 같은 의미). 기록 보강 전에 끝난 Run은 `report.generation_json.mode`로 같은 매핑을 적용하고, 그것도 없으면 `UNKNOWN`입니다. 리포트 상태와 최신 Run 상태가 어긋나면(DONE↔SUCCEEDED, FAILED↔FAILED, PENDING·IN_PROGRESS↔PENDING·IN_PROGRESS) `UNKNOWN`입니다.
- 체크리스트: 그 체크리스트를 만든 Run(SUCCEEDED·결과 채택·재사용 아님 중 최신)으로 판정하고, `isFallback`과 어긋나면 `UNKNOWN`입니다.
- 기록 조회 실패는 상세 조회를 막지 않고 `UNKNOWN`입니다. PostgreSQL은 실패한 문장 뒤 트랜잭션을 중단시키므로 호출부는 이 조회를 트랜잭션의 마지막 DB 접근으로 둡니다.
- 두 응답에서는 `REUSED`가 나오지 않습니다. 체크리스트는 재사용 실행을 건너뛰고 처음 만든 실행을, 리포트는 재사용 기록 경로가 없어 생성 실행을 씁니다. `REUSED`는 재사용을 기록하는 응답이 생길 때를 위해 남겨 둡니다(챗봇도 메시지마다 새로 생성해 나오지 않습니다).
- 리포트 상세의 `aiGeneration`은 비참여자에게도 노출합니다(의도). 공개 요약·카테고리로 추론 가능한 "AI 생성/기본 양식" 수준이고, 모델·비용·사유 코드·실행 키는 응답에 없습니다.

## 2. 표시 상태 `AiGenerationDisplayState`

| 상태 | 사용자 문구(안, FE 확정 전) | 판정 조건(Run 기준) |
| --- | --- | --- |
| `AI_GENERATED` | AI로 생성됨 | `status=SUCCEEDED`, `fallback_tier=NONE`, `result_adopted=true`, 재사용 아님 |
| `DEFAULT_FORM` | 기본 양식으로 제공됨 | `status=SUCCEEDED`, `fallback_tier ∈ {CATALOG, HARDCODED, DETERMINISTIC}`, 재사용 아님 |
| `REUSED` | 이전에 만든 결과를 보여 드려요 | `status=SUCCEEDED`, `reuse_type ∈ {EXISTING_RESULT, CONCURRENT_RESULT}` |
| `FAILED` | 생성에 실패했어요 | `status=FAILED` |
| `IN_PROGRESS` | (진행 상태, 표시 문구 없음) | `status ∈ {PENDING, IN_PROGRESS}`이고 최근에 갱신된 실행 |
| `UNKNOWN` | 이력을 확인할 수 없어요 | Run 없음, 오래 열려 결과 unknown(`record_state=INCOMPLETE`), 모르는 값, 필수 필드 누락·모순 |

## 3. AI 호출 공개 `AiCallDisclosure` (상태와 별도 축)

`ai_called`가 true → `CALLED`, false → `NOT_CALLED`, 기록 없음·재사용·`INCOMPLETE` → `UNKNOWN`.
**AI를 호출한 뒤 결과를 쓰지 않은 기본 양식(`DEFAULT_FORM` + `CALLED`)을 "AI 미호출/무료"로 표시하지 않습니다**(호출비가 발생할 수 있음, Jira 처리 조건). 성공 상태는 품질·사실을 보증하지 않습니다.

## 4. 원칙

- 개인정보·프롬프트·모델 비밀값은 상태에 넣지 않습니다(코드·불리언만 사용).
- 과거 데이터에 기록이 없으면 `UNKNOWN`입니다. 새 값(알 수 없는 폴백 단계 등)이 생겨도 `UNKNOWN`으로 안전하게 처리됩니다.
- 재사용(`REUSED`)은 원래 결과가 AI였는지 이 Run만으로 알 수 없어 호출 여부를 단정하지 않습니다.

구현(3단계, 2026-11-10): `ChatbotAiGenerationResolver`가 챗봇 대화 이력의 assistant 메시지에 붙입니다. 챗봇은 `ai_execution_run`을 쓰지 않으므로 메시지 상태와 `chatbot_message.generation_json.mode`(AI 서버가 돌려준 값)만 씁니다.
- `LLM` → `AI_GENERATED`·`CALLED`: 최종 답변이 LLM 출력입니다. LLM 생성이 실패하면 AI 서버가 오류를 돌려주고 백엔드는 `FAILED`로 저장하므로, 결과를 버리고 기본 문구로 바꾸는 경로는 없습니다.
- `TRANSACTION` → `DEFAULT_FORM`·`NOT_CALLED`: 실거래 질문은 AI 서버가 질의 재작성·LLM 호출 전에 분기해 DB 집계로만 답합니다(`ai/app/services/chatbot_answer_service.py` `_answer_transaction`).
- `STATIC` → `DEFAULT_FORM`·`UNKNOWN`: 근거 부족 안내 고정 문구입니다. 그 전에 질의 재작성 LLM이 호출됐을 수 있어 '미호출'로 단정하지 않습니다.
- `FAILED` → `FAILED`·`UNKNOWN`, 진행 중 → `IN_PROGRESS`·`UNKNOWN`, 생성 방식 없음·알 수 없는 값·읽기 실패 → `UNKNOWN`·`UNKNOWN`. 사용자 질문은 `null`.
- 실패 메시지의 AI 호출 여부를 구분하려면 기록 필드 추가가 필요합니다(후속).
- **전제(AI 서버 변경 시 지킬 것):** `TRANSACTION` → `NOT_CALLED`는 AI 서버가 실거래 분기 앞에서 LLM(질의 재작성 포함)을 호출하지 않는다는 사실에 기대고 있습니다. 실거래 분기 앞에 LLM 호출을 추가하지 마세요. 추가하면 이 판정(`NOT_CALLED`)을 다시 검토해야 합니다. 새 생성 방식(`mode`)을 추가할 때도 이 표를 같이 고쳐야 하며, 그 전까지 백엔드는 `UNKNOWN`으로 표시합니다.

## 5. 확정 정책 (2026-11-10 사용자 결정 "121 추천안대로, D1은 ②", `policy-decisions.md` P11)

1. **「일부 기본 항목 적용」(부분 폴백)**: 현재 생성 경로에 부분 폴백이 없어 상태를 만들지 않습니다(체크리스트는 AI/CATALOG/HARDCODED 전체 중 하나, 리포트는 LLM/STATIC 전체). 부분 폴백이 생기면 실행 기록에 구분 필드를 먼저 추가합니다.
2. **재생성(D1·D2)**: 리포트만 재생성합니다. 스터디장이 재시도 가능한 실패 리포트에 요청하며(`canRequestRetry`), 재요청 횟수·쿨다운·비용 상한은 두지 않고 모두 기록합니다(2026-11-02 R1 유지). 체크리스트·챗봇 재생성은 제공하지 않습니다.
3. **응답 위치**: 리포트 상세·체크리스트 조회(2단계), 챗봇 대화 이력 assistant 메시지(3단계). 챗봇 질문 전송(`POST`) 응답에는 싣지 않습니다.
4. **화면(4단계)**: 공통 배지 `AiGenerationBadge` — AI로 생성됨 / 기본 양식으로 제공됨(AI 호출 후 미사용이면 "AI 결과를 쓰지 않았어요", 미호출이면 "AI를 쓰지 않았어요") / 이전에 만든 결과 / 생성에 실패했어요 / 이력을 확인할 수 없어요, 생성 중이면 배지 없음. 리포트 상세·체크리스트에는 "만든 방식을 알려 줄 뿐 정확성을 보증하지 않는다"는 안내를 함께 둡니다.
   - **6단계(2026-11-10 사용자 결정)로 화면 표시를 줄였습니다.** 위 상태값과 API 응답, 상태별 원래 문구(`aiGenerationDisplay`)는 그대로이고, 화면은 `aiGenerationCaption`이 고른 작은 회색 글자 하나만 보입니다(배지 모양·색·아이콘·안내 문장 없음).
     - AI 결과(`AI_GENERATED`): 체크리스트 "선택한 조건을 바탕으로 AI가 체크리스트를 구성했어요."(회원 우선순위·목적으로 후보를 고름), 리포트 상세 "스터디원의 임장 기록을 AI가 요약했어요."(2026-11-11: 아파트 이름 바로 아래, 요약이 있을 때만 한 번)
     - 체크리스트 기본 양식(`DEFAULT_FORM`): "기본 체크리스트예요"(개인화 실패 안내, AI 호출 여부는 말하지 않음)
     - 그 밖의 상태와 챗봇 답변: 표시 없음(챗봇 답변마다 붙던 배지 삭제). 챗봇 이름은 "임장 도우미"이고(2026-11-11 사용자 정정), 첫 인사말 말풍선 바로 아래(말풍선 밖)에 "답변은 AI가 작성해요. 중요한 정보는 한 번 더 확인해 주세요."를 한 번만 둡니다.
     - 단지 상세 리포트 카드의 "AI 생성" 배지 삭제(서버 `isAiGenerated`가 값이 없으면 true라 근거 없이 표시될 수 있음, 서버 필드는 유지)
5. **신고·필터·재생성 시 사용자 편집 보호와 원문/AI 구분(AC2)**:
   - 필터(D3): 커뮤니티 금칙어 규칙(BE-028) 중 **즉시 차단 사유이면서 개인정보가 아닌 것(메신저·오픈채팅 초대 링크, 불법 도박·조건만남 홍보)**만 적용합니다. 리포트 공개 전 점검(`reasons`에 `HARMFUL`, 걸린 필드(문장 단위 필드) 공개 보류 → 스터디장이 가림으로 해소), 챗봇 답변 저장(고정 안내로 대체, `generation.mode=FILTERED`, 원래 방식 `filteredFrom`), 챗봇 웹 출처 제목·장소 카드 이름(걸린 출처·카드만 제외)에 적용합니다. 원본 `result_json`과 스터디장 가림은 바꾸지 않고(참여자는 리포트 상세에서 원래 문장을 봅니다), 이미 만든 산출물은 재처리하지 않습니다.
   - 챗봇 `FILTERED` 표시: `DEFAULT_FORM`(AI 결과 미사용), 호출 공개는 `filteredFrom`이 LLM이면 `CALLED`, TRANSACTION이면 `NOT_CALLED`, 그 밖 `UNKNOWN`.
   - 신고(D4): AI 리포트·챗봇 답변 신고 스냅샷 앞에 `[AI 생성 리포트]`·`[AI 생성 답변]`을 붙이고, 참여자 의견 줄은 `참여자 N 의견(AI 요약)`으로 남깁니다(사용자 원문은 넣지 않음). 운영 조치는 공개본 숨김만 하고 원본·가림을 건드리지 않습니다.
   - 재생성: 재생성으로 원본 문장이 바뀌면 그 문장의 가림은 해시가 달라 자동으로 적용되지 않고 다시 위험으로 점검됩니다(가림 행은 지우지 않음).
   - 체크리스트 원문/AI 구분(D4): 항목 `itemSource`(AI_SELECTED / DEFAULT_TEMPLATE / USER_ADDED, 기록 이전 null). 앱은 직접 추가 항목에 "직접 추가"를 표시합니다.

## 6. 일정

- 선행 ADMIN-002(208)·FE-013·014(119·120): 완료.
- 2단계(2026-11-09): 리포트 상세·체크리스트 조회 응답 연결. 3단계(2026-11-10): 챗봇 메시지 연결.
- 4단계(2026-11-10): AC2와 화면 배지(위 §5).
