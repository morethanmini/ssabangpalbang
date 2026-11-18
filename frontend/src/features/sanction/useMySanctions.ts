import { useQuery } from '@tanstack/react-query';

import { useAuthStore } from '@/store/authStore';

import { getMySanctions } from './api/sanctionApi';

export const mySanctionsQueryRoot = ['member', 'me', 'sanctions'] as const;

export function mySanctionsQueryKey(sessionVersion: number) {
  return [...mySanctionsQueryRoot, sessionVersion] as const;
}

/**
 * 내 제재(FE-011). 제한은 서버가 요청마다 판정하므로 여기 값은 안내용이다.
 * 거절을 받으면 CommunicationRestrictionNotice 가 이 쿼리를 다시 불러 배너가 바로 맞춰진다.
 */
export function useMySanctions(enabled = true) {
  const sessionVersion = useAuthStore((state) => state.sessionVersion);
  const isLoggedIn = useAuthStore((state) => Boolean(state.accessToken));
  return useQuery({
    queryKey: mySanctionsQueryKey(sessionVersion),
    queryFn: getMySanctions,
    enabled: enabled && isLoggedIn,
    staleTime: 60_000,
  });
}
