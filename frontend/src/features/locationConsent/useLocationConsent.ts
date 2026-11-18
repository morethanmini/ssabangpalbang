import { useSyncExternalStore } from 'react';
import { locationConsent } from './service';

export function useLocationConsent() {
  const snapshot = useSyncExternalStore(
    locationConsent.subscribe,
    locationConsent.getSnapshot,
    locationConsent.getSnapshot,
  );
  return { ...snapshot, allowed: locationConsent.allowed() };
}
