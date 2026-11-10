/**
 * AI-019 팔방이 음성 — 화면과 무관한 규칙만 둡니다(node --test로 확인).
 *
 * 서버는 같은 요청을 다시 보낼 때마다 음성 준비 상태를 알려 줍니다.
 * READY면 재생하고, DISABLED·FAILED면 문장만, NONE이면 아무것도 하지 않습니다.
 */
export type PalbangiState = 'DISABLED' | 'NONE' | 'PREPARING' | 'READY' | 'FAILED';

export interface PalbangiSpeech {
  state: PalbangiState;
  text: string | null;
  audioUrl: string | null;
  audioUrlExpiresAt: string | null;
}

/** 다시 물어보는 간격과, 이만큼 기다려도 안 되면 포기하는 시간. */
export const PALBANGI_POLL_INTERVAL_MS = 2_000;
export const PALBANGI_GIVE_UP_MS = 60_000;

export function shouldKeepWaiting(state: PalbangiState | undefined, waitedMs: number): boolean {
  return (state === undefined || state === 'PREPARING') && waitedMs < PALBANGI_GIVE_UP_MS;
}

/** 재생 주소가 곧 만료되면 새로 받아야 합니다(서명 주소). */
export function isPlayable(speech: PalbangiSpeech | null | undefined, now = Date.now()): boolean {
  if (!speech || speech.state !== 'READY' || !speech.audioUrl) return false;
  if (!speech.audioUrlExpiresAt) return true;
  return Date.parse(speech.audioUrlExpiresAt) - now > 5_000;
}

export const palbangiPaths = {
  reportSummary: (reportId: number) => `/api/v1/reports/${reportId}/speech/summary`,
  visitWrapUp: (reportId: number) => `/api/v1/reports/${reportId}/speech/wrap-up`,
  photoSuggestions: (studyId: number, draftId: number) =>
    `/api/v1/studies/${studyId}/field-visit/photo-drafts/${draftId}/speech`,
};
