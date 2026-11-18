import { useEffect } from 'react';
import { AppState } from 'react-native';
import { usePathname } from 'expo-router';
import * as Crypto from 'expo-crypto';
import { authenticatedFetch } from '@/lib/authenticatedFetch';
import { useAuthStore } from '@/store/authStore';
import { createTelemetrySession, installTelemetry } from './telemetry';

/** No disk queue, no device identifiers, and no collection in the development ad preview. */
export function TelemetryObserver() {
  const version = useAuthStore((s) => s.sessionVersion),
    status = useAuthStore((s) => s.status),
    path = usePathname();
  const preview = path.includes('ads-preview');
  useEffect(() => {
    if (status !== 'authenticated' || preview) {
      installTelemetry(null);
      return;
    }
    const session = createTelemetrySession({
      request: (url, init) => authenticatedFetch(url, init, { expectedSessionVersion: version }),
      id: Crypto.randomUUID,
      now: Date.now,
      isCurrent: () =>
        useAuthStore.getState().sessionVersion === version &&
        useAuthStore.getState().status === 'authenticated',
    });
    installTelemetry(session);
    session.setForeground(AppState.currentState === 'active');
    if (AppState.currentState === 'active')
      void session.refresh().then(() => session.general('APP_RETURN'));
    const listener = AppState.addEventListener('change', (state) => {
      session.setForeground(state === 'active');
      if (state === 'active') void session.refresh().then(() => session.general('APP_RETURN'));
    });
    return () => {
      listener.remove();
      session.dispose();
      installTelemetry(null);
    };
  }, [version, status, preview]);
  return null;
}
