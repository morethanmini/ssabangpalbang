import { ApiError, request } from '@/api/client';

import type { FieldVisitOverview, VisitCounts, VisitItem, VisitMarker, VisitState } from './types';

const STATES: readonly VisitState[] = ['SCHEDULED', 'IN_PROGRESS', 'ENDED', 'CANCELED'];

const invalid = () =>
  new ApiError(502, null, '임장 현황 응답을 확인할 수 없어요. 다시 불러와 주세요.');

function object(value: unknown): Record<string, unknown> {
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw invalid();
  return value as Record<string, unknown>;
}
function count(value: unknown): number {
  if (typeof value !== 'number' || !Number.isSafeInteger(value) || value < 0) throw invalid();
  return value;
}
function id(value: unknown): number {
  if (typeof value !== 'number' || !Number.isSafeInteger(value) || value < 1) throw invalid();
  return value;
}
function text(value: unknown): string {
  if (typeof value !== 'string') throw invalid();
  return value;
}
function nullableText(value: unknown): string | null {
  return value == null ? null : text(value);
}
function counts(value: unknown): VisitCounts {
  const o = object(value);
  return {
    scheduled: count(o.scheduled),
    inProgress: count(o.inProgress),
    ended: count(o.ended),
    canceled: count(o.canceled),
  };
}
function item(value: unknown): VisitItem {
  const o = object(value);
  const state = o.state;
  if (!STATES.includes(state as VisitState)) throw invalid();
  if (typeof o.startOverdue !== 'boolean') throw invalid();
  return {
    studyId: id(o.studyId),
    studyTitle: text(o.studyTitle),
    state: state as VisitState,
    scheduledStartAt: nullableText(o.scheduledStartAt),
    sessionStartedAt: nullableText(o.sessionStartedAt),
    sessionEndedAt: nullableText(o.sessionEndedAt),
    apartmentId: id(o.apartmentId),
    apartmentName: text(o.apartmentName),
    districtName: nullableText(o.districtName),
    activeParticipantCount: count(o.activeParticipantCount),
    startOverdue: o.startOverdue,
  };
}
function marker(value: unknown): VisitMarker {
  const o = object(value);
  if (typeof o.coordinateAvailable !== 'boolean') throw invalid();
  const lat = o.latitude;
  const lng = o.longitude;
  // 좌표를 쓸 수 없다고 했거나 숫자가 아니면 지도에 올리지 않는다(0,0 같은 값은 서버가 이미 걸렀다).
  const usable =
    o.coordinateAvailable &&
    typeof lat === 'number' &&
    typeof lng === 'number' &&
    Number.isFinite(lat) &&
    Number.isFinite(lng) &&
    Math.abs(lat) <= 90 &&
    Math.abs(lng) <= 180;
  return {
    apartmentId: id(o.apartmentId),
    apartmentName: text(o.apartmentName),
    coordinateAvailable: usable,
    latitude: usable ? (lat as number) : null,
    longitude: usable ? (lng as number) : null,
    counts: counts(o.counts),
  };
}

export function parseOverview(raw: unknown): FieldVisitOverview {
  const o = object(raw);
  if (!Array.isArray(o.items) || !Array.isArray(o.markers)) throw invalid();
  return {
    date: text(o.date),
    generatedAt: text(o.generatedAt),
    counts: counts(o.counts),
    items: o.items.map(item),
    markers: o.markers.map(marker),
  };
}

/** date 는 YYYY-MM-DD(KST 기준 하루). 생략하면 서버가 오늘로 본다. */
export async function loadFieldVisitOverview(
  date?: string,
  signal?: AbortSignal,
): Promise<FieldVisitOverview> {
  const data = await request<unknown>('/apartment/field-visits/overview', {
    query: { date },
    signal,
  });
  return parseOverview(data);
}
