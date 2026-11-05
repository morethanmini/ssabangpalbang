import { useQuery } from '@tanstack/react-query';
import { useCallback, useEffect, useMemo, useState, useSyncExternalStore } from 'react';
import { useRouter } from 'expo-router';
import * as SecureStore from 'expo-secure-store';
import { useAuthStore } from '@/store/authStore';
import { getMyProfile } from '@/features/member/api/getMyProfile';
import { myPageQueryKeys } from '@/features/member/api/myPageQueryKeys';
import { reportSponsoredContent } from '@/features/contentReport/api/createContentReport';
import type { AdBounds, SponsoredContent } from './adModel';
import type { AdvertisingSource } from './AdPlacements';
import { usePresaleFeedStatus } from './usePresaleFeedStatus';
import {
  createPresaleSession,
  currentPresaleFeed,
  presalePresentationHistory,
  presaleCampaignRoute,
} from './presaleSession';

const EMPTY = { ready: false, hiddenIds: [], shownAt: {}, activeIds: [] } as const;
const noSubscribe = () => () => {};
const emptySnapshot = () => EMPTY;
const storage = { getItem: SecureStore.getItemAsync, setItem: SecureStore.setItemAsync };

/** 지도 전용 bridge. 광고 요청에는 viewport만, 계정 ID는 로컬 표시 상태 구분에만 사용한다. */
export function usePresaleAdvertising(bounds: AdBounds | null, enabled: boolean) {
  const router = useRouter();
  const sessionVersion = useAuthStore((s) => s.sessionVersion);
  const accessToken = useAuthStore((s) => s.accessToken);
  const status = useAuthStore((s) => s.status);
  const [localNow, setLocalNow] = useState(Date.now);
  const refreshClock = useCallback(() => setLocalNow(Date.now()), []);
  const mapQuery = usePresaleFeedStatus({ placement: 'map', bounds }, enabled, refreshClock);
  const listQuery = usePresaleFeedStatus({ placement: 'list', bounds }, enabled, refreshClock);
  const active = enabled && status === 'authenticated' && !!accessToken;
  const hasLive = mapQuery.data?.mode === 'LIVE' || listQuery.data?.mode === 'LIVE';
  useEffect(() => {
    if (!active || !hasLive) return;
    const timer = setInterval(() => setLocalNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [active, hasLive]);
  const profile = useQuery({
    queryKey: myPageQueryKeys.profile(sessionVersion),
    queryFn: ({ signal }) => getMyProfile(accessToken!, sessionVersion, signal),
    enabled: active && hasLive,
    retry: false,
    staleTime: 30_000,
  });
  const memberId = profile.isError ? undefined : profile.data?.memberId;
  const session = useMemo(
    () =>
      Number.isSafeInteger(memberId) && (memberId ?? 0) > 0
        ? createPresaleSession(storage, `advertising.presale.member.${memberId}`)
        : null,
    // A new auth session must reload its own persistent state, even for the same member.
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [memberId, sessionVersion],
  );
  const snapshot = useSyncExternalStore(
    session?.subscribe ?? noSubscribe,
    session?.getSnapshot ?? emptySnapshot,
    emptySnapshot,
  );
  useEffect(() => {
    if (session) void session.load();
    return () => session?.pause();
  }, [session]);
  useEffect(() => {
    if (!active) session?.pause();
  }, [active, session]);
  const isCurrent = useCallback(
    () =>
      active &&
      useAuthStore.getState().status === 'authenticated' &&
      useAuthStore.getState().sessionVersion === sessionVersion,
    [active, sessionVersion],
  );
  const map = currentPresaleFeed(mapQuery.data, active, mapQuery.isError, localNow);
  const list = currentPresaleFeed(listQuery.data, active, listQuery.isError, localNow);
  const now = map?.now ?? list?.now ?? localNow;
  const candidates = [...(map?.items ?? []), ...(list?.items ?? [])];
  const source: AdvertisingSource = {
    candidates,
    ready: snapshot.ready && !!(map || list),
    hiddenIds: snapshot.hiddenIds,
    policy: map?.policy ?? list?.policy ?? null,
    placements: {
      map: {
        candidates: map?.items ?? [],
        policy: map?.policy ?? { maxCount: null, minRepeatMs: null },
      },
      list: {
        candidates: list?.items ?? [],
        policy: list?.policy ?? { maxCount: null, minRepeatMs: null },
      },
    },
    listGap: list?.policy.listGap ?? null,
    shownAt: presalePresentationHistory(snapshot, localNow, now),
    now,
    hide: async (id) => {
      if (!isCurrent() || !session || !candidates.some((ad) => ad.id === id))
        throw new Error('광고 표시 설정을 확인하지 못했습니다.');
      await session.hide(id);
    },
    report: reportSponsoredContent,
    open: (ad: SponsoredContent) => {
      const route = presaleCampaignRoute(ad);
      if (
        route &&
        isCurrent() &&
        source.ready &&
        candidates.some((v) => v.id === ad.id && Date.parse(v.endsAt) > now)
      )
        router.push(route);
    },
  };
  const revalidating =
    active &&
    (mapQuery.isFetching || listQuery.isFetching) &&
    !mapQuery.isError &&
    !listQuery.isError;
  const present = useCallback(
    (ids: readonly string[]) => {
      // 신선도 만료로 잠시 비노출돼도 진행 중인 정상 재검증을 화면 이탈로 보지 않는다.
      if (ids.length === 0 && revalidating) return;
      if (isCurrent() && session?.getSnapshot().ready)
        void session.present(ids, Date.now()).catch(() => {});
    },
    [isCurrent, session, revalidating],
  );
  return { source, requestEnabled: mapQuery.requestEnabled, present };
}
