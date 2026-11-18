/** 오른쪽 한 열을 유지한다. 짧은 화면에서는 위치를 바꾸지 않고 세로 간격부터 줄인다. */
export function detailRailGap(available: number, cardsHeight: number, normalGap: number) {
  return Math.max(4, Math.min(normalGap, Math.floor((available - cardsHeight) / 2)));
}

/** The illustration shares the develop scene's canvas, not the free area above
 * the buttons. The artwork can run behind the actions without a rectangular cut. */
export function detailArtStage(width: number, height: number, insetTop: number, insetBottom: number) {
  const compact = height < 840 || width < 390;
  const header = Math.max(insetTop + (compact ? 146 : 160), height * 0.2);
  // Raise the illustration independently of its fitted size and the action row.
  const top = header + Math.min(20, height * 0.025);
  return {
    top,
    width: width + 18,
    height: Math.max(1, height - header - Math.max(insetBottom + 34, 40)),
  };
}

/** Portrait complex illustrations contain generous transparent sky and roads.
 * Keep a landscape image at the develop zoom; interpolate for taller originals. */
export function detailArtZoom(ratio: number) {
  const portrait = Number.isFinite(ratio) && ratio > 0 ? Math.max(0, Math.min(1, (1 - ratio) / 0.45)) : 0;
  return 1.26 + portrait * 0.26;
}

// Keep the approved composition (previous range +4…−16, midpoint −6).
// A small illustration must not travel as far as a full-height one.
export const DETAIL_ART_REST_Y = -6;
export function detailArtTravel(ratio: number, width: number, height: number, enabled: boolean) {
  if (!enabled || !Number.isFinite(ratio) || ratio <= 0) return 0;
  const visibleHeight = Math.min(height, width / ratio) * detailArtZoom(ratio);
  return Math.min(8, Math.max(0, visibleHeight * 0.012));
}
