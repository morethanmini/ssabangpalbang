import {
  currentPresaleDetail,
  followOfficialLink,
  type OfficialLinkTicket,
  type PresaleDetailResult,
} from './presaleDetail';

type LiveDetail = Extract<PresaleDetailResult, { mode: 'LIVE' }>;
function apiOrigin(base: string): string | null {
  try {
    const u = new URL(base);
    return u.protocol === 'https:' &&
      !u.username &&
      !u.password &&
      !u.search &&
      !u.hash &&
      u.pathname === '/' &&
      !u.port &&
      u.hostname.includes('.') &&
      !/^[\d.]+$/.test(u.hostname) &&
      !/\.(?:local|localhost|internal)$/.test(u.hostname)
      ? u.origin
      : null;
  } catch {
    return null;
  }
}
export function presaleDetailWithPhotos(live: LiveDetail, base: string) {
  const origin = apiOrigin(base);
  return {
    ...live.item,
    photoRevision: live.photoRevision,
    photos: origin ? live.photos.map((p) => ({ id: p.id, url: origin + p.contentPath })) : [],
  };
}
/** Opt-in native Image source. The token never enters the public DTO or an arbitrary remote URI. */
export function presalePhotoSource(
  url: string,
  live: LiveDetail,
  base: string,
  token: string | null,
  active: boolean,
) {
  const origin = apiOrigin(base);
  if (
    !active ||
    !token ||
    /\s/.test(token) ||
    !origin ||
    !live.photos.some((p) => origin + p.contentPath === url)
  )
    return null;
  return { uri: url, headers: { Authorization: `Bearer ${token}` }, cache: 'reload' as const };
}
export async function confirmPresaleOfficial(
  ticket: OfficialLinkTicket,
  load: () => Promise<PresaleDetailResult>,
  stillCurrent: () => boolean,
  open: (url: string) => Promise<unknown>,
  clock: () => number = Date.now,
) {
  if (!stillCurrent()) return 'UNAVAILABLE' as const;
  try {
    const result = await load();
    if (!stillCurrent()) return 'UNAVAILABLE' as const;
    const live = currentPresaleDetail(result, true, false, clock());
    if (!live) return 'UNAVAILABLE' as const;
    return followOfficialLink(ticket, live.item, live.serverNow, open);
  } catch {
    return stillCurrent() ? ('FAILED' as const) : ('UNAVAILABLE' as const);
  }
}
