import Ionicons from '@expo/vector-icons/Ionicons';
import { StatusBar } from 'expo-status-bar';
import { useRouter } from 'expo-router';
import { useState } from 'react';
import {
  ActivityIndicator,
  Pressable,
  RefreshControl,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  ERROR_BACKGROUND_COLOR,
  ERROR_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SCREEN_BACKGROUND_COLOR,
  SOFT_BACKGROUND_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import {
  APPEAL_GUIDE,
  formatKst,
  isRestrictedNow,
  remainingText,
  RESTRICTED_FEATURES,
  ALLOWED_DURING_RESTRICTION,
  sanctionPeriodText,
  sanctionReasonLabel,
  sanctionStatus,
  sanctionStatusLabel,
  sanctionTypeLabel,
  type SanctionStatus,
} from '@/features/sanction/sanction';
import { useMySanctions } from '@/features/sanction/useMySanctions';
import { openSupportMail } from '@/lib/openSupportMail';

const STATUS_COLORS: Record<SanctionStatus, { text: string; background: string }> = {
  ACTIVE: { text: ERROR_COLOR, background: ERROR_BACKGROUND_COLOR },
  SCHEDULED: { text: '#B7791F', background: '#FFF6E0' },
  WARNING: { text: '#B7791F', background: '#FFF6E0' },
  ENDED: { text: DARK_GREEN_COLOR, background: SOFT_BACKGROUND_COLOR },
  RELEASED: { text: PRIMARY_COLOR, background: SOFT_GREEN_COLOR },
};

/** 내 제재(FE-011). 본인 제재만 서버가 돌려준다. 신고자 정보·내부 메모는 없다. */
export default function MySanctionsScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const query = useMySanctions();
  // 남은 시간 계산 기준. 다시 불러올 때마다 새로 잡는다(렌더 중 Date.now() 를 쓰지 않는다).
  const [now, setNow] = useState(() => Date.now());
  const refresh = () => {
    setNow(Date.now());
    void query.refetch();
  };

  const data = query.data;
  const restricted = isRestrictedNow(data, now);

  return (
    <View style={[styles.screen, { paddingTop: insets.top }]}>
      <StatusBar style="dark" />
      <View style={styles.header}>
        <Pressable
          accessibilityLabel="뒤로 가기"
          accessibilityRole="button"
          hitSlop={8}
          onPress={() => (router.canGoBack() ? router.back() : router.replace('/(app)/(tabs)/my'))}
          style={({ pressed }) => [styles.headerButton, pressed && styles.pressed]}
        >
          <Ionicons color={TEXT_COLOR} name="chevron-back" size={26} />
        </Pressable>
        <Text style={styles.headerTitle}>내 제재</Text>
        <View style={styles.headerButton} />
      </View>

      {query.isPending ? (
        <View style={styles.state}>
          <ActivityIndicator color={PRIMARY_COLOR} />
        </View>
      ) : query.isError ? (
        <View style={styles.state}>
          <Text style={styles.stateTitle}>제재 내역을 불러오지 못했어요.</Text>
          <Pressable
            accessibilityRole="button"
            onPress={refresh}
            style={({ pressed }) => [styles.secondaryButton, pressed && styles.pressed]}
          >
            <Text style={styles.secondaryText}>다시 시도</Text>
          </Pressable>
        </View>
      ) : (
        <ScrollView
          contentContainerStyle={[styles.content, { paddingBottom: insets.bottom + 32 }]}
          refreshControl={<RefreshControl onRefresh={refresh} refreshing={query.isRefetching} />}
        >
          <Text style={styles.lead}>운영자가 내린 경고와 소통 제한이에요. 나만 볼 수 있어요.</Text>

          {restricted ? (
            <View style={[styles.card, styles.activeCard]}>
              <Text style={styles.activeTitle}>지금 소통 제한 중이에요</Text>
              <Text style={styles.cardBody}>
                {`${formatKst(data?.restrictedUntil)}까지 (${remainingText(data?.restrictedUntil, now)} 남음)`}
              </Text>
              <Text style={styles.cardMeta}>{`막히는 기능: ${RESTRICTED_FEATURES}`}</Text>
              <Text style={styles.cardMeta}>{ALLOWED_DURING_RESTRICTION}</Text>
            </View>
          ) : null}

          {data && data.sanctions.length === 0 ? (
            <View style={styles.card}>
              <Text style={styles.cardTitle}>받은 제재가 없어요.</Text>
            </View>
          ) : null}

          {data?.sanctions.map((item) => {
            const status = sanctionStatus(item, now);
            const colors = STATUS_COLORS[status];
            return (
              <View key={item.sanctionId} style={styles.card}>
                <View style={styles.cardRow}>
                  <Text style={styles.cardTitle}>{sanctionTypeLabel(item.type)}</Text>
                  <View style={[styles.statusPill, { backgroundColor: colors.background }]}>
                    <Text style={[styles.statusText, { color: colors.text }]}>
                      {sanctionStatusLabel(status)}
                    </Text>
                  </View>
                </View>
                <Text style={styles.cardMeta}>{sanctionPeriodText(item)}</Text>
                <Text style={styles.cardBody}>{`사유: ${sanctionReasonLabel(item.reasonCode)}`}</Text>
                {item.publicReason ? <Text style={styles.reasonMessage}>{item.publicReason}</Text> : null}
              </View>
            );
          })}

          <View style={styles.card}>
            <Text style={styles.cardTitle}>이의제기</Text>
            <Text style={styles.cardBody}>{APPEAL_GUIDE}</Text>
            <Pressable
              accessibilityRole="button"
              onPress={() => void openSupportMail()}
              style={({ pressed }) => [styles.primaryButton, pressed && styles.pressed]}
            >
              <Text style={styles.primaryText}>문의하기로 이의제기</Text>
            </Pressable>
          </View>
        </ScrollView>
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
  headerButton: { width: 44, height: 44, borderRadius: 22, alignItems: 'center', justifyContent: 'center' },
  headerTitle: { color: TEXT_COLOR, fontSize: 19, fontWeight: '900', letterSpacing: -0.5 },
  pressed: { opacity: 0.7 },
  state: { flex: 1, alignItems: 'center', justifyContent: 'center', gap: 14, padding: 24 },
  stateTitle: { color: TEXT_COLOR, fontSize: 15, fontWeight: '800' },
  content: { paddingHorizontal: 20, paddingTop: 8, gap: 12 },
  lead: { color: MUTED_TEXT_COLOR, fontSize: 13, fontWeight: '600', lineHeight: 20 },
  card: {
    padding: 18,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 20,
    backgroundColor: SURFACE_COLOR,
    gap: 8,
  },
  activeCard: { borderColor: ERROR_COLOR, backgroundColor: ERROR_BACKGROUND_COLOR },
  activeTitle: { color: ERROR_COLOR, fontSize: 16, fontWeight: '900' },
  cardRow: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  cardTitle: { flexShrink: 1, color: TEXT_COLOR, fontSize: 16, fontWeight: '900' },
  cardBody: { color: TEXT_COLOR, fontSize: 14, fontWeight: '600', lineHeight: 21 },
  cardMeta: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '600', lineHeight: 18 },
  reasonMessage: {
    padding: 10,
    borderRadius: 12,
    backgroundColor: SOFT_BACKGROUND_COLOR,
    color: TEXT_COLOR,
    fontSize: 13,
    fontWeight: '600',
    lineHeight: 19,
  },
  statusPill: { marginLeft: 'auto', paddingHorizontal: 10, paddingVertical: 4, borderRadius: 12 },
  statusText: { fontSize: 12, fontWeight: '900' },
  primaryButton: {
    minHeight: 44,
    marginTop: 4,
    paddingHorizontal: 18,
    borderRadius: 22,
    backgroundColor: PRIMARY_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  primaryText: { color: SURFACE_COLOR, fontSize: 15, fontWeight: '900' },
  secondaryButton: {
    minHeight: 44,
    paddingHorizontal: 18,
    borderRadius: 22,
    backgroundColor: SOFT_GREEN_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  secondaryText: { color: PRIMARY_COLOR, fontSize: 15, fontWeight: '900' },
});
