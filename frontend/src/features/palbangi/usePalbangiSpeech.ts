import { createAudioPlayer, type AudioPlayer } from 'expo-audio';
import { useCallback, useEffect, useRef, useState } from 'react';
import { Platform, ToastAndroid } from 'react-native';

import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

import {
  isPlayable,
  PALBANGI_OFF_NOTICE,
  PALBANGI_POLL_INTERVAL_MS,
  shouldKeepWaiting,
  type PalbangiSpeech,
} from './palbangiSpeechModel';
import { usePalbangiPreference } from './palbangiPreference';

/**
 * AI-019 팔방이 음성. 플레이어는 앱에 하나만 두고 화면이 바뀌어도 끝까지 읽습니다
 * (예: 리포트 생성 화면에서 시작한 마무리 요약이 리포트 화면으로 넘어가도 이어짐).
 */
let current: AudioPlayer | null = null;

function stopPalbangi() {
  const player = current;
  current = null;
  try {
    player?.remove();
  } catch {
    // 이미 정리된 플레이어입니다.
  }
}

function playPalbangi(url: string) {
  stopPalbangi();
  const player = createAudioPlayer({ uri: url });
  current = player;
  player.addListener('playbackStatusUpdate', (status) => {
    if (status.didJustFinish && current === player) stopPalbangi();
  });
  player.play();
  const { noticeShown, markNoticeShown } = usePalbangiPreference.getState();
  if (!noticeShown) {
    // shortcut: 안드로이드 토스트만 띄움(지금 배포는 안드로이드뿐), iOS 배포 시 앱 안 배너로 바꾸기
    if (Platform.OS === 'android') ToastAndroid.show(PALBANGI_OFF_NOTICE, ToastAndroid.LONG);
    markNoticeShown();
  }
}

async function requestSpeech(path: string, signal: AbortSignal): Promise<PalbangiSpeech | null> {
  try {
    const response = await authenticatedFetch(path, {
      method: 'POST',
      headers: { Accept: 'application/json' },
      signal,
    });
    const body = (await response.json().catch(() => null)) as { success?: boolean; data?: PalbangiSpeech } | null;
    return response.ok && body?.success && body.data ? body.data : null;
  } catch (error) {
    rethrowSessionFailure(error);
    return null;
  }
}

interface Options {
  /** false면 요청하지 않습니다(예: 분석이 아직 끝나지 않음). */
  enabled: boolean;
  /** 준비되면 바로 읽습니다. false면 play()를 부를 때 읽습니다. */
  autoPlay: boolean;
}

/**
 * 준비될 때까지 서버에 다시 물어보고, 준비되면(autoPlay) 한 번 읽습니다. 음성은 부가 기능이라
 * 실패해도 화면에는 아무 오류도 띄우지 않습니다.
 */
export function usePalbangiSpeech(path: string | null, { enabled, autoPlay }: Options) {
  const [speech, setSpeech] = useState<PalbangiSpeech | null>(null);
  const [wantsPlay, setWantsPlay] = useState(autoPlay);
  const [refresh, setRefresh] = useState(0);
  const playedRef = useRef(false);
  const voiceOn = usePalbangiPreference((s) => s.loaded && s.enabled);
  const active = enabled && voiceOn && path !== null;

  // 설정에서 끄면 읽던 음성도 멈춥니다.
  useEffect(() => {
    if (!voiceOn) stopPalbangi();
  }, [voiceOn]);

  useEffect(() => {
    if (!active || path === null) return;
    const controller = new AbortController();
    const startedAt = Date.now();
    let timer: ReturnType<typeof setTimeout> | undefined;
    const ask = async () => {
      const next = await requestSpeech(path, controller.signal);
      if (controller.signal.aborted) return;
      if (next) setSpeech(next);
      if (shouldKeepWaiting(next?.state, Date.now() - startedAt)) {
        timer = setTimeout(() => void ask(), PALBANGI_POLL_INTERVAL_MS);
      }
    };
    void ask();
    return () => {
      controller.abort();
      if (timer) clearTimeout(timer);
    };
  }, [active, path, refresh]);

  useEffect(() => {
    if (!wantsPlay || playedRef.current || !isPlayable(speech) || !speech?.audioUrl) return;
    playedRef.current = true;
    playPalbangi(speech.audioUrl);
  }, [speech, wantsPlay]);

  /** "요약 듣기"처럼 사용자가 누를 때. 이미 준비됐으면 바로, 아니면 준비되는 대로 읽습니다. */
  const play = useCallback(() => {
    playedRef.current = false;
    setWantsPlay(true);
    if (isPlayable(speech) && speech?.audioUrl) {
      playedRef.current = true;
      playPalbangi(speech.audioUrl);
    } else if (speech?.state === 'READY') {
      // 재생 주소가 만료됐으면 새로 받습니다.
      setRefresh((n) => n + 1);
    }
  }, [speech]);

  return {
    speech,
    play,
    stop: stopPalbangi,
    /** 버튼에 "준비 중" 표시용. */
    preparing: active && wantsPlay && (speech === null || speech.state === 'PREPARING'),
    /** 이 기능을 아예 쓸 수 없으면(꺼짐·말할 것 없음·실패) 버튼을 숨깁니다. */
    available: active && (speech === null || speech.state === 'READY' || speech.state === 'PREPARING'),
  };
}
