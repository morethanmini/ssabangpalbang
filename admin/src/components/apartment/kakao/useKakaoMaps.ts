import { useCallback, useEffect, useState } from 'react';

import {
  hasKakaoMapKey,
  kakaoLoadFailureOf,
  loadKakaoMaps,
  resetKakaoMapsLoader,
  type KakaoLoadFailure,
} from './kakaoMapsLoader';
import type { KakaoNamespace } from './kakaoTypes';

export type KakaoMapsState =
  | { status: 'loading'; kakao: null; failure: null }
  | { status: 'ready'; kakao: KakaoNamespace; failure: null }
  | { status: 'no-key'; kakao: null; failure: 'NO_KEY' }
  | { status: 'failed'; kakao: null; failure: Exclude<KakaoLoadFailure, 'NO_KEY'> };

const LOADING: KakaoMapsState = { status: 'loading', kakao: null, failure: null };
const NO_KEY: KakaoMapsState = { status: 'no-key', kakao: null, failure: 'NO_KEY' };

function initialState(): KakaoMapsState {
  if (!hasKakaoMapKey()) return NO_KEY;
  const kakao = window.kakao;
  if (kakao?.maps?.services) return { status: 'ready', kakao, failure: null };
  return LOADING;
}

/**
 * 마운트할 때 카카오 지도 SDK 를 불러옵니다(키가 없으면 요청하지 않고 no-key).
 * retry 는 실패한 스크립트를 지우고 처음부터 다시 받습니다. 언마운트 뒤에는 상태를 바꾸지 않습니다.
 */
export function useKakaoMaps(): KakaoMapsState & { retry: () => void } {
  const [state, setState] = useState<KakaoMapsState>(initialState);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    if (!hasKakaoMapKey()) return;
    let active = true;
    loadKakaoMaps().then(
      (kakao) => {
        if (active) setState({ status: 'ready', kakao, failure: null });
      },
      (error: unknown) => {
        if (!active) return;
        const failure = kakaoLoadFailureOf(error);
        setState(failure === 'NO_KEY' ? NO_KEY : { status: 'failed', kakao: null, failure });
      },
    );
    return () => {
      active = false;
    };
  }, [attempt]);

  const retry = useCallback(() => {
    resetKakaoMapsLoader();
    setState(LOADING);
    setAttempt((value) => value + 1);
  }, []);

  return { ...state, retry };
}
