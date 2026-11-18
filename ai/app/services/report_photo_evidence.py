"""AI-006: 사용자가 확정해 적용한 사진 관찰문을 리포트 근거로 다루는 공통 규칙.

- 사진 초안을 적용하면 백엔드가 고른 항목마다 TEXT 기록을 만든다. 같은 관찰(draftId·observationId)을
  여러 항목에 적용해도 관찰은 하나이므로, 같은 category 안에서는 첫 기록 하나만 근거로 쓴다.
- 고르지 않은 추천, 취소한 초안, 적용하지 않은 초안은 백엔드에서 기록이 되지 않으므로 여기까지 오지 않는다.
  분석이 대체 결과(FALLBACK)로 끝난 초안도 사용자가 적용하지 않으면 오지 않는다. 사용자가 직접 문장을 써서
  적용하면 그 문장은 사용자가 확정한 것이므로 observationId 없는 기록으로 온다.
- 사용자가 추천 없이 직접 고른 항목(observationId 없음)은 항목마다 쓴 문장이 다를 수 있어 묶지 않는다.
"""

from __future__ import annotations

from typing import Any

from app.schemas.report_input import NormalizedReportSource

PHOTO_OBSERVATION_ORIGIN = "PHOTO_OBSERVATION"


def photo_observation_key(source: NormalizedReportSource) -> tuple[int, str] | None:
    """같은 관찰로 묶을 키. 사진 관찰이 아니거나 직접 고른 항목이면 None."""
    observation = getattr(source, "photoObservation", None)
    if observation is None or observation.observationId is None:
        return None
    return (observation.draftId, observation.observationId)


def is_duplicate_photo_observation(
    source: NormalizedReportSource,
    category: str,
    seen: set[tuple[int, str, str]],
) -> bool:
    """같은 category에서 이미 쓴 관찰이면 True. 처음 보면 seen에 넣고 False."""
    key = photo_observation_key(source)
    if key is None:
        return False
    marker = (key[0], key[1], category)
    if marker in seen:
        return True
    seen.add(marker)
    return False


def photo_observation_payload(source: NormalizedReportSource) -> dict[str, Any] | None:
    """LLM에 넘기는 출처 표시. 사진 관찰문이 아니면 None(필드를 넣지 않는다)."""
    observation = getattr(source, "photoObservation", None)
    if observation is None:
        return None
    payload: dict[str, Any] = {"origin": PHOTO_OBSERVATION_ORIGIN}
    if observation.userEdited is not None:
        payload["userEdited"] = observation.userEdited
    return payload
