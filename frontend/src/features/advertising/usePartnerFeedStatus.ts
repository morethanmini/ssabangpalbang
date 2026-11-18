import { useQuery } from '@tanstack/react-query';
import { authenticatedFetch } from '@/lib/authenticatedFetch';
import { isCoreTrack } from '@/lib/releaseTrack';
import { useAuthStore } from '@/store/authStore';
import {
  buildPartnerFeedRequest,
  canRequestPartnerFeed,
  type PartnerServiceType,
} from './partnerFeed';
import { partnerFeedQueryOptions } from './partnerFeedQuery';

/** Status-only app connection. Private BM preview is never called or injected into UI. */
export function usePartnerFeedStatus(
  apartmentId: number,
  serviceType: PartnerServiceType | null,
  enabled: boolean,
) {
  const status = useAuthStore((state) => state.status);
  const accessToken = useAuthStore((state) => state.accessToken);
  const sessionVersion = useAuthStore((state) => state.sessionVersion);
  const allowed = canRequestPartnerFeed({
    core: isCoreTrack,
    authenticated: status === 'authenticated' && accessToken !== null,
    enabled,
  });
  const request = allowed
    ? buildPartnerFeedRequest(apartmentId, serviceType, sessionVersion)
    : null;
  const query = useQuery(partnerFeedQueryOptions(request, authenticatedFetch));
  return { requestEnabled: request !== null, status: query.status };
}
