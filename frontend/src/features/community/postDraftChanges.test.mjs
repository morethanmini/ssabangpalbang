import assert from 'node:assert/strict';
import { test } from 'node:test';
import { hasPostDraftChanges as dirty, EMPTY_POST_DRAFT as empty } from './postDraftChanges.ts';

test('빈 폼·수정 없이 열린 편집·되돌린 입력은 즉시 나간다', () => {
  const saved = {...empty, title: '첫 글', category: '정보게시판', photoIds: [8,9]};
  assert.equal(dirty(empty, {...empty}), false);
  assert.equal(dirty(saved, {...saved, photoIds: [8,9]}), false);
});
test('미등록 본문·카테고리·선택 단지·업로드 중 사진과 편집 사진 순서 변경을 보호한다', () => {
  for (const field of [{body:'메모'}, {title:'제목'}, {category:'자유게시판'}, {apartmentId:9}, {photoIds:[null]}])
    assert.equal(dirty(empty, {...empty, ...field}), true);
  assert.equal(dirty({...empty,photoIds:[1,2]}, {...empty,photoIds:[2,1]}), true);
});
