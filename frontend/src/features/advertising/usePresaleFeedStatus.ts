import { useQuery } from '@tanstack/react-query';

import { authenticatedFetch } from '@/lib/authenticatedFetch';
import { isCoreTrack } from '@/lib/releaseTrack';
import { useAuthStore } from '@/store/authStore';

import type { AdScreenContext } from './adModel';
import { buildPresaleFeedRequest, canRequestPresaleFeed } from './presaleFeed';
import { presaleFeedQueryOptions } from './presaleFeedQuery';

/** 실제 앱용 응답만 반환한다. 관리자 preview는 사용하지 않는다. */
export function usePresaleFeedStatus(context: AdScreenContext, enabled: boolean) {
  const status = useAuthStore((state) => state.status);
  const sessionVersion = useAuthStore((state) => state.sessionVersion);
  const accessToken = useAuthStore((state) => state.accessToken);
  const requestEnabled = canRequestPresaleFeed({
    core: isCoreTrack,
    authenticated: status === 'authenticated' && accessToken !== null,
    enabled,
    placement: context.placement,
  });
  const request = requestEnabled ? buildPresaleFeedRequest(context, sessionVersion) : null;
  const query = useQuery(presaleFeedQueryOptions(request, authenticatedFetch));
  // source=null이어도 첫 bounds를 조회할 수 있도록 표시 준비 여부와 분리한다.
  return { requestEnabled, status: query.status, data: query.data, isError: query.isError };
}
