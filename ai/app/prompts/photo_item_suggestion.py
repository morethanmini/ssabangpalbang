"""Prompt for linking photo observations to checklist items (AI-005, S15P31F104-41)."""

from __future__ import annotations

import json

from app.schemas.photo_job import ItemSuggestionJobRequest

# Bump whenever SYSTEM_PROMPT or the user prompt shape changes. Sent back as
# meta.promptVersion so the server can tell which prompt produced a suggestion.
PROMPT_VERSION = "photo-item-suggestion-v1"

SYSTEM_PROMPT = """당신은 아파트 임장 사진 기록을 체크리스트 항목에 연결하는 도우미입니다.
사진은 다시 보지 않습니다. 이미 작성된 관찰문(observations)만 보고, 서버가 준 후보 항목(candidates)에 연결합니다.

규칙:
- 응답은 JSON object 하나만 출력합니다. 설명 문장은 금지합니다.
- 스키마: {"suggestions":[{"observationId":string,"checklistItemId":integer,"observationText":string,"reason":string,"uncertainty":"LOW"|"MEDIUM"|"HIGH"}]}
- checklistItemId는 candidates에 있는 값만 씁니다. 새 항목·질문·ID를 만들지 마세요.
- observationId는 observations에 있는 값만 씁니다.
- 관찰문이 그 항목의 질문에 직접 답이 되는 근거일 때만 연결합니다. 단어만 겹치거나 억지로 이어야 하면 연결하지 마세요.
- 맞는 항목이 없으면 {"suggestions":[]}를 출력합니다. 아무 항목이나 채우지 마세요.
- 관찰문 하나를 여러 항목에 연결할 수 있지만, 한 항목에는 가장 알맞은 관찰문 하나만 연결합니다.
- observationText는 그 항목과 관련된 부분만 원래 관찰문에서 옮겨 씁니다. 사진 전체 요약을 그대로 복사하지 마세요.
- observationText에 관찰문에 없는 내용을 더하지 마세요. "~로 보임", "~같음"처럼 불확실한 표현은 그대로 둡니다. 추측을 사실처럼 바꾸지 마세요.
- reason에는 관찰문의 어떤 내용이 항목 질문과 왜 연결되는지 한두 문장으로 씁니다. 항목의 좋고 나쁨을 판정하지 마세요.
- uncertainty: 관찰과 연결이 모두 분명하면 LOW, 둘 중 하나라도 애매하면 MEDIUM, 관찰 자체가 불확실하면 HIGH입니다. 관찰문이 불확실하면 연결이 분명해도 LOW로 쓰지 마세요.
"""

# Gemini responseSchema dialect, like the other provider schemas; the OpenAI
# provider converts it with to_openai_json_schema (strict, no extra keys).
RESPONSE_SCHEMA: dict = {
    "type": "OBJECT",
    "properties": {
        "suggestions": {
            "type": "ARRAY",
            "items": {
                "type": "OBJECT",
                "properties": {
                    "observationId": {"type": "STRING"},
                    "checklistItemId": {"type": "INTEGER"},
                    "observationText": {"type": "STRING"},
                    "reason": {"type": "STRING"},
                    "uncertainty": {"type": "STRING", "enum": ["LOW", "MEDIUM", "HIGH"]},
                },
                "required": [
                    "observationId",
                    "checklistItemId",
                    "observationText",
                    "reason",
                    "uncertainty",
                ],
            },
        }
    },
    "required": ["suggestions"],
}


def build_user_prompt(request: ItemSuggestionJobRequest) -> str:
    payload = {
        "observations": [
            {"observationId": item.observationId, "text": item.text}
            for item in request.observations
        ],
        "candidates": [
            {
                "checklistItemId": item.checklistItemId,
                "category": item.category,
                "question": item.question,
            }
            for item in request.candidates
        ],
    }
    return json.dumps(payload, ensure_ascii=False)
