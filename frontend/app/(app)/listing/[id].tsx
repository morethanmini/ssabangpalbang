import Ionicons from '@expo/vector-icons/Ionicons';
import { useQuery } from '@tanstack/react-query';
import { Redirect, Stack, useFocusEffect, useLocalSearchParams, useRouter } from 'expo-router';
import { useCallback, useEffect, useId, useLayoutEffect, useRef, useState } from 'react';
import { ActivityIndicator, AppState, StyleSheet, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { GlassIconButton } from '@/components/GlassIconButton';
import { TAB_LABEL_FONT_BOLD } from '@/components/TabIcon';
import { DARK_GREEN_COLOR, LABEL_COLOR, SURFACE_COLOR } from '@/constants/colors';
import { listingRouteDescriptor } from '@/features/advertising/listingAccess';
import { listingDetailQueryOptions } from '@/features/advertising/listingFeedQuery';
import {
  currentListingDetail,
  listingCardForDisplay,
  listingDetailMedia,
  listingPhotoSource,
} from '@/features/advertising/listingLive';
import { ListingDetailScene } from '@/features/advertising/ListingDetailScene';
import { PresaleInquirySheet } from '@/features/advertising/PresaleInquirySheet';
import { AdRetryState } from '@/features/advertising/AdRetryState';
import type { AdPhoto } from '@/features/advertising/adPhotos';
import { useListingScreenActivity } from '@/features/advertising/useListingFeedStatus';
import { authenticatedFetch } from '@/lib/authenticatedFetch';
import { env } from '@/lib/env';
import { APP_HOME_ROUTE, isCoreTrack } from '@/lib/releaseTrack';
import { useAuthStore } from '@/store/authStore';
import { useDetailMetric } from '@/features/metrics/useAdMetrics';

/** Public app detail never imports fixture data or calls an administrator endpoint. */
export default function ListingScreen() {
  const { id } = useLocalSearchParams<{ id?: string | string[] }>(),
    router = useRouter();
  const status = useAuthStore((s) => s.status),
    token = useAuthStore((s) => s.accessToken),
    sessionVersion = useAuthStore((s) => s.sessionVersion);
  const enabled = useListingScreenActivity();
  const route = listingRouteDescriptor({
    rawId: id,
    core: isCoreTrack,
    authenticated: status === 'authenticated' && token !== null,
    enabled,
    sessionVersion,
  });
  if (route.kind === 'CORE_BLOCKED') return <Redirect href={APP_HOME_ROUTE} />;
  if (route.kind === 'AUTH_REQUIRED') return <Redirect href="/(auth)/login" />;
  const back = () => (router.canGoBack() ? router.back() : router.replace(APP_HOME_ROUTE));
  return (
    <>
      <Stack.Screen options={{ headerShown: false }} />
      {route.kind === 'REQUEST' ? (
        <ActiveListingDetail
          key={`${sessionVersion}:${route.listingId}`}
          listingId={route.listingId}
          sessionVersion={sessionVersion}
          back={back}
        />
      ) : (
        <ListingState
          back={back}
          message={
            route.kind === 'INVALID' ? '매물 번호를 확인해 주세요.' : '현재 볼 수 없는 매물이에요'
          }
        />
      )}
    </>
  );
}

function ActiveListingDetail({
  listingId,
  sessionVersion,
  back,
}: {
  listingId: number;
  sessionVersion: number;
  back: () => void;
}) {
  const activationId = useId(),
    mounted = useRef(true),
    screenLive = useRef(true);
  const [now, setNow] = useState(Date.now);
  const [inquiryOpen, setInquiryOpen] = useState(false);
  const [inquirySite, setInquirySite] = useState('');
  const closeInquiry = useCallback(() => setInquiryOpen(false), []);
  const refresh = useCallback(() => setNow(Date.now()), []);
  useFocusEffect(
    useCallback(() => {
      screenLive.current = true;
      return () => {
        screenLive.current = false;
        setInquiryOpen(false);
      };
    }, []),
  );
  useLayoutEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);
  const query = useQuery(
    listingDetailQueryOptions(
      {
        listingId,
        sessionVersion,
        queryKey: ['advertising', 'listing-detail', sessionVersion, listingId, activationId],
      },
      authenticatedFetch,
      refresh,
    ),
  );
  const authStatus = useAuthStore((s) => s.status),
    accessToken = useAuthStore((s) => s.accessToken),
    authVersion = useAuthStore((s) => s.sessionVersion);
  const renderActive =
    authStatus === 'authenticated' && accessToken !== null && authVersion === sessionVersion;
  useEffect(() => {
    if (query.data?.mode !== 'LIVE') return;
    const timer = setInterval(refresh, 1000);
    return () => clearInterval(timer);
  }, [query.data?.mode, refresh]);
  const isCurrent = useCallback(
    () =>
      mounted.current &&
      screenLive.current &&
      AppState.currentState === 'active' &&
      useAuthStore.getState().status === 'authenticated' &&
      useAuthStore.getState().sessionVersion === sessionVersion &&
      useAuthStore.getState().accessToken !== null,
    [sessionVersion],
  );
  const live = currentListingDetail(query.data, renderActive, query.isError, now);
  const openInquiry = () => {
    if (live && isCurrent()) {
      setInquirySite(live.item.apartmentName);
      setInquiryOpen(true);
    }
  };
  const listingUnavailable =
    query.data?.mode === 'UNAVAILABLE' ||
    (query.data?.mode === 'LIVE' &&
      query.data.item.validUntil !== null &&
      Date.parse(query.data.item.validUntil) <=
        Date.parse(query.data.asOf) + Math.max(0, now - query.data.requestStartedAt));
  useDetailMetric(
    live ? { kind: 'BROKER_LISTING', resourceId: listingId } : null,
    !!live && renderActive,
  );
  const imageSource = (photo: AdPhoto) =>
    live
      ? listingPhotoSource(
          photo.url,
          live,
          env.apiBaseUrl,
          useAuthStore.getState().accessToken,
          isCurrent(),
        )
      : null;
  const content = () => {
    if (live)
      return (
        <ListingDetailScene
          item={listingCardForDisplay(live.item)}
          media={listingDetailMedia(live, env.apiBaseUrl)}
          photoRevision={live.photoRevision}
          imageSource={imageSource}
          onBack={back}
          onRequestInquiry={openInquiry}
        />
      );
    const loading = query.isPending || query.isFetching;
    return (
      <ListingState
        back={back}
        loading={loading}
        error={query.isError}
        message={
          query.isError
            ? '매물 정보를 불러오지 못했어요.'
            : loading
              ? '매물 정보를 확인하고 있어요.'
              : '현재 볼 수 없는 매물이에요'
        }
        retry={() => {
          void query.refetch();
        }}
      />
    );
  };
  return (
    <>
      {content()}
      {renderActive && inquiryOpen ? (
        <PresaleInquirySheet
          kind="BROKER_LISTING"
          campaignId={listingId}
          sessionVersion={sessionVersion}
          siteName={inquirySite}
          transport={authenticatedFetch}
          isCurrent={isCurrent}
          onClose={closeInquiry}
          campaignUnavailable={listingUnavailable}
        />
      ) : null}
    </>
  );
}
function ListingState({
  back,
  message,
  loading = false,
  error = false,
  retry,
}: {
  back: () => void;
  message: string;
  loading?: boolean;
  error?: boolean;
  retry?: () => void;
}) {
  const insets = useSafeAreaInsets();
  return (
    <View style={[styles.root, { paddingTop: insets.top + 16, paddingBottom: insets.bottom + 20 }]}>
      <Stack.Screen options={{ headerShown: false }} />
      <View style={styles.header}>
        <GlassIconButton accessibilityLabel="뒤로 가기" onPress={back}>
          <Ionicons name="chevron-back" size={24} color={DARK_GREEN_COLOR} />
        </GlassIconButton>
        <Text style={styles.heading}>매물 정보</Text>
      </View>
      <View style={styles.state}>
        {error ? (
          <AdRetryState
            title="매물 정보를 불러오지 못했어요"
            accessibilityLabel="매물 정보 다시 확인"
            onRetry={retry}
            retrying={loading}
          />
        ) : (
          <>
            {loading ? (
              <ActivityIndicator size="large" color={DARK_GREEN_COLOR} />
            ) : (
              <Ionicons name="home-outline" size={36} color={LABEL_COLOR} />
            )}
            <Text accessibilityRole={error ? 'alert' : 'text'} style={styles.message}>
              {message}
            </Text>
            {!loading ? (
              <Text style={styles.note}>등록 상태와 공개 여부에 따라 표시되지 않을 수 있어요.</Text>
            ) : null}
          </>
        )}
      </View>
    </View>
  );
}
const styles = StyleSheet.create({
  root: { flex: 1, backgroundColor: SURFACE_COLOR, paddingHorizontal: 22 },
  header: { flexDirection: 'row', alignItems: 'center', gap: 14 },
  heading: { fontSize: 16, color: DARK_GREEN_COLOR, fontFamily: TAB_LABEL_FONT_BOLD },
  state: { flex: 1, justifyContent: 'center', alignItems: 'center', gap: 18, paddingBottom: 50 },
  message: {
    fontSize: 19,
    lineHeight: 28,
    textAlign: 'center',
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_BOLD,
  },
  note: { fontSize: 12, lineHeight: 20, textAlign: 'center', color: LABEL_COLOR },
});
