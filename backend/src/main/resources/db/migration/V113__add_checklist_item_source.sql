-- S15P31F104-121 AI-014 AC2(정책 P11-D4): 체크리스트 항목의 출처(원문/AI 구분).
-- 기존 행은 AI 선택·기본 양식·직접 추가를 구분할 기록이 없어 채우지 않는다(NULL = 알 수 없음).
ALTER TABLE checklist_item
    ADD COLUMN item_source VARCHAR(20);

ALTER TABLE checklist_item
    ADD CONSTRAINT ck_checklist_item_source
        CHECK (item_source IS NULL OR item_source IN ('AI_SELECTED', 'DEFAULT_TEMPLATE', 'USER_ADDED'));

COMMENT ON COLUMN checklist_item.item_source IS
    '항목 출처: AI_SELECTED(AI 선택) / DEFAULT_TEMPLATE(기본 양식) / USER_ADDED(직접 추가). NULL은 기록 없음.';
