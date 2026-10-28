import Ionicons from '@expo/vector-icons/Ionicons';
import { useQuery } from '@tanstack/react-query';
import { Redirect, Stack, useLocalSearchParams, useRouter } from 'expo-router';
import { ActivityIndicator, Pressable, StyleSheet, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { GlassIconButton } from '@/components/GlassIconButton';
import { TAB_LABEL_FONT_BOLD } from '@/components/TabIcon';
import { DARK_GREEN_COLOR, LABEL_COLOR, SURFACE_COLOR } from '@/constants/colors';
import { listingRouteDescriptor } from '@/features/advertising/listingAccess';
import { fetchListingDetailStatus } from '@/features/advertising/listingFeed';
import { useListingScreenActivity } from '@/features/advertising/useListingFeedStatus';
import { authenticatedFetch } from '@/lib/authenticatedFetch';
import { APP_HOME_ROUTE, isCoreTrack } from '@/lib/releaseTrack';
import { useAuthStore } from '@/store/authStore';

/** Public app detail never imports fixture data or calls an administrator endpoint. */
export default function ListingScreen() {
  const { id } = useLocalSearchParams<{ id?: string | string[] }>(),
    router = useRouter(),
    insets = useSafeAreaInsets();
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
  const query = useQuery({
    queryKey:
      route.kind === 'REQUEST'
        ? route.queryKey
        : ['advertising', 'listing-detail', 'blocked', sessionVersion],
    enabled: route.kind === 'REQUEST',
    queryFn: ({ signal }) => {
      if (route.kind !== 'REQUEST') throw new Error('매물 조회 문맥이 없습니다.');
      return fetchListingDetailStatus(route.listingId, authenticatedFetch, sessionVersion, signal);
    },
    retry: false,
    gcTime: 0,
    staleTime: 0,
    placeholderData: undefined,
    throwOnError: false,
  });
  if (route.kind === 'CORE_BLOCKED') return <Redirect href={APP_HOME_ROUTE} />;
  if (route.kind === 'AUTH_REQUIRED') return <Redirect href="/(auth)/login" />;
  const loading = route.kind === 'REQUEST' && query.isPending;
  const message =
    route.kind === 'INVALID'
      ? '매물 번호를 확인해 주세요.'
      : query.isError
        ? '매물 정보를 불러오지 못했어요.'
        : loading
          ? '매물 정보를 확인하고 있어요.'
          : '현재 볼 수 없는 매물이에요';
  const back = () => (router.canGoBack() ? router.back() : router.replace(APP_HOME_ROUTE));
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
        {loading ? (
          <ActivityIndicator size="large" color={DARK_GREEN_COLOR} />
        ) : (
          <Ionicons name="home-outline" size={36} color={LABEL_COLOR} />
        )}
        <Text accessibilityRole={query.isError ? 'alert' : 'text'} style={styles.message}>
          {message}
        </Text>
        {!loading ? (
          <Text style={styles.note}>등록 상태와 공개 여부에 따라 표시되지 않을 수 있어요.</Text>
        ) : null}
        {query.isError && route.kind === 'REQUEST' ? (
          <Pressable
            accessibilityRole="button"
            onPress={() => {
              void query.refetch();
            }}
            style={styles.button}
          >
            <Text style={styles.buttonText}>다시 확인</Text>
          </Pressable>
        ) : null}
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
  button: {
    backgroundColor: DARK_GREEN_COLOR,
    borderRadius: 18,
    paddingHorizontal: 26,
    paddingVertical: 15,
    minHeight: 48,
  },
  buttonText: { color: SURFACE_COLOR, fontSize: 14, fontFamily: TAB_LABEL_FONT_BOLD },
});
