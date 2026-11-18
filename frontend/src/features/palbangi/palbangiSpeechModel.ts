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
export const PALBANGI_POLL_INTERVAL_MS = 1_000;
export const PALBANGI_GIVE_UP_MS = 60_000;

/** 자동 재생 화면(사진 분석)이 결과를 음성과 함께 보여 주려고 기다리는 최대 시간. */
export const PALBANGI_SYNC_HOLD_MS = 10_000;

/**
 * 음성이 아직 준비 중이면 결과 화면을 잠깐 미룹니다. 음성을 못 쓰는 경우(꺼짐·말할 것 없음·실패)나
 * 이미 읽었거나 기다릴 시간이 지났으면 바로 보여 줍니다.
 */
export function shouldHoldForVoice(input: {
  active: boolean;
  autoPlay: boolean;
  played: boolean;
  state: PalbangiState | undefined;
  holdExpired: boolean;
}): boolean {
  const { active, autoPlay, played, state, holdExpired } = input;
  if (!active || !autoPlay || played || holdExpired) return false;
  return state === undefined || state === 'PREPARING' || state === 'READY';
}

/** 재생바 표시용 진행률(0~1). 길이를 아직 모르면 0. */
export function progressRatio(position: number, duration: number): number {
  if (!(duration > 0) || !(position > 0)) return 0;
  return Math.min(1, position / duration);
}

/** 재생바에서 누른 x 위치를 재생 위치(초)로 바꾼다. 막대 밖은 처음·끝으로 맞춘다. */
export function seekSecondsAt(x: number, width: number, duration: number): number {
  if (!(width > 0) || !(duration > 0)) return 0;
  return Math.min(1, Math.max(0, x / width)) * duration;
}

/** 1:05 같은 짧은 시간 표시. */
export function formatClock(seconds: number): string {
  const total = Number.isFinite(seconds) && seconds > 0 ? Math.floor(seconds) : 0;
  return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, '0')}`;
}

export function shouldKeepWaiting(state: PalbangiState | undefined, waitedMs: number): boolean {
  return (state === undefined || state === 'PREPARING') && waitedMs < PALBANGI_GIVE_UP_MS;
}

/** 기기에 저장한 "true"/"false". 없거나 알 수 없는 값이면 기본값. */
export function parseStoredFlag(stored: string | null, fallback: boolean): boolean {
  if (stored === 'true') return true;
  if (stored === 'false') return false;
  return fallback;
}

export const PALBANGI_OFF_NOTICE = '설정에서 자동 음성 안내를 끌 수 있어요.';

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
