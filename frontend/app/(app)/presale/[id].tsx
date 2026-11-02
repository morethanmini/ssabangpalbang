import Ionicons from '@expo/vector-icons/Ionicons';
import { useQuery } from '@tanstack/react-query';
import { Redirect, Stack, useFocusEffect, useLocalSearchParams, useRouter } from 'expo-router';
import { useCallback, useEffect, useId, useLayoutEffect, useRef, useState } from 'react';
import {
  ActivityIndicator,
  AppState,
  Linking,
  Pressable,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { GlassIconButton } from '@/components/GlassIconButton';
import { TAB_LABEL_FONT_BOLD } from '@/components/TabIcon';
import { DARK_GREEN_COLOR, LABEL_COLOR, SURFACE_COLOR } from '@/constants/colors';
import {
  currentPresaleDetail,
  presaleAvailable,
  presaleRouteDescriptor,
  type OfficialLinkTicket,
} from '@/features/advertising/presaleDetail';
import { presaleDetailQueryOptions } from '@/features/advertising/presaleDetailQuery';
import {
  confirmPresaleOfficial,
  presaleDetailWithPhotos,
  presalePhotoSource,
} from '@/features/advertising/presaleDetailMedia';
import { PresaleDetailScene } from '@/features/advertising/PresaleDetailScene';
import { PresaleInquirySheet } from '@/features/advertising/PresaleInquirySheet';
import type { AdPhoto } from '@/features/advertising/adPhotos';
import { useListingScreenActivity } from '@/features/advertising/useListingFeedStatus';
import { authenticatedFetch } from '@/lib/authenticatedFetch';
import { APP_HOME_ROUTE, isCoreTrack } from '@/lib/releaseTrack';
import { useAuthStore } from '@/store/authStore';
import { env } from '@/lib/env';
import { useDetailMetric } from '@/features/metrics/useAdMetrics';
import { telemetry } from '@/features/metrics/telemetry';

/** Public app contract only. No preview fixtures or administrator response fallback. */
export default function PresaleScreen() {
  const { id } = useLocalSearchParams<{ id?: string | string[] }>(),
    router = useRouter();
  const status = useAuthStore((s) => s.status),
    token = useAuthStore((s) => s.accessToken),
    sessionVersion = useAuthStore((s) => s.sessionVersion);
  const enabled = useListingScreenActivity();
  const route = presaleRouteDescriptor({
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
        <ActivePresaleDetail
          key={`${sessionVersion}:${route.campaignId}`}
          campaignId={route.campaignId}
          sessionVersion={sessionVersion}
          back={back}
        />
      ) : (
        <PresaleState
          back={back}
          message={
            route.kind === 'INVALID' ? '광고 번호를 확인해 주세요.' : '현재 볼 수 없는 광고예요'
          }
        />
      )}
    </>
  );
}

