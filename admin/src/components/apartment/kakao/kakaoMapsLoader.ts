import type { KakaoNamespace } from './kakaoTypes';

/**
 * 카카오 지도 SDK 지연 로더. 등록 화면에 들어올 때만 <script> 를 붙이고(index.html 에 넣지 않음),
 * 한 번 성공하면 같은 탭에서 다시 받지 않습니다. 실패하면 캐시한 Promise 와 스크립트 태그를 버려 재시도가 처음부터 받게 합니다.
 * 키는 공개(JavaScript) 키지만 콘솔·화면·로그에 남기지 않습니다(스크립트 URL 도 찍지 않음).
 */
export const KAKAO_LOAD_TIMEOUT_MS = 10_000;

export type KakaoLoadFailure = 'NO_KEY' | 'SCRIPT_ERROR' | 'TIMEOUT' | 'SDK_MISSING';

export class KakaoLoadError extends Error {
  readonly reason: KakaoLoadFailure;

  constructor(reason: KakaoLoadFailure) {
    super(`카카오 지도 SDK 로드 실패: ${reason}`);
    this.name = 'KakaoLoadError';
    this.reason = reason;
  }
}

const SCRIPT_ID = 'kakao-maps-sdk';

let pending: Promise<KakaoNamespace> | null = null;

/** env 의 VITE_KAKAO_MAP_APP_KEY(앞뒤 공백 제거). 비었으면 null */
export function readKakaoMapKey(env: { VITE_KAKAO_MAP_APP_KEY?: string }): string | null {
  const key = env.VITE_KAKAO_MAP_APP_KEY?.trim();
  return key ? key : null;
}

export function kakaoSdkUrl(key: string): string {
  return `https://dapi.kakao.com/v2/maps/sdk.js?appkey=${encodeURIComponent(key)}&libraries=services&autoload=false`;
}

export function hasKakaoMapKey(): boolean {
  return readKakaoMapKey(import.meta.env) !== null;
}

function readyNamespace(): KakaoNamespace | null {
  const kakao = window.kakao;
  return kakao?.maps?.services ? kakao : null;
}

function removeScript() {
  document.getElementById(SCRIPT_ID)?.remove();
}

function startLoad(key: string): Promise<KakaoNamespace> {
  return new Promise<KakaoNamespace>((resolve, reject) => {
    const loaded = readyNamespace();
    if (loaded) {
      resolve(loaded);
      return;
    }
    removeScript();

    let settled = false;
    const finish = (result: KakaoNamespace | KakaoLoadError) => {
      if (settled) return;
      settled = true;
      window.clearTimeout(timer);
      if (result instanceof KakaoLoadError) reject(result);
      else resolve(result);
    };
    const timer = window.setTimeout(
      () => finish(new KakaoLoadError('TIMEOUT')),
      KAKAO_LOAD_TIMEOUT_MS,
    );

    const script = document.createElement('script');
    script.id = SCRIPT_ID;
    script.async = true;
    script.src = kakaoSdkUrl(key);
    script.onerror = () => finish(new KakaoLoadError('SCRIPT_ERROR'));
    script.onload = () => {
      const maps = window.kakao?.maps;
      if (!maps || typeof maps.load !== 'function') {
        finish(new KakaoLoadError('SDK_MISSING'));
        return;
      }
      try {
        maps.load(() => finish(readyNamespace() ?? new KakaoLoadError('SDK_MISSING')));
      } catch {
        finish(new KakaoLoadError('SDK_MISSING'));
      }
    };
    document.head.appendChild(script);
  });
}

/** SDK 를 받아 kakao 네임스페이스를 돌려줍니다. 키가 없으면 NO_KEY 로 reject(스크립트 요청 없음). */
export function loadKakaoMaps(): Promise<KakaoNamespace> {
  if (pending) return pending;
  const key = readKakaoMapKey(import.meta.env);
  if (!key) return Promise.reject(new KakaoLoadError('NO_KEY'));
  const attempt = startLoad(key);
  pending = attempt;
  attempt.catch(() => {
    if (pending === attempt) resetKakaoMapsLoader();
  });
  return attempt;
}

/** 실패 뒤 재시도용: 캐시를 버리고 실패한 스크립트·반쯤 만든 전역을 지웁니다. 이미 로드에 성공했으면 아무것도 지우지 않습니다. */
export function resetKakaoMapsLoader(): void {
  pending = null;
  if (typeof document === 'undefined') return;
  if (readyNamespace()) return;
  removeScript();
  delete window.kakao;
}

export function kakaoLoadFailureOf(error: unknown): KakaoLoadFailure {
  return error instanceof KakaoLoadError ? error.reason : 'SCRIPT_ERROR';
}
