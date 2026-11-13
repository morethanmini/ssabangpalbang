import * as SecureStore from 'expo-secure-store';
import { create } from 'zustand';

import { parseStoredFlag } from './palbangiSpeechModel';

/**
 * AI-019 팔방이 음성 켜기/끄기(기본 켜짐)와 "설정에서 끌 수 있어요" 안내를 이미 보였는지.
 * 기기에만 저장합니다. 불러오기 전에는 음성을 요청하지 않습니다(끈 사람에게 한 번 새는 것 방지).
 */
const ENABLED_KEY = 'palbangi.voice.enabled';
const NOTICE_KEY = 'palbangi.voice.noticeShown';

interface PalbangiPreference {
  loaded: boolean;
  enabled: boolean;
  noticeShown: boolean;
  setEnabled: (enabled: boolean) => void;
  markNoticeShown: () => void;
}

function save(key: string, value: boolean) {
  SecureStore.setItemAsync(key, String(value)).catch(() => {
    // 저장에 실패해도 이번 실행에서는 바꾼 값대로 동작합니다.
  });
}

export const usePalbangiPreference = create<PalbangiPreference>((set) => ({
  loaded: false,
  enabled: true,
  noticeShown: false,
  setEnabled: (enabled) => {
    set({ enabled });
    save(ENABLED_KEY, enabled);
  },
  markNoticeShown: () => {
    set({ noticeShown: true });
    save(NOTICE_KEY, true);
  },
}));

// 일부 기기(에뮬레이터 등)에서는 보안 저장소 읽기가 끝나지 않는다. 그러면 음성이 영영 꺼진 것처럼 되므로
// 잠깐만 기다리고 기본값(켜짐)으로 동작한다. 늦게 읽힌 저장값이 있으면 그때 반영한다.
const LOAD_TIMEOUT_MS = 2_000;
const fallback = setTimeout(() => {
  if (!usePalbangiPreference.getState().loaded) usePalbangiPreference.setState({ loaded: true });
}, LOAD_TIMEOUT_MS);

Promise.all([SecureStore.getItemAsync(ENABLED_KEY), SecureStore.getItemAsync(NOTICE_KEY)])
  .then(([enabled, notice]) =>
    usePalbangiPreference.setState({
      loaded: true,
      enabled: parseStoredFlag(enabled, true),
      noticeShown: parseStoredFlag(notice, false),
    }),
  )
  .catch(() => usePalbangiPreference.setState({ loaded: true }))
  .finally(() => clearTimeout(fallback));
