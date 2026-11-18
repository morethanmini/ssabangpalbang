import { describe, expect, it } from 'vitest';

import { EMPTY_OVERVIEW, MOCK_OVERVIEW } from './fieldVisitFixtures';
import {
  buildMapModel,
  countByState,
  dominantState,
  emptyMessage,
  filterItems,
  formatKstTime,
  NO_FILTER,
  NO_SELECTION,
  reconcileSelection,
  selectApartment,
  selectStudy,
  sortItems,
} from './overviewModel';

const items = MOCK_OVERVIEW.items;

describe('KST 시각', () => {
  it('UTC 를 KST(+9)로 표시하고 잘못된 값은 대시로 둔다', () => {
    expect(formatKstTime('2026-10-28T00:10:00Z')).toBe('09:10');
    expect(formatKstTime('2026-10-27T15:00:00Z')).toBe('00:00');
    expect(formatKstTime(null)).toBe('-');
    expect(formatKstTime('not-a-date')).toBe('-');
  });
});

describe('필터', () => {
  it('필터가 없으면 모두, 상태 필터는 해당 상태만 남긴다', () => {
    expect(filterItems(items, NO_FILTER)).toHaveLength(items.length);
    expect(filterItems(items, { states: ['IN_PROGRESS'] }).map((i) => i.studyId)).toEqual([11, 14]);
    expect(filterItems(items, { states: ['ENDED', 'CANCELED'] }).map((i) => i.studyId)).toEqual([
      15, 16,
    ]);
  });

  it('시각 필터는 KST 시 기준이고 실제 시작이 있으면 그것을 쓴다', () => {
    // 14번: 예정은 23:00 KST 이지만 실제 시작 23:30 KST → 23시
    expect(filterItems(items, { states: [], hourFrom: 23 }).map((i) => i.studyId)).toEqual([14]);
    expect(
      filterItems(items, { states: [], hourFrom: 9, hourTo: 10 }).map((i) => i.studyId),
    ).toEqual([11, 13]);
  });

  it('시각을 알 수 없는 건은 시각 필터에서 숨긴다', () => {
    const broken = { ...items[0], scheduledStartAt: null, sessionStartedAt: null };
    expect(filterItems([broken], { states: [], hourFrom: 0 })).toHaveLength(0);
    expect(filterItems([broken], NO_FILTER)).toHaveLength(1);
  });

  it('단지 필터와 정렬(진행 중 → 예정 → 종료 → 취소, 시각순)', () => {
    expect(filterItems(items, { states: [], apartmentId: 5 }).map((i) => i.studyId)).toEqual([
      11, 12,
    ]);
    expect(sortItems(items).map((i) => i.studyId)).toEqual([14, 11, 13, 12, 15, 16]);
  });
});

