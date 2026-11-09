import Ionicons from '@expo/vector-icons/Ionicons';
import { randomUUID } from 'expo-crypto';
import { useEffect, useRef, useState } from 'react';
import {
  ActivityIndicator,
  AppState,
  FlatList,
  Pressable,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { TAB_LABEL_FONT_BOLD, TAB_LABEL_FONT_SEMIBOLD } from '@/components/TabIcon';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  LABEL_COLOR,
  SCREEN_BACKGROUND_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import type { PresaleFeedTransport } from './presaleFeed';
import {
  createPartnerRequestsSession,
  partnerRequestStatus,
  partnerRequestDetail,
  type PartnerRequestsSession,
  type PartnerRequestsSnapshot,
} from './partnerRequests';

export function PartnerRequestsScene({
  sessionVersion,
  transport,
  isCurrent,
  onBack,
  onOpenRequest,
}: {
  sessionVersion: number;
  transport: PresaleFeedTransport;
  isCurrent: () => boolean;
  onBack: () => void;
  onOpenRequest: (id: string) => void;
}) {
  const insets = useSafeAreaInsets(),
    session = useRef<PartnerRequestsSession | null>(null);
  const [state, setState] = useState<PartnerRequestsSnapshot>({
    phase: 'LOADING',
    items: [],
    hasMore: false,
    message: null,
    pendingId: null,
  });
  useEffect(() => {
    const current = createPartnerRequestsSession({
      sessionVersion,
      transport,
      isCurrent,
      id: randomUUID,
    });
    session.current = current;
    const unsub = current.subscribe(() => setState(current.getSnapshot()));
    void current.load();
    const activity = AppState.addEventListener('change', (next) => {
      if (next !== 'active') current.dispose();
    });
    return () => {
      unsub();
      current.dispose();
      activity.remove();
      session.current = null;
    };
  }, [sessionVersion, transport, isCurrent]);
  const busy = ['WORKING', 'LOADING'].includes(state.phase),
    uncertain = state.phase === 'UNCERTAIN';
  return (
    <View style={[styles.screen, { paddingTop: insets.top }]}>
      <View style={styles.header}>
        <Pressable
          accessibilityLabel="내 상담 요청 닫기"
          accessibilityRole="button"
          onPress={onBack}
          style={styles.icon}
        >
          <Ionicons name="chevron-back" size={24} color={DARK_GREEN_COLOR} />
        </Pressable>
        <Text accessibilityRole="header" style={styles.title}>
          내 제휴 상담 요청
        </Text>
        <Pressable
          accessibilityLabel="상담 요청 새로고침"
          accessibilityRole="button"
          disabled={busy || uncertain}
          accessibilityState={{ disabled: busy || uncertain }}
          onPress={() => {
            void session.current?.load();
          }}
          style={styles.icon}
        >
          <Ionicons name="refresh-outline" size={22} color={LABEL_COLOR} />
        </Pressable>
      </View>
      <FlatList
        data={state.items}
        keyExtractor={(item) => item.id}
        contentContainerStyle={[styles.list, { paddingBottom: Math.max(24, insets.bottom + 16) }]}
        keyboardShouldPersistTaps="handled"
        ListHeaderComponent={
          <View style={styles.intro}>
            <Text style={styles.description}>선택한 업체에 신청한 상담을 확인해요.</Text>
            <Text style={styles.caption}>접수·업체 전달은 견적 수락이나 계약 완료가 아니에요.</Text>
            {state.message ? (
              <View accessibilityRole="alert" style={styles.feedback}>
                <Text style={styles.description}>{state.message}</Text>
                {uncertain ? (
                  <Pressable
                    accessibilityRole="button"
                    accessibilityLabel="동의 철회 결과 확인"
                    onPress={() => {
                      void session.current?.retry();
                    }}
                    style={styles.secondary}
                  >
                    <Text style={styles.actionText}>철회 결과 확인</Text>
                  </Pressable>
                ) : null}
              </View>
            ) : null}
          </View>
        }
        ListEmptyComponent={
          state.phase === 'LOADING' ? (
            <View style={styles.empty}>
              <ActivityIndicator color={DARK_GREEN_COLOR} />
              <Text style={styles.description}>상담 요청을 확인하고 있어요.</Text>
            </View>
          ) : state.phase === 'READY' ? (
            <View style={styles.empty}>
              <View style={styles.emptyIcon}>
                <Ionicons
                  accessible={false}
                  name="chatbubble-ellipses-outline"
                  size={28}
                  color={DARK_GREEN_COLOR}
                />
              </View>
              <Text style={styles.cardTitle}>아직 신청한 상담이 없어요</Text>
              <Text style={styles.description}>
                단지 상세에서 이사·인테리어 업체를 선택해 상담을 신청할 수 있어요.
              </Text>
            </View>
          ) : null
        }
        renderItem={({ item }) => (
          <Pressable
            accessibilityRole="button"
            accessibilityLabel={`${item.recipientName}, ${item.kind === 'MOVING' ? '이사' : '인테리어'} 상담, ${new Date(item.receivedAt).toLocaleString('ko-KR', { timeZone: 'Asia/Seoul' })} 접수, ${partnerRequestStatus(item)}, 상담 요청 상세 보기`}
            accessibilityHint="상담 내역과 정보 제공 동의 상태를 확인해요"
            disabled={state.phase !== 'READY'}
            accessibilityState={{ disabled: state.phase !== 'READY' }}
            onPress={() => {
              if (isCurrent()) onOpenRequest(item.id);
            }}
            style={({ pressed }) => [styles.card, pressed && styles.pressed]}
          >
            <View style={styles.top}>
              <Text style={styles.kind}>{item.kind === 'MOVING' ? '이사' : '인테리어'}</Text>
              <Text style={styles.status}>{partnerRequestStatus(item)}</Text>
            </View>
            <Text style={styles.cardTitle}>{item.recipientName}</Text>
            <Text style={styles.caption}>
              {new Date(item.receivedAt).toLocaleDateString('ko-KR', { timeZone: 'Asia/Seoul' })}{' '}
              신청
            </Text>
            {item.lifecycle === 'ACTIVE' ? (
              <Text style={styles.description}>{partnerRequestDetail(item)}</Text>
            ) : null}
            {['REQUIRED', 'REQUESTED'].includes(item.deletionFollowUp) ? (
              <Text style={styles.description}>업체에 전달된 정보 삭제 확인 중</Text>
            ) : item.deletionFollowUp === 'CONFIRMED' ? (
              <Text style={styles.description}>업체 정보 삭제 확인 완료</Text>
            ) : null}
            <View style={styles.more}>
              <Text style={styles.moreText}>더보기</Text>
              <Ionicons accessible={false} name="chevron-forward" size={16} color={LABEL_COLOR} />
            </View>
          </Pressable>
        )}
        ListFooterComponent={
          state.hasMore && state.phase === 'READY' ? (
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="상담 요청 더 보기"
              onPress={() => {
                void session.current?.more();
              }}
              style={styles.secondary}
            >
              <Text style={styles.actionText}>더 보기</Text>
            </Pressable>
          ) : state.phase === 'WORKING' ? (
            <ActivityIndicator color={DARK_GREEN_COLOR} style={styles.loader} />
          ) : state.phase === 'ERROR' ? (
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="상담 요청 다시 불러오기"
              onPress={() => {
                void session.current?.load();
              }}
              style={styles.secondary}
            >
              <Text style={styles.actionText}>다시 불러오기</Text>
            </Pressable>
          ) : null
        }
      />
    </View>
  );
}
const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: SCREEN_BACKGROUND_COLOR },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 12,
    paddingVertical: 8,
    gap: 8,
    backgroundColor: SURFACE_COLOR,
  },
  icon: { width: 48, height: 48, justifyContent: 'center', alignItems: 'center' },
  title: {
    flex: 1,
    fontSize: 19,
    lineHeight: 28,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_BOLD,
  },
  list: { padding: 20, gap: 14 },
  intro: { gap: 8, paddingVertical: 8, marginBottom: 8 },
  description: { fontSize: 14, lineHeight: 23, color: LABEL_COLOR },
  caption: { fontSize: 12, lineHeight: 20, color: LABEL_COLOR },
  card: {
    backgroundColor: SURFACE_COLOR,
    borderRadius: 22,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    padding: 20,
    gap: 10,
  },
  top: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
    gap: 12,
    flexWrap: 'wrap',
  },
  kind: { fontSize: 13, lineHeight: 21, color: LABEL_COLOR, fontFamily: TAB_LABEL_FONT_SEMIBOLD },
  status: {
    fontSize: 12,
    lineHeight: 20,
    color: DARK_GREEN_COLOR,
    backgroundColor: SOFT_GREEN_COLOR,
    borderRadius: 10,
    paddingHorizontal: 10,
    paddingVertical: 4,
  },
  cardTitle: {
    fontSize: 18,
    lineHeight: 28,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_BOLD,
  },
  more: {
    minHeight: 48,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
    borderTopWidth: 1,
    borderColor: BORDER_COLOR,
    paddingTop: 12,
    marginTop: 4,
  },
  moreText: { fontSize: 13, lineHeight: 21, color: LABEL_COLOR },
  secondary: {
    minHeight: 52,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 16,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    padding: 14,
    backgroundColor: SURFACE_COLOR,
  },
  actionText: {
    fontSize: 14,
    lineHeight: 22,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_SEMIBOLD,
  },
  feedback: { padding: 16, backgroundColor: SOFT_GREEN_COLOR, borderRadius: 16, gap: 12 },
  empty: { alignItems: 'center', gap: 16, paddingHorizontal: 20, paddingVertical: 48 },
  emptyIcon: { backgroundColor: SOFT_GREEN_COLOR, borderRadius: 28, padding: 16 },
  loader: { padding: 20 },
  pressed: { opacity: 0.7 },
});
