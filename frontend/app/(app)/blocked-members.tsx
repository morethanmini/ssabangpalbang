import Ionicons from '@expo/vector-icons/Ionicons';
import { useInfiniteQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Image } from 'expo-image';
import { StatusBar } from 'expo-status-bar';
import { useRouter } from 'expo-router';
import { ActivityIndicator, FlatList, Pressable, StyleSheet, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { appAlert } from '@/components/AppDialog';
import {
  BORDER_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SCREEN_BACKGROUND_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import { characterAvatarSource } from '@/features/character/characterAvatar';
import {
  getMyBlocks,
  MyPageApiError,
  unblockMember,
  type BlockedMember,
} from '@/features/member/api/myPage';
import {
  MEMBER_BLOCK_INVALIDATE_KEYS,
  MY_BLOCKS_QUERY_KEY,
  memberBlockErrorMessage,
} from '@/features/member/memberBlock';
import { useAuthStore } from '@/store/authStore';

const PAGE_SIZE = 20;

function formatBlockedAt(value: string): string {
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return '';
  return `${new Intl.DateTimeFormat('ko-KR', {
    year: 'numeric',
    month: 'numeric',
    day: 'numeric',
    timeZone: 'Asia/Seoul',
  }).format(parsed)} 차단`;
}

/**
 * 차단한 사용자 목록(FE-010). 설정 → 계정에서 들어온다.
 * 최근 차단순이고, 탈퇴(유예 포함)한 회원은 서버가 빼서 준다. 닉네임·프로필은 조회 시점 값이다.
 */
export default function BlockedMembersScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const queryClient = useQueryClient();
  const sessionVersion = useAuthStore((state) => state.sessionVersion);
  const blocksQuery = useInfiniteQuery({
    queryKey: [...MY_BLOCKS_QUERY_KEY, sessionVersion, { size: PAGE_SIZE }],
    queryFn: ({ pageParam }) => getMyBlocks(pageParam, PAGE_SIZE),
    initialPageParam: undefined as number | undefined,
    getNextPageParam: (lastPage) =>
      lastPage.hasNext && lastPage.nextCursor !== null ? lastPage.nextCursor : undefined,
  });
  const unblockMutation = useMutation({
    mutationFn: (member: BlockedMember) => unblockMember(member.memberId),
    onSuccess: async () => {
      // 해제하면 서버가 숨겼던 그 회원의 쪽지·팔로우 알림이 다시 보이므로 알림·홈 요약도 다시 받는다.
      // MY_BLOCKS_QUERY_KEY 는 ['member', 'me'] 무효화에 포함된다.
      await Promise.all(
        MEMBER_BLOCK_INVALIDATE_KEYS.map((queryKey) => queryClient.invalidateQueries({ queryKey })),
      );
    },
    onError: (error) => {
      appAlert(
        '차단을 해제하지 못했어요',
        memberBlockErrorMessage(
          'unblock',
          error instanceof MyPageApiError ? error.code : undefined,
        ),
      );
    },
  });
  const members = blocksQuery.data?.pages.flatMap((page) => page.content) ?? [];

  const confirmUnblock = (member: BlockedMember) => {
    appAlert(
      `${member.nickname}님 차단을 해제할까요?`,
      '앞으로 이 회원의 글과 메시지가 다시 보여요. 끊긴 팔로우는 다시 맺어야 해요.',
      [
        { text: '취소', style: 'cancel' },
        { text: '해제', onPress: () => unblockMutation.mutate(member) },
      ],
    );
  };

  const goBack = () => {
    if (router.canGoBack()) {
      router.back();
      return;
    }
    router.replace('/(app)/settings');
  };

  return (
    <View style={styles.screen}>
      <StatusBar style="dark" />
      <View style={[styles.header, { paddingTop: insets.top + 10 }]}>
        <Pressable
          accessibilityLabel="설정으로 돌아가기"
          accessibilityRole="button"
          onPress={goBack}
          style={({ pressed }) => [styles.headerButton, pressed && styles.pressed]}
        >
          <Ionicons color={TEXT_COLOR} name="chevron-back" size={25} />
        </Pressable>
        <Text style={styles.headerTitle}>차단한 사용자</Text>
        <View style={styles.headerButton} />
      </View>

      {blocksQuery.isPending ? (
        <View style={styles.state}>
          <ActivityIndicator color={PRIMARY_COLOR} />
        </View>
      ) : blocksQuery.isError ? (
        <View style={styles.state}>
          <Text style={styles.stateTitle}>차단 목록을 불러오지 못했어요</Text>
          <Pressable
            accessibilityRole="button"
            onPress={() => void blocksQuery.refetch()}
            style={({ pressed }) => [styles.retryButton, pressed && styles.pressed]}
          >
            <Text style={styles.retryText}>다시 시도</Text>
          </Pressable>
        </View>
      ) : (
        <FlatList
          contentContainerStyle={[styles.list, { paddingBottom: Math.max(insets.bottom, 20) + 20 }]}
          data={members}
          keyExtractor={(member) => member.memberId.toString()}
          ListEmptyComponent={
            <View style={styles.state}>
              <Ionicons color={MUTED_TEXT_COLOR} name="ban-outline" size={30} />
              <Text style={styles.stateTitle}>차단한 사용자가 없어요</Text>
              <Text style={styles.stateCaption}>
                프로필의 ⋯ 메뉴에서 차단하면 여기에서 확인할 수 있어요.
              </Text>
            </View>
          }
          ListFooterComponent={
            blocksQuery.isFetchingNextPage ? (
              <ActivityIndicator color={PRIMARY_COLOR} style={styles.footerLoading} />
            ) : null
          }
          ListHeaderComponent={
            members.length > 0 ? (
              <Text style={styles.notice}>
                차단한 회원의 글·댓글·채팅 메시지는 보이지 않고, 서로 팔로우와 쪽지를 할 수 없어요.
                상대에게는 알리지 않아요.
              </Text>
            ) : null
          }
          onEndReached={() => {
            if (blocksQuery.hasNextPage && !blocksQuery.isFetchingNextPage) {
              void blocksQuery.fetchNextPage();
            }
          }}
          onEndReachedThreshold={0.4}
          renderItem={({ item }) => {
            const unblocking =
              unblockMutation.isPending && unblockMutation.variables?.memberId === item.memberId;
            return (
              <View style={styles.row}>
                <Image
                  accessible={false}
                  contentFit="cover"
                  source={
                    item.profileImageUrl
                      ? { uri: item.profileImageUrl }
                      : characterAvatarSource(item.selectedCharacterId)
                  }
                  style={styles.avatar}
                />
                <View style={styles.rowText}>
                  <Text numberOfLines={1} style={styles.nickname}>
                    {item.nickname}
                  </Text>
                  <Text style={styles.blockedAt}>{formatBlockedAt(item.blockedAt)}</Text>
                </View>
                <Pressable
                  accessibilityLabel={`${item.nickname}님 차단 해제`}
                  accessibilityRole="button"
                  accessibilityState={{ busy: unblocking, disabled: unblockMutation.isPending }}
                  disabled={unblockMutation.isPending}
                  onPress={() => confirmUnblock(item)}
                  style={({ pressed }) => [styles.unblockButton, pressed && styles.pressed]}
                >
                  {unblocking ? (
                    <ActivityIndicator color={PRIMARY_COLOR} size="small" />
                  ) : (
                    <Text style={styles.unblockText}>차단 해제</Text>
                  )}
                </Pressable>
              </View>
            );
          }}
        />
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: SCREEN_BACKGROUND_COLOR },
  header: {
    minHeight: 66,
    paddingHorizontal: 12,
    backgroundColor: SCREEN_BACKGROUND_COLOR,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  headerButton: {
    width: 44,
    height: 44,
    borderRadius: 22,
    alignItems: 'center',
    justifyContent: 'center',
  },
  headerTitle: { color: TEXT_COLOR, fontSize: 19, fontWeight: '900', letterSpacing: -0.5 },
  list: { paddingHorizontal: 20, paddingTop: 12, flexGrow: 1 },
  notice: {
    marginBottom: 12,
    marginHorizontal: 4,
    color: MUTED_TEXT_COLOR,
    fontSize: 12,
    fontWeight: '600',
    lineHeight: 18,
  },
  row: {
    minHeight: 74,
    marginBottom: 10,
    paddingHorizontal: 16,
    paddingVertical: 12,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 20,
    backgroundColor: SURFACE_COLOR,
    flexDirection: 'row',
    alignItems: 'center',
  },
  avatar: {
    width: 44,
    height: 44,
    marginRight: 12,
    borderRadius: 22,
    backgroundColor: SOFT_GREEN_COLOR,
  },
  rowText: { minWidth: 0, flex: 1, paddingRight: 10 },
  nickname: { color: TEXT_COLOR, fontSize: 15, fontWeight: '900' },
  blockedAt: { marginTop: 4, color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '600' },
  unblockButton: {
    minWidth: 76,
    minHeight: 36,
    paddingHorizontal: 12,
    borderRadius: 18,
    backgroundColor: SOFT_GREEN_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  unblockText: { color: PRIMARY_COLOR, fontSize: 13, fontWeight: '800' },
  state: { flex: 1, minHeight: 280, alignItems: 'center', justifyContent: 'center', gap: 10 },
  stateTitle: { color: TEXT_COLOR, fontSize: 16, fontWeight: '900' },
  stateCaption: {
    paddingHorizontal: 24,
    color: MUTED_TEXT_COLOR,
    fontSize: 13,
    fontWeight: '600',
    lineHeight: 19,
    textAlign: 'center',
  },
  retryButton: {
    minHeight: 40,
    paddingHorizontal: 18,
    borderRadius: 20,
    backgroundColor: SOFT_GREEN_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  retryText: { color: PRIMARY_COLOR, fontSize: 14, fontWeight: '800' },
  footerLoading: { marginVertical: 16 },
  pressed: { opacity: 0.65 },
});
