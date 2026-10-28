import { BRAND } from '@/brand';

import type { FieldVisitOverview, VisitCounts, VisitItem, VisitMarker, VisitState } from './types';

/** 화면 표시 순서이자 지도 마커 대표 상태의 우선순위(앞이 우선). */
export const STATE_ORDER: readonly VisitState[] = ['IN_PROGRESS', 'SCHEDULED', 'ENDED', 'CANCELED'];

export const STATE_LABEL: Record<VisitState, string> = {
  SCHEDULED: '예정',
  IN_PROGRESS: '진행 중',
  ENDED: '종료',
  CANCELED: '취소',
};

export const STATE_COLOR: Record<VisitState, string> = {
  IN_PROGRESS: BRAND.primary,
  SCHEDULED: BRAND.info,
  ENDED: BRAND.muted,
  CANCELED: BRAND.error,
};

const KST_OFFSET_MS = 9 * 60 * 60 * 1000;

/** UTC ISO 시각을 KST(UTC+9) 기준 {hour, minute} 로. 잘못된 값이면 null. */
export function kstClock(iso: string | null): { hour: number; minute: number } | null {
  if (!iso) return null;
  const ms = Date.parse(iso);
  if (Number.isNaN(ms)) return null;
  const kst = new Date(ms + KST_OFFSET_MS);
  return { hour: kst.getUTCHours(), minute: kst.getUTCMinutes() };
}

export function formatKstTime(iso: string | null): string {
  const clock = kstClock(iso);
  if (!clock) return '-';
  return `${String(clock.hour).padStart(2, '0')}:${String(clock.minute).padStart(2, '0')}`;
}

/** 목록 시각 필터·정렬의 기준: 실제 시작이 있으면 그것, 없으면 예정 시각. */
export function itemTime(item: VisitItem): string | null {
  return item.sessionStartedAt ?? item.scheduledStartAt;
}

export interface VisitFilter {
  /** 비어 있으면 전체 상태 */
  states: readonly VisitState[];
  /** KST 시(0~23). 둘 다 포함 범위. 한쪽만 줘도 된다. */
  hourFrom?: number;
  hourTo?: number;
  apartmentId?: number | null;
}

export const NO_FILTER: VisitFilter = { states: [] };

export function filterItems(items: readonly VisitItem[], filter: VisitFilter): VisitItem[] {
  return items.filter((item) => {
    if (filter.states.length > 0 && !filter.states.includes(item.state)) return false;
    if (filter.apartmentId != null && item.apartmentId !== filter.apartmentId) return false;
    if (filter.hourFrom !== undefined || filter.hourTo !== undefined) {
      const clock = kstClock(itemTime(item));
      // 시각을 알 수 없는 건은 시각 필터를 걸면 숨긴다(필터 밖으로 임의 포함하지 않는다).
      if (!clock) return false;
      if (filter.hourFrom !== undefined && clock.hour < filter.hourFrom) return false;
      if (filter.hourTo !== undefined && clock.hour > filter.hourTo) return false;
    }
    return true;
  });
}

/** 목록 정렬: 상태 우선순위 → 시각 → 스터디 번호. 입력은 바꾸지 않는다. */
export function sortItems(items: readonly VisitItem[]): VisitItem[] {
  return [...items].sort((a, b) => {
    const byState = STATE_ORDER.indexOf(a.state) - STATE_ORDER.indexOf(b.state);
    if (byState !== 0) return byState;
    const ta = Date.parse(itemTime(a) ?? '') || Number.MAX_SAFE_INTEGER;
    const tb = Date.parse(itemTime(b) ?? '') || Number.MAX_SAFE_INTEGER;
    return ta - tb || a.studyId - b.studyId;
  });
}

export function countByState(items: readonly VisitItem[]): VisitCounts {
  const counts: VisitCounts = { scheduled: 0, inProgress: 0, ended: 0, canceled: 0 };
  for (const item of items) {
    if (item.state === 'SCHEDULED') counts.scheduled += 1;
    else if (item.state === 'IN_PROGRESS') counts.inProgress += 1;
    else if (item.state === 'ENDED') counts.ended += 1;
    else counts.canceled += 1;
  }
  return counts;
}

export function totalOf(counts: VisitCounts): number {
  return counts.scheduled + counts.inProgress + counts.ended + counts.canceled;
}

