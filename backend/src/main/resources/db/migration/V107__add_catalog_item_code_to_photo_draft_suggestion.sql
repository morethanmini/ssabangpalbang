-- BE-076/AI-005 전체 목록 추천: 내 체크리스트에 없는 항목은 checklist_item_id 대신 목록 항목 코드로 저장한다.
-- 되돌리기: item_code가 찬 행을 지운 뒤 인덱스·제약·열을 지우고 checklist_item_id NOT NULL을 되돌린다.
ALTER TABLE field_photo_draft_suggestion
    ALTER COLUMN checklist_item_id DROP NOT NULL,
    ADD COLUMN item_code VARCHAR(64) NULL,
    ADD CONSTRAINT ck_field_photo_draft_suggestion_target
        CHECK ((checklist_item_id IS NULL) <> (item_code IS NULL));

-- 기존 UNIQUE (draft_id, checklist_item_id)는 NULL끼리 겹치지 않으므로 그대로 두고, 목록 항목은 따로 막는다.
CREATE UNIQUE INDEX uk_field_photo_draft_suggestion_item_code
    ON field_photo_draft_suggestion (draft_id, item_code)
    WHERE item_code IS NOT NULL;

COMMENT ON COLUMN field_photo_draft_suggestion.item_code IS
    '전체 체크리스트 목록 항목 코드. 내 체크리스트에 없는 항목 추천일 때만 채우고, 그때 checklist_item_id는 NULL';
