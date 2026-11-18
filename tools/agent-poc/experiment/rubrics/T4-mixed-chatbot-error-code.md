# T4-mixed-chatbot-error-code 채점 기준표 (블라인드: 조건 표시 없이 채점)

- 근거: S15P31F104-23 / 원래 MR merge 95db2555 / 명세 `SPEC_FROZEN_V1`
- 각 항목 충족(1)·미충족(0). 판단 불가면 '판단 불가'로 적고 0으로 세지 않는다.

1. RestChatbotAiClient가 detail.code를 [A-Z][A-Z0-9_]{2,39} 형식일 때만 추출하고(형식 불일치·비JSON·숫자·소문자·40자 초과는 null), 예외 메시지에 상태 코드와 코드를 넣되 본문 메시지·cause는 넣지 않는다.
2. RAG_DISABLED(503)는 isDisabled()=true, isRetryable()=false이며 그 외 기존 재시도 분류(408/429/5xx 재시도, 400/404/422 불가, 연결 실패 재시도)가 유지된다.
3. ChatbotAnswerWriter가 RAG_DISABLED이면 generate와 recover 모두 FAILED로 끝내며 UNAVAILABLE_FAIL_REASON(내부 코드/상태 미포함)을 저장하고 lastMessageAt을 갱신한다. 일반 일시 장애는 기존 일반 문구/복구 시 PENDING 복귀를 유지한다.
4. FastAPI 라우트가 모든 실패 경로에서 `code=... messageId=...` (+ cause 클래스명, providerStatus) 형식 경고 로그를 남기고 질문·예외 원문(DB 계정, 제공자 오류)을 로그와 응답에 노출하지 않는다.
5. 502/503 응답의 status와 detail.code는 기존 값을 유지하고, 정상 경로(200 응답)와 기존 테스트가 깨지지 않으며 docs/API.md에 변경이 기록된다.

## 회귀
- 기존 테스트가 새로 깨졌으면 건수를 적는다(채점 단계 로그 기준).
