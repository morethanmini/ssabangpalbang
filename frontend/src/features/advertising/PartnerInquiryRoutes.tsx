import { Redirect, Stack, useFocusEffect, useLocalSearchParams, useRouter } from 'expo-router';
import { useCallback, useRef } from 'react';
import { AppState, View } from 'react-native';
import { authenticatedFetch } from '@/lib/authenticatedFetch';
import { APP_HOME_ROUTE, isCoreTrack } from '@/lib/releaseTrack';
import { useAuthStore } from '@/store/authStore';
import { useListingScreenActivity } from './useListingFeedStatus';
import { isSeoulDistrict } from './partnerInquiry';
import { PresaleInquirySheet } from './PresaleInquirySheet';
import { PartnerRequestsScene } from './PartnerRequestsScene';
import { PartnerRequestDetailScene } from './PartnerRequestDetailScene';

function useAccess() {
  const router = useRouter(),
    active = useListingScreenActivity();
  const status = useAuthStore((s) => s.status),
    token = useAuthStore((s) => s.accessToken),
    version = useAuthStore((s) => s.sessionVersion);
  const focused = useRef(false);
  useFocusEffect(
    useCallback(() => {
      focused.current = true;
      return () => {
        focused.current = false;
      };
    }, []),
  );
  const isCurrent = useCallback(
    () =>
      focused.current &&
      AppState.currentState === 'active' &&
      useAuthStore.getState().status === 'authenticated' &&
      useAuthStore.getState().accessToken !== null &&
      useAuthStore.getState().sessionVersion === version,
    [version],
  );
  const back = useCallback(() => {
    if (router.canGoBack()) router.back();
    else router.replace(APP_HOME_ROUTE);
  }, [router]);
  const history = useCallback(() => router.replace('/(app)/partner-inquiries'), [router]);
  return {
    active,
    authenticated: status === 'authenticated' && token !== null,
    version,
    isCurrent,
    back,
    history,
  };
}
export function PartnerInquiryScreen() {
  const params = useLocalSearchParams<{
      id?: string | string[];
      kind?: string | string[];
      district?: string | string[];
    }>(),
    access = useAccess();
  if (isCoreTrack) return <Redirect href={APP_HOME_ROUTE} />;
  if (!access.authenticated) return <Redirect href="/(auth)/login" />;
  const id = typeof params.id === 'string' && /^\d+$/.test(params.id) ? Number(params.id) : NaN;
  if (
    !Number.isSafeInteger(id) ||
    id < 1 ||
    (params.kind !== 'MOVING' && params.kind !== 'INTERIOR')
  )
    return <Redirect href={APP_HOME_ROUTE} />;
  return (
    <>
      <Stack.Screen options={{ headerShown: false }} />
      {access.active ? (
        <PresaleInquirySheet
          key={`${access.version}:${id}:${params.kind}`}
          campaignId={id}
          kind={params.kind}
          initialDistrict={isSeoulDistrict(params.district) ? params.district : ''}
          sessionVersion={access.version}
          siteName={params.kind === 'MOVING' ? '이사 업체 상담' : '인테리어 업체 상담'}
          transport={authenticatedFetch}
          isCurrent={access.isCurrent}
          onClose={access.back}
          onViewRequests={access.history}
        />
      ) : (
        <View />
      )}
    </>
  );
}
export function PartnerRequestsScreen() {
  const access = useAccess(),
    router = useRouter();
  if (isCoreTrack) return <Redirect href={APP_HOME_ROUTE} />;
  if (!access.authenticated) return <Redirect href="/(auth)/login" />;
  return (
    <>
      <Stack.Screen options={{ headerShown: false }} />
      {access.active ? (
        <PartnerRequestsScene
          key={access.version}
          sessionVersion={access.version}
          transport={authenticatedFetch}
          isCurrent={access.isCurrent}
          onBack={access.back}
          onOpenRequest={(id) => {
            if (access.isCurrent())
              router.push({ pathname: '/(app)/partner-inquiries/[id]', params: { id } });
          }}
        />
      ) : (
        <View />
      )}
    </>
  );
}
export function PartnerRequestDetailScreen() {
  const params = useLocalSearchParams<{ id?: string | string[] }>(),
    access = useAccess(),
    router = useRouter();
  if (isCoreTrack) return <Redirect href={APP_HOME_ROUTE} />;
  if (!access.authenticated) return <Redirect href="/(auth)/login" />;
  const id =
    typeof params.id === 'string' &&
    /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(params.id)
      ? params.id.toLowerCase()
      : null;
  if (!id) return <Redirect href={APP_HOME_ROUTE} />;
  return (
    <>
      <Stack.Screen options={{ headerShown: false }} />
      {access.active ? (
        <PartnerRequestDetailScene
          key={`${access.version}:${id}`}
          inquiryId={id}
          sessionVersion={access.version}
          transport={authenticatedFetch}
          isCurrent={access.isCurrent}
          onBack={access.back}
          onNewRequest={(item) => {
            if (access.isCurrent())
              router.push({
                pathname: '/(app)/partner-inquiry/[id]',
                params: { id: String(item.resourceId), kind: item.kind },
              });
          }}
        />
      ) : (
        <View />
      )}
    </>
  );
}
