import { createAudioPlayer, type AudioPlayer } from 'expo-audio';
import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from 'react';

import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

import {
  isPlayable,
  PALBANGI_OFF_NOTICE,
  PALBANGI_POLL_INTERVAL_MS,
  PALBANGI_SYNC_HOLD_MS,
  shouldHoldForVoice,
  shouldKeepWaiting,
  type PalbangiSpeech,
} from './palbangiSpeechModel';
import { usePalbangiPreference } from './palbangiPreference';
import { showPalbangiNotice } from './PalbangiNoticeHost';

/**
 * AI-019 음성 안내. 플레이어는 앱에 하나만 두고, 누가 틀었는지(owner = 요청 경로)를 기억합니다.
 * 임장 마무리 요약은 화면이 바뀌어도 끝까지 읽고, 리포트 요약은 그 화면을 떠나면 멈춥니다.
 */
export interface PalbangiPlayback {
  owner: string | null;
  playing: boolean;
  position: number;
  duration: number;
}

const IDLE: PalbangiPlayback = { owner: null, playing: false, position: 0, duration: 0 };
let current: AudioPlayer | null = null;
let playback: PalbangiPlayback = IDLE;
const listeners = new Set<() => void>();

function emit(next: PalbangiPlayback) {
  playback = next;
  listeners.forEach((listener) => listener());
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

const getPlayback = () => playback;

function stopPalbangi() {
  const player = current;
  current = null;
  try {
    // remove()만으로는 안드로이드에서 소리가 바로 멈추지 않을 때가 있어 먼저 멈춥니다.
    player?.pause();
    player?.remove();
  } catch {
    // 이미 정리된 플레이어입니다.
  }
  if (playback !== IDLE) emit(IDLE);
}

/** 이 경로가 틀어 둔 음성만 멈춥니다(다른 화면이 튼 음성은 그대로). */
export function stopPalbangiFor(owner: string) {
  if (playback.owner === owner) stopPalbangi();
}

function playPalbangi(url: string, owner: string) {
  stopPalbangi();
  const player = createAudioPlayer({ uri: url });
  current = player;
  emit({ owner, playing: true, position: 0, duration: 0 });
  player.addListener('playbackStatusUpdate', (status) => {
    if (current !== player) return;
    if (status.didJustFinish) {
      stopPalbangi();
      return;
    }
    emit({
      owner,
      playing: status.playing,
      position: status.currentTime,
      duration: status.duration,
    });
  });
  player.play();
  const { noticeShown, markNoticeShown } = usePalbangiPreference.getState();
  if (!noticeShown) {
    showPalbangiNotice(PALBANGI_OFF_NOTICE);
    markNoticeShown();
  }
}

/** 같은 음성을 여러 화면이 동시에 물어도 서버에는 한 번만 묻습니다(리포트 화면이 여러 개 열려 있을 때). */
const inflight = new Map<string, Promise<PalbangiSpeech | null>>();

function requestSpeech(path: string): Promise<PalbangiSpeech | null> {
  const pending = inflight.get(path);
  if (pending) return pending;
  const next = fetchSpeech(path).finally(() => inflight.delete(path));
  inflight.set(path, next);
  return next;
}

async function fetchSpeech(path: string): Promise<PalbangiSpeech | null> {
  try {
    const response = await authenticatedFetch(path, {
      method: 'POST',
      headers: { Accept: 'application/json' },
    });
    const body = (await response.json().catch(() => null)) as {
      success?: boolean;
      data?: PalbangiSpeech;
    } | null;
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
  const [played, setPlayed] = useState(false);
  const [holdExpired, setHoldExpired] = useState(false);
  const playedRef = useRef(false);
  const voiceOn = usePalbangiPreference((s) => s.loaded && s.enabled);
  // 설정은 자동 재생(사진 분석·임장 마무리)만 끈다. 직접 누르는 리포트 요약 듣기는 설정과 관계없이 쓸 수 있다.
  const active = enabled && (!autoPlay || voiceOn) && path !== null;
  const shared = useSyncExternalStore(subscribe, getPlayback, getPlayback);
  const mine = path !== null && shared.owner === path ? shared : IDLE;

  // 설정에서 끄면 이 화면이 자동으로 읽던 음성도 멈춥니다.
  useEffect(() => {
    if (autoPlay && !voiceOn && path !== null) stopPalbangiFor(path);
  }, [autoPlay, voiceOn, path]);

  useEffect(() => {
    if (!active || path === null) return;
    const controller = new AbortController();
    const startedAt = Date.now();
    let timer: ReturnType<typeof setTimeout> | undefined;
    const ask = async () => {
      const next = await requestSpeech(path);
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

  // 화면이 음성을 기다려 주는 시간의 상한. 넘으면 음성 없이 화면부터 보여 줍니다.
  useEffect(() => {
    if (!active || !autoPlay) return;
    const timer = setTimeout(() => setHoldExpired(true), PALBANGI_SYNC_HOLD_MS);
    return () => clearTimeout(timer);
  }, [active, autoPlay]);

  useEffect(() => {
    if (
      !wantsPlay ||
      playedRef.current ||
      !isPlayable(speech) ||
      !speech?.audioUrl ||
      path === null
    )
      return;
    playedRef.current = true;
    setPlayed(true);
    playPalbangi(speech.audioUrl, path);
  }, [speech, wantsPlay, path]);

  /** 재생/일시정지. 일시정지 중이면 이어서, 끝났거나 처음이면 처음부터 읽습니다. */
  const toggle = useCallback(() => {
    if (mine.owner !== null && current) {
      if (mine.playing) current.pause();
      else current.play();
      return;
    }
    playedRef.current = false;
    setWantsPlay(true);
    if (isPlayable(speech) && speech?.audioUrl && path !== null) {
      playedRef.current = true;
      setPlayed(true);
      playPalbangi(speech.audioUrl, path);
    } else if (speech?.state === 'READY') {
      // 재생 주소가 만료됐으면 새로 받습니다.
      setRefresh((n) => n + 1);
    }
  }, [mine.owner, mine.playing, speech, path]);

  /** 재생바에서 고른 위치(초)로 옮깁니다. 이 화면이 튼 음성일 때만. */
  const seek = useCallback(
    (seconds: number) => {
      if (mine.owner === null || !current || !(mine.duration > 0)) return;
      void current.seekTo(Math.min(Math.max(0, seconds), mine.duration));
    },
    [mine.owner, mine.duration],
  );

  return {
    speech,
    toggle,
    seek,
    /** 이 화면이 튼 음성의 재생 상태(다른 화면이 튼 음성이면 IDLE). */
    playback: mine,
    /** 버튼에 "준비 중" 표시용. */
    preparing: active && wantsPlay && (speech === null || speech.state === 'PREPARING'),
    /** 이 기능을 아예 쓸 수 없으면(꺼짐·말할 것 없음·실패) 버튼을 숨깁니다. */
    available:
      active && (speech === null || speech.state === 'READY' || speech.state === 'PREPARING'),
    /** 자동 재생 화면이 음성과 함께 결과를 보여 주려고 잠깐 기다리는 중인지. */
    holding: shouldHoldForVoice({ active, autoPlay, played, state: speech?.state, holdExpired }),
  };
}
