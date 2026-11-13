import { locationConsent } from '@/features/locationConsent/service';
import { useLocationConsent } from '@/features/locationConsent/useLocationConsent';
import * as Location from '@/features/locationConsent/location';
import { useCallback, useEffect, useRef, useState } from 'react';

import { appAlert } from '@/components/AppDialog';

import { evaluateLocationFix, isLocationExpired, type ChatbotLocation } from './chatbotLocation';

/**
 * 챗봇 질문 기준점(FE-001).
 * - idle: 기본. 단지 중심 기준으로 묻는다.
 * - locating: 위치를 재는 중
 * - ready: 내 위치 기준(location 있음)
 * - 나머지: 위치를 쓰지 못한 이유. 단지 중심 기준으로 돌아가고 안내를 띄운다.
 */
export type ChatbotLocationStatus =
  'idle' | 'locating' | 'ready' | 'denied' | 'blocked' | 'services-off' | 'inaccurate' | 'failed';

export interface ChatbotLocationController {
  status: ChatbotLocationStatus;
  /** 내 위치 기준일 때만 값이 있다. null 이면 단지 중심 기준. */
  location: ChatbotLocation | null;
  /** 위치 버튼: 안내 → 권한 → 한 번 측정. 성공하면 내 위치 기준으로 바뀐다. */
  requestCurrentLocation: () => Promise<void>;
  /** 단지 중심 기준으로 돌아간다. */
  switchToApartmentCenter: () => void;
  /**
   * 보내기 직전에 부른다. 단지 기준이면 null, 내 위치 기준이면 만료 여부를 보고
   * 필요하면 다시 잰 위치를 돌려준다. 다시 재지 못하면 undefined(보내지 말 것).
   */
  resolveForSend: () => Promise<ChatbotLocation | null | undefined>;
}

/** 위치를 처음 쓸 때만 띄우는 챗봇 전용 안내(공용 위치 안내는 지도·임장 목적 문구라 따로 둔다). */
function explainChatbotLocation(): Promise<boolean> {
  return new Promise((resolve) => {
    appAlert(
      '내 위치로 찾아볼까요?',
      '주변 장소를 물어볼 때만 지금 위치를 한 번 사용해요. 계속 추적하거나 기기에 저장하지 않아요.',
      [
        { text: '취소', style: 'cancel', onPress: () => resolve(false) },
        { text: '계속', onPress: () => resolve(true) },
      ],
      { cancelable: true },
    );
  });
}

type MeasureResult =
  | { ok: true; location: ChatbotLocation }
  | { ok: false; status: Exclude<ChatbotLocationStatus, 'idle' | 'locating' | 'ready'> };

/** 권한이 이미 있는 상태에서 GPS 확인 후 한 번 측정한다. */
async function measureOnce(): Promise<MeasureResult> {
  if (!(await Location.hasServicesEnabledAsync())) {
    return { ok: false, status: 'services-off' };
  }
  const position = await Location.getCurrentPositionAsync({
    accuracy: Location.Accuracy.High,
  });
  const check = evaluateLocationFix(
    {
      latitude: position.coords.latitude,
      longitude: position.coords.longitude,
      accuracy: position.coords.accuracy,
      timestamp: position.timestamp,
    },
    Date.now(),
  );
  if (check.ok) return { ok: true, location: check.location };
  // 막 잰 위치가 오래됐다고 나오는 건 기기가 캐시를 준 경우라 측정 실패로 본다.
  return { ok: false, status: check.reason === 'inaccurate' ? 'inaccurate' : 'failed' };
}

export function useChatbotLocation(): ChatbotLocationController {
  const { allowed } = useLocationConsent();
  const [status, setStatus] = useState<ChatbotLocationStatus>('idle');
  const [location, setLocation] = useState<ChatbotLocation | null>(null);
  const mountedRef = useRef(true);
  const busyRef = useRef(false);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);

  useEffect(
    () =>
      locationConsent.subscribe(() => {
        if (!locationConsent.allowed()) {
          setLocation(null);
          setStatus('idle');
        }
      }),
    [],
  );

  const apply = useCallback((result: MeasureResult) => {
    if (!mountedRef.current) return;
    if (result.ok) {
      setLocation(result.location);
      setStatus('ready');
    } else {
      setLocation(null);
      setStatus(result.status);
    }
  }, []);

  const requestCurrentLocation = useCallback(async () => {
    if (busyRef.current) return;
    busyRef.current = true;
    try {
      let permission = await Location.getForegroundPermissionsAsync();
      if (!permission.granted) {
        if (!permission.canAskAgain) {
          apply({ ok: false, status: 'blocked' });
          return;
        }
        if (!(await explainChatbotLocation())) return;
        permission = await Location.requestForegroundPermissionsAsync();
        if (!permission.granted) {
          apply({ ok: false, status: permission.canAskAgain ? 'denied' : 'blocked' });
          return;
        }
      }

      if (mountedRef.current) setStatus('locating');
      apply(await measureOnce());
    } catch {
      apply({ ok: false, status: 'failed' });
    } finally {
      busyRef.current = false;
    }
  }, [apply]);

  const switchToApartmentCenter = useCallback(() => {
    setLocation(null);
    setStatus('idle');
  }, []);

  const resolveForSend = useCallback(async () => {
    if (!locationConsent.allowed() || location === null) return null;
    if (!isLocationExpired(location, Date.now())) return location;

    // 받아 둔 위치가 만료됐으면 보내기 전에 다시 잰다. 그사이 권한을 끈 경우("이번만 허용"
    // 만료 포함)도 여기서 걸러 단지 기준으로 되돌린다.
    try {
      const permission = await Location.getForegroundPermissionsAsync();
      if (!permission.granted) {
        apply({ ok: false, status: permission.canAskAgain ? 'denied' : 'blocked' });
        return undefined;
      }
      if (mountedRef.current) setStatus('locating');
      const result = await measureOnce();
      apply(result);
      return result.ok ? result.location : undefined;
    } catch {
      apply({ ok: false, status: 'failed' });
      return undefined;
    }
  }, [apply, location]);

  return {
    status: allowed ? status : 'idle',
    location: allowed ? location : null,
    requestCurrentLocation,
    switchToApartmentCenter,
    resolveForSend,
  };
}
