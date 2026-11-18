import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it } from 'vitest';

import FieldVisitList, { type FieldVisitListProps } from './FieldVisitList';
import { MOCK_OVERVIEW } from './fieldVisitFixtures';
import { sortItems } from './overviewModel';

const noop = () => undefined;
const render = (props: Partial<FieldVisitListProps>) =>
  renderToStaticMarkup(
    createElement(FieldVisitList, {
      items: MOCK_OVERVIEW.items,
      selectedStudyId: null,
      selectedApartmentId: null,
      onSelectStudy: noop,
      ...props,
    }),
  );

describe('FieldVisitList 렌더', () => {
  it('상태·시각(KST)·참여 인원·시작 지연을 보여 주고 개인 식별 정보는 없다', () => {
    const html = render({ items: sortItems(MOCK_OVERVIEW.items) });
    expect(html).toContain('진행 중');
    expect(html).toContain('시작 지연');
    expect(html).toContain('09:10');
    expect(html).toContain('참여 3명');
    expect(html).toContain('모의 좌표 없음 단지');
    expect(html).not.toContain('참여 0명');
  });

  it('선택한 스터디는 aria-pressed 로 표시되고 빈 목록은 안내 문구를 보여 준다', () => {
    const selected = render({ selectedStudyId: 12, selectedApartmentId: 5 });
    expect(selected.match(/aria-pressed="true"/g)).toHaveLength(1);
    const empty = render({ items: [], emptyText: '이 날짜에는 임장 일정이 없어요.' });
    expect(empty).toContain('이 날짜에는 임장 일정이 없어요.');
  });
});
