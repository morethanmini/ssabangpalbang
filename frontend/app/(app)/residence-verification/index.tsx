import Ionicons from '@expo/vector-icons/Ionicons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { StatusBar } from 'expo-status-bar';
import { type Href, useLocalSearchParams, useRouter } from 'expo-router';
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

import { appAlert } from '@/components/AppDialog';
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
  cancelResidenceApplication,
  getIdentityVerificationCapabilities,
  getMyResidenceVerification,
  moveOutResidence,
  residenceVerificationQueryKeys,
  ResidenceVerificationApiError,
} from '@/features/residenceVerification/api/residenceVerificationApi';
import {
  availableActions,
  documentTypeLabel,
  formatResidenceDate,
  presentStatus,
  residenceErrorMessage,
  REVIEW_SCOPE_NOTES,
  type StatusPresentation,
} from '@/features/residenceVerification/residenceVerification';
import { AuthSessionChangedError, AuthSessionExpiredError } from '@/lib/authenticatedFetch';

function firstParam(value: string | string[] | undefined): string | undefined {
  return Array.isArray(value) ? value[0] : value;
}

const TONE_COLORS: Record<StatusPresentation['tone'], { text: string; background: string }> = {
  neutral: { text: DARK_GREEN_COLOR, background: SOFT_BACKGROUND_COLOR },
  progress: { text: PRIMARY_COLOR, background: SOFT_GREEN_COLOR },
  success: { text: PRIMARY_COLOR, background: SOFT_GREEN_COLOR },
  warning: { text: '#B7791F', background: '#FFF6E0' },
  danger: { text: ERROR_COLOR, background: ERROR_BACKGROUND_COLOR },
};

function isSessionTransition(error: unknown): boolean {
  return error instanceof AuthSessionExpiredError || error instanceof AuthSessionChangedError;
}

/**
 * 내 거주 인증(FE-038). 설정 → 계정, 또는 리뷰 작성에서 "거주 인증 받기"로 들어온다.
 * 지금 유효한 인증과 가장 최근 신청 상태, 보완·취소·이사·새 신청 경로를 보여 준다.
 * 거주 인증은 선택이라 여기서 무엇을 하든 일반 리뷰 작성은 막지 않는다.
 */
