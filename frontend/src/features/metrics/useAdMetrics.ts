import { useCallback, useEffect, useRef, useSyncExternalStore } from 'react';
import { useFocusEffect } from 'expo-router';
import { useWindowDimensions, View } from 'react-native';
import { adTarget, telemetry, visiblePercent, type AdTarget } from './telemetry';

export function useAdMetrics(
  ad: { id: string; category: string; serviceType?: string; measurementSource?: string },
  placement: 'MAP' | 'LIST' | 'DETAIL',
  blocked = false,
) {
  const ref = useRef<View>(null),
    focused = useRef(false),
    exposure = useRef<{ start: number; percent: number } | null>(null);
  const { width, height } = useWindowDimensions(),
    consent = useSyncExternalStore(
      telemetry.subscribe,
      telemetry.getSnapshot,
      telemetry.getSnapshot,
    );
  const target = adTarget(ad),
    key = target ? `${target.kind}:${target.resourceId}` : '';
  const flush = useCallback(() => {
    const value = exposure.current;
    exposure.current = null;
    if (value && target)
      void telemetry
        .current()
        ?.ad(
          target,
          'AD_IMPRESSION',
          placement,
          Math.max(1, Date.now() - value.start),
          value.percent,
        );
  }, [key, placement]); // eslint-disable-line react-hooks/exhaustive-deps
  useFocusEffect(
    useCallback(() => {
      focused.current = true;
      return () => {
        focused.current = false;
        flush();
      };
    }, [flush]),
  );
  useEffect(() => {
    if (!key || !consent.collecting || !consent.advertisingEnabled || blocked) return;
    let alive = true;
    const timer = setInterval(() => {
      if (!focused.current) {
        flush();
        return;
      }
      ref.current?.measureInWindow((x, y, w, h) => {
        if (!alive || !focused.current) return;
        const percent = visiblePercent({ x, y, width: w, height: h }, width, height);
        if (percent < 1) {
          flush();
          return;
        }
        if (!exposure.current) exposure.current = { start: Date.now(), percent };
        else exposure.current.percent = Math.min(exposure.current.percent, percent);
      });
    }, 500);
    return () => {
      alive = false;
      clearInterval(timer);
      flush();
    };
  }, [key, consent.collecting, consent.advertisingEnabled, blocked, width, height, flush]);
  return {
    ref,
    click: () => {
      flush();
      if (target) void telemetry.current()?.ad(target, 'AD_CLICK', placement);
    },
  };
}
export function useDetailMetric(target: AdTarget | null, enabled: boolean) {
  const consent = useSyncExternalStore(
    telemetry.subscribe,
    telemetry.getSnapshot,
    telemetry.getSnapshot,
  );
  const kind = target?.kind,
    resourceId = target?.resourceId;
  useFocusEffect(
    useCallback(() => {
      if (enabled && kind && resourceId && consent.collecting && consent.advertisingEnabled)
        void telemetry.current()?.ad({ kind, resourceId }, 'AD_DETAIL_VIEW', 'DETAIL');
    }, [kind, resourceId, enabled, consent.collecting, consent.advertisingEnabled]),
  );
}
export function useReportMetric(ready: boolean) {
  const consent = useSyncExternalStore(
    telemetry.subscribe,
    telemetry.getSnapshot,
    telemetry.getSnapshot,
  );
  useFocusEffect(
    useCallback(() => {
      if (ready && consent.collecting) void telemetry.current()?.general('REPORT_VIEW');
    }, [ready, consent.collecting]),
  );
}