function ActivePresaleDetail({
  campaignId,
  sessionVersion,
  back,
}: {
  campaignId: number;
  sessionVersion: number;
  back: () => void;
}) {
  const activationId = useId(),
    mounted = useRef(true),
    screenLive = useRef(true);
  const [inquiryOpen, setInquiryOpen] = useState(false);
  const inquirySite = useRef(''); // Non-PII context captured on explicit opening, not on polling.
  const closeInquiry = useCallback(() => setInquiryOpen(false), []);
  useFocusEffect(
    useCallback(() => {
      screenLive.current = true;
      return () => {
        screenLive.current = false;
        setInquiryOpen(false);
      };
    }, []),
  );
  const [now, setNow] = useState(Date.now);
  // An activation-specific key prevents a cached frame on fast blur/background -> resume.
  const refresh = useCallback(() => setNow(Date.now()), []);
  const query = useQuery(
    presaleDetailQueryOptions(
      {
        campaignId,
        sessionVersion,
        queryKey: ['advertising', 'presale-detail', sessionVersion, campaignId, activationId],
      },
      authenticatedFetch,
      refresh,
    ),
  );
  const accessToken = useAuthStore((s) => s.accessToken),
    authStatus = useAuthStore((s) => s.status),
    authVersion = useAuthStore((s) => s.sessionVersion);
  const renderActive =
    authStatus === 'authenticated' && authVersion === sessionVersion && accessToken !== null;
  useLayoutEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);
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
  const live = currentPresaleDetail(query.data, renderActive, query.isError, now);
  const openInquiry = () => {
    if (live && isCurrent()) {
      inquirySite.current = live.item.siteName;
      setInquiryOpen(true);
    }
  };
  const campaignUnavailable =
    query.data?.mode === 'UNAVAILABLE' ||
    (query.data?.mode === 'LIVE' &&
      !presaleAvailable(
        query.data.item,
        Date.parse(query.data.asOf) + Math.max(0, now - query.data.requestStartedAt),
      ));
  useDetailMetric(
    live ? { kind: 'PRESALE', resourceId: campaignId } : null,
    !!live && renderActive,
  );
  const imageSource = (photo: AdPhoto) =>
    live ? presalePhotoSource(photo.url, live, env.apiBaseUrl, accessToken, renderActive) : null;
  const followOfficial = (ticket: OfficialLinkTicket) =>
    confirmPresaleOfficial(
      ticket,
      async () => {
        const result = await query.refetch({ throwOnError: true });
        if (result.isError || !result.data)
          throw new Error('분양 안내를 다시 확인하지 못했습니다.');
        return result.data;
      },
      isCurrent,
      (url) => {
        telemetry.current()?.ad({ kind: 'PRESALE', resourceId: campaignId }, 'AD_CLICK', 'DETAIL');
        return Linking.openURL(url);
      },
    );
  const content = () => {
    if (live)
      return (
        <PresaleDetailScene
          item={presaleDetailWithPhotos(live, env.apiBaseUrl)}
          nowMs={live.serverNow}
          imageSource={imageSource}
          onFollowOfficial={followOfficial}
          onBack={back}
          onRequestInquiry={openInquiry}
        />
      );
    const loading = query.isPending || query.isFetching;
    return (
      <PresaleState
        back={back}
        loading={loading}
        error={query.isError}
        message={
          query.isError
            ? '분양 안내를 불러오지 못했어요.'
            : loading
              ? '분양 안내를 확인하고 있어요.'
              : '현재 볼 수 없는 광고예요'
        }
        retry={() => {
          void query.refetch();
        }}
      />
    );
  };
  return (
    <View style={styles.detailRoot}>
      {content()}
      {inquiryOpen && renderActive ? (
        <PresaleInquirySheet
          campaignId={campaignId}
          sessionVersion={sessionVersion}
          siteName={inquirySite.current}
          transport={authenticatedFetch}
          isCurrent={isCurrent}
          onClose={closeInquiry}
          campaignUnavailable={campaignUnavailable}
        />
      ) : null}
    </View>
  );
}

function PresaleState({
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
        <Text style={styles.heading}>분양 안내</Text>
      </View>
      <View style={styles.state}>
        {loading ? (
          <ActivityIndicator size="large" color={DARK_GREEN_COLOR} />
        ) : (
          <Ionicons name="business-outline" size={36} color={LABEL_COLOR} />
        )}
        <Text accessibilityRole={error ? 'alert' : 'text'} style={styles.message}>
          {message}
        </Text>
        {!loading ? (
          <Text style={styles.note}>광고의 기간과 공개 상태에 따라 표시되지 않을 수 있어요.</Text>
        ) : null}
        {error && retry ? (
          <Pressable accessibilityRole="button" onPress={retry} style={styles.button}>
            <Text style={styles.buttonText}>다시 확인</Text>
          </Pressable>
        ) : null}
      </View>
    </View>
  );
}
const styles = StyleSheet.create({
  detailRoot: { flex: 1, backgroundColor: SURFACE_COLOR },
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
  button: {
    backgroundColor: DARK_GREEN_COLOR,
    borderRadius: 18,
    paddingHorizontal: 26,
    paddingVertical: 15,
    minHeight: 48,
  },
  buttonText: { color: SURFACE_COLOR, fontSize: 14, fontFamily: TAB_LABEL_FONT_BOLD },
});