export default function ResidenceVerificationScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const queryClient = useQueryClient();
  const params = useLocalSearchParams<{
    apartmentId?: string | string[];
    apartmentName?: string | string[];
  }>();
  const apartmentIdParam = Number(firstParam(params.apartmentId));
  const apartmentId =
    Number.isSafeInteger(apartmentIdParam) && apartmentIdParam > 0 ? apartmentIdParam : null;
  const apartmentName = firstParam(params.apartmentName) ?? null;

  const mineQuery = useQuery({
    queryKey: residenceVerificationQueryKeys.mine,
    queryFn: getMyResidenceVerification,
  });
  const capabilitiesQuery = useQuery({
    queryKey: residenceVerificationQueryKeys.capabilities,
    queryFn: getIdentityVerificationCapabilities,
  });
  const available = capabilitiesQuery.data?.residencyVerificationEnabled === true;

  const onActionError = (title: string) => (error: unknown) => {
    if (isSessionTransition(error)) return;
    appAlert(
      title,
      residenceErrorMessage(
        error instanceof ResidenceVerificationApiError ? error.code : undefined,
      ),
    );
  };

  const cancelMutation = useMutation({
    mutationFn: cancelResidenceApplication,
    onSuccess: () =>
      queryClient.invalidateQueries({ queryKey: residenceVerificationQueryKeys.mine }),
    onError: onActionError('신청을 취소하지 못했어요'),
  });
  const moveOutMutation = useMutation({
    mutationFn: moveOutResidence,
    onSuccess: () =>
      queryClient.invalidateQueries({ queryKey: residenceVerificationQueryKeys.mine }),
    onError: onActionError('인증을 내리지 못했어요'),
  });
  const busy = cancelMutation.isPending || moveOutMutation.isPending;

  const goBack = () => {
    if (router.canGoBack()) {
      router.back();
      return;
    }
    router.replace('/(app)/settings');
  };

  const mine = mineQuery.data ?? null;
  const actions = mine ? availableActions(mine) : null;
  const latest = mine?.latest ?? null;
  const badge = mine?.badge ?? null;
  const presentation = latest ? presentStatus(latest) : null;

  const openApply = (mode: 'new' | 'resubmit') => {
    const query = new URLSearchParams({ mode });
    if (mode === 'new' && apartmentId !== null) {
      query.set('apartmentId', String(apartmentId));
      if (apartmentName) query.set('apartmentName', apartmentName);
    }
    router.push(`/(app)/residence-verification/apply?${query.toString()}` as Href);
  };

  const confirmCancel = () => {
    if (!latest) return;
    appAlert(
      '신청을 취소할까요?',
      '낸 증빙 사진과 본인확인 이름은 바로 지워져요. 나중에 다시 신청할 수 있어요.',
      [
        { text: '계속 진행', style: 'cancel' },
        {
          text: '신청 취소',
          style: 'destructive',
          onPress: () => cancelMutation.mutate(latest.applicationId),
        },
      ],
    );
  };

  const confirmMoveOut = () => {
    if (!badge) return;
    appAlert(
      '이사했나요?',
      `${badge.apartmentName ?? '이 단지'} 거주 인증을 내려요. 이미 쓴 리뷰의 "작성 당시 거주 인증" 표시는 남아요.`,
      [
        { text: '취소', style: 'cancel' },
        {
          text: '인증 내리기',
          style: 'destructive',
          onPress: () => moveOutMutation.mutate(badge.applicationId),
        },
      ],
    );
  };

  const applyTarget = apartmentName ?? (apartmentId === null ? null : '이 단지');

  return (
    <View style={styles.screen}>
      <StatusBar style="dark" />
      <View style={[styles.header, { paddingTop: insets.top + 10 }]}>
        <Pressable
          accessibilityLabel="뒤로 가기"
          accessibilityRole="button"
          onPress={goBack}
          style={({ pressed }) => [styles.headerButton, pressed && styles.pressed]}
        >
          <Ionicons color={TEXT_COLOR} name="chevron-back" size={25} />
        </Pressable>
        <Text style={styles.headerTitle}>거주 인증</Text>
        <View style={styles.headerButton} />
      </View>

      {mineQuery.isPending ? (
        <View style={styles.state}>
          <ActivityIndicator color={PRIMARY_COLOR} />
        </View>
      ) : mineQuery.isError ? (
        <View style={styles.state}>
          <Text style={styles.stateTitle}>거주 인증 상태를 불러오지 못했어요</Text>
          <Pressable
            accessibilityRole="button"
            onPress={() => void mineQuery.refetch()}
            style={({ pressed }) => [styles.secondaryButton, pressed && styles.pressed]}
          >
            <Text style={styles.secondaryText}>다시 시도</Text>
          </Pressable>
        </View>
      ) : (
        <ScrollView
          contentContainerStyle={[
            styles.content,
            { paddingBottom: Math.max(insets.bottom, 20) + 24 },
          ]}
          refreshControl={
            <RefreshControl
              onRefresh={() => {
                void mineQuery.refetch();
                void capabilitiesQuery.refetch();
              }}
              refreshing={mineQuery.isRefetching}
              tintColor={PRIMARY_COLOR}
            />
          }
        >
          <Text style={styles.lead}>
            선택 사항이에요. 인증하면 그 단지 리뷰에 &quot;거주 인증&quot; 표시가 붙고, 인증하지
            않아도 리뷰는 그대로 남길 수 있어요.
          </Text>

          {badge ? (
            <View style={[styles.card, styles.badgeCard]}>
              <View style={styles.cardRow}>
                <Ionicons color={PRIMARY_COLOR} name="shield-checkmark" size={22} />
                <Text style={styles.cardTitle}>{badge.apartmentName ?? '거주 인증'} 인증됨</Text>
              </View>
              <Text style={styles.cardBody}>
                {formatResidenceDate(badge.validUntil)}까지 유효해요.
              </Text>
              <Pressable
                accessibilityRole="button"
                disabled={busy}
                onPress={confirmMoveOut}
                style={({ pressed }) => [styles.textButton, pressed && styles.pressed]}
              >
                <Text style={styles.textButtonLabel}>이사했어요</Text>
              </Pressable>
            </View>
          ) : null}

          {latest && presentation && !(badge && latest.status === 'APPROVED') ? (
            <View style={styles.card}>
              <View style={styles.cardRow}>
                <Text style={styles.cardTitle} numberOfLines={1}>
                  {latest.apartmentName ?? '최근 신청'}
                </Text>
                <View
                  style={[
                    styles.statusPill,
                    { backgroundColor: TONE_COLORS[presentation.tone].background },
                  ]}
                >
                  <Text style={[styles.statusText, { color: TONE_COLORS[presentation.tone].text }]}>
                    {presentation.label}
                  </Text>
                </View>
              </View>
              <Text style={styles.cardBody}>{presentation.message}</Text>
              {latest.reasonMessage ? (
                <Text style={styles.reasonMessage}>심사자 메모: {latest.reasonMessage}</Text>
              ) : null}
              <Text style={styles.cardMeta}>
                {documentTypeLabel(latest.documentType)}
                {latest.round > 1 ? ` · ${latest.round}번째 제출` : ''}
                {latest.submittedAt ? ` · ${formatResidenceDate(latest.submittedAt)} 신청` : ''}
              </Text>
              <View style={styles.cardActions}>
                {actions?.canResubmit ? (
                  <Pressable
                    accessibilityRole="button"
                    disabled={busy || !available}
                    onPress={() => openApply('resubmit')}
                    style={({ pressed }) => [
                      styles.primaryButton,
                      (busy || !available) && styles.disabled,
                      pressed && styles.pressed,
                    ]}
                  >
                    <Text style={styles.primaryText}>보완 자료 내기</Text>
                  </Pressable>
                ) : null}
                {actions?.canCancel ? (
                  <Pressable
                    accessibilityRole="button"
                    disabled={busy}
                    onPress={confirmCancel}
                    style={({ pressed }) => [styles.secondaryButton, pressed && styles.pressed]}
                  >
                    {cancelMutation.isPending ? (
                      <ActivityIndicator color={PRIMARY_COLOR} size="small" />
                    ) : (
                      <Text style={styles.secondaryText}>신청 취소</Text>
                    )}
                  </Pressable>
                ) : null}
              </View>
            </View>
          ) : null}

          {!latest && !badge ? (
            <View style={styles.card}>
              <Text style={styles.cardTitle}>아직 신청한 적이 없어요</Text>
              <Text style={styles.cardBody}>
                본인확인 → 증빙 사진 → 심사 순서예요. 심사는 보통 며칠 걸리고, 결과는 알림으로 알려
                드려요.
              </Text>
            </View>
          ) : null}

          {actions?.canApply ? (
            <View style={styles.applyBlock}>
              {!available ? (
                <Text style={styles.notice}>
                  거주 인증은 아직 준비 중이에요. 열리면 여기서 바로 신청할 수 있어요.
                </Text>
              ) : applyTarget === null ? (
                <Text style={styles.notice}>
                  인증할 단지의 상세 화면 → 리뷰 쓰기에서 &quot;살아 봤어요&quot;를 고르면 신청할 수
                  있어요.
                </Text>
              ) : null}
              <Pressable
                accessibilityRole="button"
                accessibilityState={{ disabled: !available || applyTarget === null || busy }}
                disabled={!available || applyTarget === null || busy}
                onPress={() => openApply('new')}
                style={({ pressed }) => [
                  styles.primaryButton,
                  styles.applyButton,
                  (!available || applyTarget === null || busy) && styles.disabled,
                  pressed && styles.pressed,
                ]}
              >
                <Text style={styles.primaryText}>
                  {applyTarget ? `${applyTarget} 거주 인증 신청` : '거주 인증 신청'}
                </Text>
              </Pressable>
            </View>
          ) : null}

          <Text style={styles.sectionTitle}>무엇을 확인하나요?</Text>
          <View style={styles.notesCard}>
            {REVIEW_SCOPE_NOTES.map((note) => (
              <View key={note} style={styles.noteRow}>
                <Text style={styles.noteBullet}>•</Text>
                <Text style={styles.noteText}>{note}</Text>
              </View>
            ))}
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
  headerButton: {
    width: 44,
    height: 44,
    borderRadius: 22,
    alignItems: 'center',
    justifyContent: 'center',
  },
  headerTitle: { color: TEXT_COLOR, fontSize: 19, fontWeight: '900', letterSpacing: -0.5 },
  pressed: { opacity: 0.7 },
  disabled: { opacity: 0.45 },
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
  badgeCard: { borderColor: PRIMARY_COLOR },
  cardRow: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  cardTitle: { flexShrink: 1, color: TEXT_COLOR, fontSize: 16, fontWeight: '900' },
  cardBody: { color: TEXT_COLOR, fontSize: 14, fontWeight: '600', lineHeight: 21 },
  cardMeta: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '600' },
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
  cardActions: { flexDirection: 'row', gap: 10, marginTop: 4, flexWrap: 'wrap' },
  primaryButton: {
    minHeight: 44,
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
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SURFACE_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  secondaryText: { color: DARK_GREEN_COLOR, fontSize: 14, fontWeight: '800' },
  textButton: { alignSelf: 'flex-start', paddingVertical: 6 },
  textButtonLabel: {
    color: MUTED_TEXT_COLOR,
    fontSize: 13,
    fontWeight: '800',
    textDecorationLine: 'underline',
  },
  applyBlock: { gap: 8 },
  applyButton: { minHeight: 52 },
  notice: { color: MUTED_TEXT_COLOR, fontSize: 13, fontWeight: '600', lineHeight: 19 },
  sectionTitle: { marginTop: 8, color: TEXT_COLOR, fontSize: 15, fontWeight: '900' },
  notesCard: {
    padding: 16,
    borderRadius: 18,
    backgroundColor: SOFT_BACKGROUND_COLOR,
    gap: 8,
  },
  noteRow: { flexDirection: 'row', gap: 6 },
  noteBullet: { color: MUTED_TEXT_COLOR, fontSize: 13, lineHeight: 19 },
  noteText: { flex: 1, color: TEXT_COLOR, fontSize: 13, fontWeight: '600', lineHeight: 19 },
});
