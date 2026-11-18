import Ionicons from '@expo/vector-icons/Ionicons';
import { randomUUID } from 'expo-crypto';
import { useEffect, useRef, useState } from 'react';
import {
  ActivityIndicator,
  Alert,
  AppState,
  Pressable,
  ScrollView,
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
  createPartnerRequestDetailSession,
  partnerRequestDetail,
  partnerRequestStatus,
  type PartnerRequest,
  type PartnerRequestsSession,
  type PartnerRequestsSnapshot,
} from './partnerRequests';

export function PartnerRequestDetailScene({
  inquiryId,
  sessionVersion,
  transport,
  isCurrent,
  onBack,
  onNewRequest,
}: {
  inquiryId: string;
  sessionVersion: number;
  transport: PresaleFeedTransport;
  isCurrent: () => boolean;
  onBack: () => void;
  onNewRequest: (item: PartnerRequest) => void;
}) {
  const insets = useSafeAreaInsets();
  const session = useRef<PartnerRequestsSession | null>(null);
  const [state, setState] = useState<PartnerRequestsSnapshot>({
    phase: 'LOADING',
    items: [],
    hasMore: false,
    message: null,
    pendingId: null,
  });
  useEffect(() => {
    const current = createPartnerRequestDetailSession({
      inquiryId,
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
  }, [inquiryId, sessionVersion, transport, isCurrent]);
  const item = state.items[0];
  const busy = state.phase === 'LOADING' || state.phase === 'WORKING';
  const uncertain = state.phase === 'UNCERTAIN';
  const canChange = state.phase === 'READY' && item?.lifecycle === 'ACTIVE';
  const withdraw = () => {
    const current = session.current;
    if (!current || !item || !canChange || !isCurrent()) return;
    Alert.alert(
      '정보 제공에 동의하지 않으시겠어요?',
      (item.deliveryStatus === 'DELIVERED'
        ? '이미 업체에 전달된 정보는 즉시 회수되지 않아요. 업체의 삭제 확인이 별도로 필요해요.'
        : '아직 전달되지 않은 신청 정보가 삭제돼요.') + ' 다시 동의하려면 새 상담을 신청해야 해요.',
      [
        { text: '돌아가기', style: 'cancel', onPress() {} },
        {
          text: '비동의로 변경',
          style: 'destructive',
          onPress: () => {
            if (isCurrent()) void current.withdraw(item.id, true);
          },
        },
      ],
    );
  };
  return (
    <View style={[styles.screen, { paddingTop: insets.top }]}>
      <View style={styles.header}>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="상담 요청 상세 닫기"
          onPress={onBack}
          style={styles.icon}
        >
          <Ionicons name="chevron-back" size={24} color={DARK_GREEN_COLOR} />
        </Pressable>
        <Text accessibilityRole="header" style={styles.title}>
          상담 요청 상세
        </Text>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="상담 요청 상세 새로고침"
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
      <ScrollView
        contentContainerStyle={[
          styles.content,
          { paddingBottom: Math.max(28, insets.bottom + 16) },
        ]}
      >
        {state.message ? (
          <View accessibilityRole="alert" style={styles.feedback}>
            <Text style={styles.description}>{state.message}</Text>
            {uncertain ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="비동의 변경 결과 확인"
                onPress={() => {
                  void session.current?.retry();
                }}
                style={styles.secondary}
              >
                <Text style={styles.actionText}>변경 결과 확인</Text>
              </Pressable>
            ) : null}
          </View>
        ) : null}
        {item ? (
          <>
            <View style={styles.summary}>
              <View style={styles.top}>
                <Text style={styles.kind}>{item.kind === 'MOVING' ? '이사' : '인테리어'} 상담</Text>
                <Text style={styles.status}>{partnerRequestStatus(item)}</Text>
              </View>
              <Text style={styles.businessName}>{item.recipientName}</Text>
              <View style={styles.received}>
                <Text style={styles.description}>접수일</Text>
                <Text style={styles.value}>
                  {new Date(item.receivedAt).toLocaleString('ko-KR', {
                    timeZone: 'Asia/Seoul',
                    year: 'numeric',
                    month: 'long',
                    day: 'numeric',
                    hour: '2-digit',
                    minute: '2-digit',
                  })}
                </Text>
              </View>
              {partnerRequestDetail(item) ? (
                <Text style={styles.description}>{partnerRequestDetail(item)}</Text>
              ) : null}
              {['REQUIRED', 'REQUESTED'].includes(item.deletionFollowUp) ? (
                <Text style={styles.description}>업체에 전달된 정보 삭제 확인 중</Text>
              ) : item.deletionFollowUp === 'CONFIRMED' ? (
                <Text style={styles.description}>업체 정보 삭제 확인 완료</Text>
              ) : null}
            </View>
            <View style={styles.consent}>
              <Text accessibilityRole="header" style={styles.sectionTitle}>
                정보 제공 동의
              </Text>
              {item.lifecycle === 'ACTIVE' || item.lifecycle === 'WITHDRAWN' ? (
                <>
                  <View
                    accessibilityRole="radiogroup"
                    accessibilityLabel="정보 제공 동의 상태"
                    style={styles.options}
                  >
                    <Pressable
                      accessibilityRole="radio"
                      accessibilityLabel="정보 제공 동의 선택"
                      accessibilityState={{ checked: item.lifecycle === 'ACTIVE', disabled: true }}
                      disabled
                      style={[styles.option, item.lifecycle === 'ACTIVE' && styles.selected]}
                    >
                      <Ionicons
                        accessible={false}
                        name={item.lifecycle === 'ACTIVE' ? 'radio-button-on' : 'radio-button-off'}
                        size={22}
                        color={item.lifecycle === 'ACTIVE' ? DARK_GREEN_COLOR : LABEL_COLOR}
                      />
                      <Text style={styles.optionText}>동의</Text>
                    </Pressable>
                    <Pressable
                      accessibilityRole="radio"
                      accessibilityLabel="정보 제공 비동의 선택"
                      accessibilityState={{
                        checked: item.lifecycle === 'WITHDRAWN',
                        disabled: !canChange,
                      }}
                      disabled={!canChange}
                      onPress={withdraw}
                      style={({ pressed }) => [
                        styles.option,
                        item.lifecycle === 'WITHDRAWN' && styles.selected,
                        pressed && styles.pressed,
                      ]}
                    >
                      <Ionicons
                        accessible={false}
                        name={
                          item.lifecycle === 'WITHDRAWN' ? 'radio-button-on' : 'radio-button-off'
                        }
                        size={22}
                        color={item.lifecycle === 'WITHDRAWN' ? DARK_GREEN_COLOR : LABEL_COLOR}
                      />
                      <Text style={styles.optionText}>비동의</Text>
                      {busy && state.pendingId === item.id ? (
                        <ActivityIndicator color={DARK_GREEN_COLOR} />
                      ) : null}
                    </Pressable>
                  </View>
                  <Text style={styles.description}>
                    {item.lifecycle === 'WITHDRAWN'
                      ? '정보 제공 동의가 철회되었어요. 다시 동의하려면 새 상담을 신청해 주세요.'
                      : '비동의로 바꾸면 저장된 신청 정보가 삭제돼요. 변경 전에 한 번 더 확인해요.'}
                  </Text>
                  {item.deliveryStatus === 'DELIVERED' ? (
                    <Text style={styles.caption}>
                      이미 업체에 전달된 정보는 즉시 회수되지 않으며, 업체 삭제 확인이 별도로
                      필요해요.
                    </Text>
                  ) : null}
                  {item.lifecycle === 'WITHDRAWN' ? (
                    <Pressable
                      accessibilityRole="button"
                      accessibilityLabel="새 상담 신청"
                      disabled={state.phase !== 'READY'}
                      onPress={() => {
                        if (isCurrent() && state.phase === 'READY') onNewRequest(item);
                      }}
                      style={({ pressed }) => [styles.primary, pressed && styles.pressed]}
                    >
                      <Text style={styles.primaryText}>새 상담 신청</Text>
                    </Pressable>
                  ) : null}
                </>
              ) : (
                <Text style={styles.description}>
                  요청이 종료되어 정보 제공 동의 상태를 변경할 수 없어요.
                </Text>
              )}
              <Text style={styles.caption}>
                정보 제공 동의 변경은 업체와 체결한 서비스 계약의 취소와는 별개예요.
              </Text>
            </View>
          </>
        ) : busy ? (
          <View style={styles.empty}>
            <ActivityIndicator color={DARK_GREEN_COLOR} />
            <Text style={styles.description}>상담 요청을 확인하고 있어요.</Text>
          </View>
        ) : (
          <View style={styles.empty}>
            <Text style={styles.sectionTitle}>상담 요청을 확인할 수 없어요</Text>
            <Text style={styles.description}>
              내 요청 목록에서 다시 선택하거나 새로고침해 주세요.
            </Text>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="상담 요청 상세 다시 불러오기"
              onPress={() => {
                void session.current?.load();
              }}
              style={styles.secondary}
            >
              <Text style={styles.actionText}>다시 불러오기</Text>
            </Pressable>
          </View>
        )}
      </ScrollView>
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
  content: { padding: 20, gap: 24 },
  summary: {
    padding: 20,
    gap: 14,
    borderRadius: 22,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SURFACE_COLOR,
  },
  top: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    flexWrap: 'wrap',
    gap: 12,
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
  businessName: {
    fontSize: 22,
    lineHeight: 32,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_BOLD,
  },
  received: { gap: 4, borderTopWidth: 1, borderColor: BORDER_COLOR, paddingTop: 14 },
  value: { fontSize: 14, lineHeight: 23, color: DARK_GREEN_COLOR },
  description: { fontSize: 14, lineHeight: 23, color: LABEL_COLOR },
  caption: { fontSize: 12, lineHeight: 20, color: LABEL_COLOR },
  consent: { gap: 14 },
  sectionTitle: {
    fontSize: 18,
    lineHeight: 28,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_BOLD,
  },
  options: { gap: 10 },
  option: {
    minHeight: 56,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    padding: 16,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SURFACE_COLOR,
  },
  selected: { borderColor: DARK_GREEN_COLOR, backgroundColor: SOFT_GREEN_COLOR },
  optionText: {
    flex: 1,
    fontSize: 15,
    lineHeight: 24,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_SEMIBOLD,
  },
  feedback: { padding: 16, gap: 12, borderRadius: 16, backgroundColor: SOFT_GREEN_COLOR },
  secondary: {
    minHeight: 52,
    alignItems: 'center',
    justifyContent: 'center',
    padding: 14,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SURFACE_COLOR,
  },
  actionText: {
    fontSize: 14,
    lineHeight: 22,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_SEMIBOLD,
  },
  primary: {
    minHeight: 52,
    alignItems: 'center',
    justifyContent: 'center',
    padding: 14,
    borderRadius: 16,
    backgroundColor: DARK_GREEN_COLOR,
  },
  primaryText: {
    fontSize: 15,
    lineHeight: 24,
    color: SURFACE_COLOR,
    fontFamily: TAB_LABEL_FONT_BOLD,
  },
  empty: { alignItems: 'center', gap: 16, paddingVertical: 48 },
  pressed: { opacity: 0.7 },
});
