import * as SecureStore from 'expo-secure-store';
import { useEffect, useMemo, useSyncExternalStore } from 'react';

import { decodeMemberIdFromAccessToken } from '@/lib/jwt';
import { useAuthStore } from '@/store/authStore';
import { createAdPreferencesSession, type AdPreferences } from './adModel';

type Session = ReturnType<typeof createAdPreferencesSession>;
let cached: { scope: string; session: Session } | null = null;

function getSession(memberId: number | null, sessionVersion: number): Session {
  const scope = `${memberId}:${sessionVersion}`;
  if (cached?.scope === scope) return cached.session;
  const session = createAdPreferencesSession(
    {
      getItem: async (key) => {
        if (memberId === null) throw new Error('로그인이 필요해요.');
        return SecureStore.getItemAsync(key);
      },
      setItem: (key, value) => SecureStore.setItemAsync(key, value),
    },
    `ads.preferences.member-${memberId}.v1`,
  );
  cached = { scope, session };
  return session;
}

/** 광고 알림 동의 API와 독립적인, 계정별 기기 내 광고 선택. 서버 동기화는 후속 계약이다. */
export function useAdPreferences() {
  const token = useAuthStore((state) => state.accessToken);
  const sessionVersion = useAuthStore((state) => state.sessionVersion);
  const memberId = token ? decodeMemberIdFromAccessToken(token) : null;
  const session = useMemo(() => getSession(memberId, sessionVersion), [memberId, sessionVersion]);
  const snapshot = useSyncExternalStore(
    session.subscribe,
    session.getSnapshot,
    session.getSnapshot,
  );
  useEffect(() => {
    void session.load();
  }, [session]);
  const save = (change: (preferences: AdPreferences) => AdPreferences) => session.update(change);
  return {
    ...snapshot,
    scope: `${memberId}:${sessionVersion}`,
    retry: () => {
      void session.load();
    },
    change: (change: Partial<Pick<AdPreferences, 'personalization' | 'region'>>) =>
      save((preferences) => ({
        ...preferences,
        ...change,
        personalizationUpdatedAt:
          change.personalization === undefined
            ? preferences.personalizationUpdatedAt
            : new Date().toISOString(),
      })),
    hide: (id: string) =>
      save((preferences) => ({
        ...preferences,
        hiddenIds: [...new Set([...preferences.hiddenIds, id])],
      })),
  };
}
