/**
 * 관리자 당일 임장 현황(MENTOR-11, GET /api/v1/admin/apartment/field-visits/overview) 응답 타입.
 * 백엔드 FieldVisitOverviewResponse 와 1:1 이며 회원 식별자·개인 GPS·연락처는 계약에 없습니다.
 * 계약은 DRAFT(docs/contracts/admin-field-visit-overview-DRAFT.md)라 확정 전에 바뀔 수 있습니다.
 */
export type VisitState = 'SCHEDULED' | 'IN_PROGRESS' | 'ENDED' | 'CANCELED';

export interface VisitCounts {
  scheduled: number;
  inProgress: number;
  ended: number;
  canceled: number;
}

export interface VisitItem {
  studyId: number;
  studyTitle: string;
  state: VisitState;
  scheduledStartAt: string | null;
  sessionStartedAt: string | null;
  sessionEndedAt: string | null;
  apartmentId: number;
  apartmentName: string;
  districtName: string | null;
  activeParticipantCount: number;
  startOverdue: boolean;
}

export interface VisitMarker {
  apartmentId: number;
  apartmentName: string;
  coordinateAvailable: boolean;
  latitude: number | null;
  longitude: number | null;
  counts: VisitCounts;
}

export interface FieldVisitOverview {
  date: string;
  generatedAt: string;
  counts: VisitCounts;
  items: VisitItem[];
  markers: VisitMarker[];
}
