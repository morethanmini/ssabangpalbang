-- AI-009(S15P31F104-46): 단지 특성(준공 30년 이상, 세대당 주차 1대 미만) 때문에 더 넣은 체크리스트 항목의 이유.
-- 공통 기준으로 고른 항목과 기존 항목은 NULL. 화면에 "왜 이 항목이 들어갔는지" 보여 준다.
ALTER TABLE checklist_item
    ADD COLUMN selection_reason VARCHAR(200) NULL;

COMMENT ON COLUMN checklist_item.selection_reason IS '단지 특성 때문에 넣은 항목의 이유(AI-009). 없으면 NULL';