describe('마커 모델', () => {
  it('같은 단지의 여러 스터디를 한 마커로 합치고 진행 중이 대표 상태다', () => {
    const { mapped } = buildMapModel(MOCK_OVERVIEW, items);
    const a = mapped.find((m) => m.apartmentId === 5);
    expect(a).toMatchObject({
      total: 2,
      state: 'IN_PROGRESS',
      counts: { scheduled: 1, inProgress: 1 },
    });
    expect(mapped).toHaveLength(4);
  });

  it('좌표가 없는 단지는 지도에서 빼고 따로 알려 주되 목록에는 그대로 남긴다', () => {
    const model = buildMapModel(MOCK_OVERVIEW, items);
    expect(model.unmapped).toEqual([
      { apartmentId: 9, apartmentName: '모의 좌표 없음 단지', total: 1 },
    ]);
    expect(model.mapped.some((m) => m.apartmentId === 9)).toBe(false);
  });

  it('마커 정보가 응답에 없는 단지도 지도에 올리지 않고 따로 알려 준다', () => {
    const model = buildMapModel({ ...MOCK_OVERVIEW, markers: [] }, items);
    expect(model.mapped).toHaveLength(0);
    expect(model.unmapped).toHaveLength(5);
  });

  it('건수는 필터가 적용된 목록 기준이라 지도와 목록 숫자가 같다', () => {
    const visible = filterItems(items, { states: ['SCHEDULED'] });
    const { mapped } = buildMapModel(MOCK_OVERVIEW, visible);
    expect(mapped.find((m) => m.apartmentId === 5)).toMatchObject({ total: 1, state: 'SCHEDULED' });
    expect(mapped.find((m) => m.apartmentId === 7)).toBeUndefined();
    expect(mapped.reduce((n, m) => n + m.total, 0)).toBe(visible.length);
  });

  it('빈 응답이면 마커가 없고 안내 문구가 나온다', () => {
    expect(buildMapModel(EMPTY_OVERVIEW, [])).toEqual({ mapped: [], unmapped: [] });
    expect(emptyMessage(EMPTY_OVERVIEW, [])).toBe('이 날짜에는 임장 일정이 없어요.');
    expect(emptyMessage(MOCK_OVERVIEW, [])).toBe('선택한 조건에 맞는 임장이 없어요.');
    expect(emptyMessage(MOCK_OVERVIEW, items)).toBeNull();
  });

  it('건수 집계와 대표 상태', () => {
    expect(countByState(items)).toEqual(MOCK_OVERVIEW.counts);
    expect(dominantState({ scheduled: 0, inProgress: 0, ended: 0, canceled: 0 })).toBeNull();
    expect(dominantState({ scheduled: 1, inProgress: 0, ended: 3, canceled: 0 })).toBe('SCHEDULED');
  });
});

describe('목록-지도 선택 동기화', () => {
  it('목록에서 스터디를 누르면 소속 단지가 함께 선택되고 다시 누르면 해제된다', () => {
    const s = selectStudy(NO_SELECTION, items, 12);
    expect(s).toEqual({ apartmentId: 5, studyId: 12 });
    expect(selectStudy(s, items, 12)).toEqual(NO_SELECTION);
    expect(selectStudy(NO_SELECTION, items, 9999)).toEqual(NO_SELECTION);
  });

  it('지도에서 단지를 누르면 단지만 선택하고 스터디 선택은 비운다', () => {
    const s = selectApartment({ apartmentId: 6, studyId: 13 }, 5);
    expect(s).toEqual({ apartmentId: 5, studyId: null });
    expect(selectApartment(s, 5)).toEqual(NO_SELECTION);
  });

  it('필터로 선택 대상이 사라지면 선택을 정리한다', () => {
    const visible = filterItems(items, { states: ['ENDED'] });
    expect(reconcileSelection({ apartmentId: 5, studyId: 11 }, visible)).toEqual(NO_SELECTION);
    expect(reconcileSelection({ apartmentId: 8, studyId: 15 }, visible)).toEqual({
      apartmentId: 8,
      studyId: 15,
    });
  });
});

describe('개인정보·모의 데이터 경계', () => {
  it('타입과 모의 응답에 회원 식별자·GPS·연락처 필드가 없다', () => {
    const json = JSON.stringify(MOCK_OVERVIEW);
    for (const forbidden of ['memberId', 'nickname', 'phone', 'email', 'trackPoints', 'route']) {
      expect(json).not.toContain(forbidden);
    }
  });

  it('화면 코드는 모의 데이터를 import 하지 않는다', () => {
    const sources = import.meta.glob<string>(
      ['./*.ts', './*.tsx', '!./*.test.ts', '!./fieldVisitFixtures.ts'],
      {
        query: '?raw',
        import: 'default',
        eager: true,
      },
    );
    expect(Object.keys(sources).length).toBeGreaterThanOrEqual(5);
    const offenders = Object.entries(sources)
      .filter(([, code]) => code.includes('fieldVisitFixtures'))
      .map(([file]) => file);
    expect(offenders).toEqual([]);
  });
});