/** 단지에 여러 상태가 섞여 있을 때 마커 색을 정하는 대표 상태. */
export function dominantState(counts: VisitCounts): VisitState | null {
  if (counts.inProgress > 0) return 'IN_PROGRESS';
  if (counts.scheduled > 0) return 'SCHEDULED';
  if (counts.ended > 0) return 'ENDED';
  if (counts.canceled > 0) return 'CANCELED';
  return null;
}

export interface MarkerView {
  apartmentId: number;
  apartmentName: string;
  latitude: number;
  longitude: number;
  /** 필터가 적용된 목록 기준 건수 */
  counts: VisitCounts;
  total: number;
  state: VisitState;
}

export interface UnmappedApartment {
  apartmentId: number;
  apartmentName: string;
  total: number;
}

export interface MapModel {
  mapped: MarkerView[];
  /** 좌표가 없거나 마커 정보가 없어 지도에 못 올리는 단지. 목록에는 그대로 남는다. */
  unmapped: UnmappedApartment[];
}

/**
 * 필터가 적용된 목록으로 지도 마커를 만든다. 건수는 서버 마커가 아니라 목록(visible) 기준으로 다시 세서
 * 필터와 지도가 항상 같은 숫자를 보여 주게 하고, 좌표는 서버 마커에서만 가져온다.
 */
export function buildMapModel(
  overview: FieldVisitOverview,
  visible: readonly VisitItem[],
): MapModel {
  const markerById = new Map<number, VisitMarker>(overview.markers.map((m) => [m.apartmentId, m]));
  const grouped = new Map<number, VisitItem[]>();
  for (const item of visible) {
    const list = grouped.get(item.apartmentId);
    if (list) list.push(item);
    else grouped.set(item.apartmentId, [item]);
  }
  const mapped: MarkerView[] = [];
  const unmapped: UnmappedApartment[] = [];
  for (const [apartmentId, items] of grouped) {
    const counts = countByState(items);
    const marker = markerById.get(apartmentId);
    const state = dominantState(counts);
    if (
      marker &&
      marker.coordinateAvailable &&
      marker.latitude !== null &&
      marker.longitude !== null &&
      state
    ) {
      mapped.push({
        apartmentId,
        apartmentName: marker.apartmentName,
        latitude: marker.latitude,
        longitude: marker.longitude,
        counts,
        total: items.length,
        state,
      });
    } else {
      unmapped.push({
        apartmentId,
        apartmentName: marker?.apartmentName ?? items[0].apartmentName,
        total: items.length,
      });
    }
  }
  mapped.sort((a, b) => a.apartmentId - b.apartmentId);
  unmapped.sort((a, b) => a.apartmentId - b.apartmentId);
  return { mapped, unmapped };
}

export interface Selection {
  apartmentId: number | null;
  studyId: number | null;
}

export const NO_SELECTION: Selection = { apartmentId: null, studyId: null };

/** 지도에서 단지 마커를 누르면 그 단지를 선택하고, 이미 선택된 단지를 다시 누르면 해제한다. */
export function selectApartment(current: Selection, apartmentId: number): Selection {
  if (current.apartmentId === apartmentId) return NO_SELECTION;
  return { apartmentId, studyId: null };
}

/** 목록에서 스터디를 누르면 그 스터디와 소속 단지를 함께 선택한다(지도가 같은 단지로 이동). */
export function selectStudy(
  current: Selection,
  items: readonly VisitItem[],
  studyId: number,
): Selection {
  if (current.studyId === studyId) return NO_SELECTION;
  const item = items.find((i) => i.studyId === studyId);
  return item ? { apartmentId: item.apartmentId, studyId } : current;
}

/** 필터·새로고침으로 선택한 대상이 목록에서 사라졌으면 선택을 정리한다. */
export function reconcileSelection(current: Selection, visible: readonly VisitItem[]): Selection {
  const studyOk = current.studyId === null || visible.some((i) => i.studyId === current.studyId);
  const apartmentOk =
    current.apartmentId === null || visible.some((i) => i.apartmentId === current.apartmentId);
  return studyOk && apartmentOk ? current : NO_SELECTION;
}

export function emptyMessage(
  overview: FieldVisitOverview,
  visible: readonly VisitItem[],
): string | null {
  if (visible.length > 0) return null;
  return overview.items.length === 0
    ? '이 날짜에는 임장 일정이 없어요.'
    : '선택한 조건에 맞는 임장이 없어요.';
}
