import Ionicons from '@expo/vector-icons/Ionicons';
import { randomUUID } from 'expo-crypto';
import { useEffect, useRef, useState } from 'react';
import {
  ActivityIndicator,
  Alert,
  AppState,
  KeyboardAvoidingView,
  Modal,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { TAB_LABEL_FONT_BOLD, TAB_LABEL_FONT_SEMIBOLD } from '@/components/TabIcon';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  LABEL_COLOR,
  MODAL_SCRIM_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import type { PresaleFeedTransport } from './presaleFeed';
import {
  createPresaleInquirySession,
  createListingInquirySession,
  createPartnerInquirySession,
  type AppInquiryKind,
  type InquirySnapshot,
  type PresaleInquirySession,
} from './presaleInquiry';
import { PartnerInquiryFields } from './PartnerInquiryFields';

export function PresaleInquirySheet({
  campaignId,
  sessionVersion,
  siteName,
  transport,
  isCurrent,
  onClose,
  campaignUnavailable = false,
  kind = 'PRESALE',
  initialDistrict,
  onViewRequests,
}: {
  campaignId: number;
  sessionVersion: number;
  siteName: string;
  transport: PresaleFeedTransport;
  isCurrent: () => boolean;
  onClose: () => void;
  campaignUnavailable?: boolean;
  kind?: AppInquiryKind;
  initialDistrict?: string;
  onViewRequests?: () => void;
}) {
  const insets = useSafeAreaInsets();
  const session = useRef<PresaleInquirySession | null>(null);
  const invalidated = useRef(false);
  const campaignState = useRef(campaignUnavailable);
  useEffect(() => {
    campaignState.current = campaignUnavailable;
  }, [campaignUnavailable]);
  const [state, setState] = useState<InquirySnapshot & { campaignInvalidated?: boolean }>({
    phase: 'LOADING',
    terms: null,
    displayName: '',
    phone: '',
    agreed: false,
    contactConfirmed: false,
    message: null,
    result: null,
    desiredDistrict: '',
    desiredDate: '',
    housingAreaSqm: '',
    requestNote: '',
    fieldErrors: {},
  });
  useEffect(() => {
    // Create inside the effect so StrictMode replay never reuses a disposed session.
    const common = {
      sessionVersion,
      transport,
      isCurrent,
      id: randomUUID,
    };
    const current =
      kind === 'BROKER_LISTING'
        ? createListingInquirySession({ ...common, listingId: campaignId })
        : kind === 'MOVING' || kind === 'INTERIOR'
          ? createPartnerInquirySession({ ...common, profileId: campaignId, kind, initialDistrict })
          : createPresaleInquirySession({ ...common, campaignId });
    session.current = current;
    const unsubscribe = current.subscribe(() => setState(current.getSnapshot()));
    if (!campaignState.current && !invalidated.current) void current.load();
    const activity = AppState.addEventListener('change', (next) => {
      if (next !== 'active') {
        current.dispose();
        onClose();
      }
    });
    return () => {
      unsubscribe();
      current.dispose();
      activity.remove();
      session.current = null;
    };
  }, [campaignId, kind, initialDistrict, sessionVersion, transport, isCurrent, onClose]);
  useEffect(() => {
    if (!campaignUnavailable || invalidated.current) return;
    invalidated.current = true;
    const current = session.current;
    if (!current || current.getSnapshot().phase === 'RECEIVED') return;
    const unknown = ['SUBMITTING', 'UNCERTAIN'].includes(current.getSnapshot().phase);
    current.dispose();
    setState({
      ...current.getSnapshot(),
      phase: 'UNAVAILABLE',
      campaignInvalidated: true,
      message: unknown
        ? '광고 안내가 종료되어 신청 정보를 지웠어요. 이미 접수되었을 수 있으니 기존 신청을 확인한 뒤 다시 신청해 주세요.'
        : '현재 상담 신청을 받을 수 없는 광고예요. 입력 정보를 지웠어요.',
    });
  }, [campaignUnavailable]);
  const close = () => {
    if (['SUBMITTING', 'UNCERTAIN'].includes(state.phase)) {
      Alert.alert(
        '접수 결과를 먼저 확인해 주세요',
        '신청이 이미 접수되었을 수 있어요. 닫으면 입력 정보가 지워지며, 다시 신청하면 중복 접수될 수 있어요.',
        [
          { text: '계속 확인', style: 'cancel' },
          {
            text: '닫기',
            onPress: () => {
              session.current?.dispose();
              onClose();
            },
          },
        ],
      );
    } else {
      session.current?.dispose();
      onClose();
    }
  };
  const editable = state.phase === 'EDITING';
  const form = state.terms !== null;
  const busy = state.phase === 'SUBMITTING';
  const ready =
    editable &&
    state.agreed &&
    state.contactConfirmed &&
    !!state.displayName.trim() &&
    !!state.phone.trim();
  return (
    <Modal visible transparent animationType="none" onRequestClose={close}>
      <KeyboardAvoidingView
        style={styles.scrim}
        behavior={Platform.OS === 'ios' ? 'padding' : 'height'}
      >
        <View
          accessibilityViewIsModal
          style={[
            styles.sheet,
            { paddingBottom: Math.max(20, insets.bottom + 12), maxHeight: '92%' },
          ]}
        >
          <View style={styles.header}>
            <View style={styles.heading}>
              <Text accessibilityRole="header" style={styles.title}>
                {
                  {
                    BROKER_LISTING: '매물 상담 신청',
                    PRESALE: '분양 상담 신청',
                    MOVING: '이사 상담 신청',
                    INTERIOR: '인테리어 상담 신청',
                  }[kind]
                }
              </Text>
              <Text numberOfLines={2} style={styles.subtitle}>
                {siteName}
              </Text>
            </View>
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="상담 신청 닫기"
              onPress={close}
              style={({ pressed }) => [styles.close, pressed && styles.pressed]}
            >
              <Ionicons name="close" size={24} color={DARK_GREEN_COLOR} />
            </Pressable>
          </View>
          <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={styles.content}>
            {state.phase === 'LOADING' ? (
              <View style={styles.status}>
                <ActivityIndicator color={DARK_GREEN_COLOR} />
                <Text style={styles.body}>상담 안내를 확인하고 있어요.</Text>
              </View>
            ) : null}
            {state.phase === 'RECEIVED' && state.result ? (
              <View style={styles.status}>
                <View style={styles.successIcon}>
                  <Ionicons name="checkmark" size={28} color={DARK_GREEN_COLOR} />
                </View>
                <Text accessibilityRole="header" style={styles.title}>
                  상담 신청을 접수했어요
                </Text>
                <Text style={styles.body}>
                  {state.result.deliveryStatus === 'DELIVERED'
                    ? '업체에 전달된 신청이에요. 상담 완료를 의미하지는 않아요.'
                    : '아직 업체에 전달되지 않았어요. 접수와 상담 진행은 별도예요.'}
                </Text>
                {state.result.lifecycle !== 'ACTIVE' ? (
                  <Text style={styles.body}>
                    신청 상태:{' '}
                    {{ CANCELLED: '취소', WITHDRAWN: '철회', COMPLETED: '완료', EXPIRED: '만료' }[
                      state.result.lifecycle
                    ] ?? state.result.lifecycle}
                  </Text>
                ) : null}
              </View>
            ) : null}
            {form ? (
              <>
                <View style={styles.recipient}>
                  <Text style={styles.label}>상담을 받을 업체</Text>
                  <Text style={styles.recipientName}>{state.terms!.recipientName}</Text>
                  <Text style={styles.body}>{state.terms!.purpose}</Text>
                </View>
                <View style={styles.field}>
                  <Text style={styles.label}>이름</Text>
                  <TextInput
                    accessibilityLabel="상담에 사용할 이름"
                    value={state.displayName}
                    onChangeText={(displayName) => session.current?.update({ displayName })}
                    editable={editable}
                    maxLength={40}
                    autoCorrect={false}
                    autoComplete="off"
                    placeholder="상담에 사용할 이름"
                    placeholderTextColor={LABEL_COLOR}
                    style={styles.input}
                  />
                </View>
                <View style={styles.field}>
                  <Text style={styles.label}>휴대전화 번호</Text>
                  <TextInput
                    accessibilityLabel="휴대전화 번호"
                    value={state.phone}
                    onChangeText={(phone) => session.current?.update({ phone })}
                    editable={editable}
                    keyboardType="phone-pad"
                    maxLength={20}
                    autoComplete="off"
                    importantForAutofill="no"
                    placeholder="010-0000-0000"
                    placeholderTextColor={LABEL_COLOR}
                    style={styles.input}
                  />
                </View>
                {kind === 'MOVING' || kind === 'INTERIOR' ? (
                  <PartnerInquiryFields
                    value={state}
                    errors={state.fieldErrors}
                    allowedDistrictCodes={state.terms!.allowedDistrictCodes ?? []}
                    editable={editable}
                    onChange={(patch) => session.current?.update(patch)}
                  />
                ) : null}
                <View style={styles.terms}>
                  <Text style={styles.label}>정보 제공 안내</Text>
                  <Text style={styles.body}>{state.terms!.notice}</Text>
                  <Text style={styles.detail}>제공 항목 · {state.terms!.fields.join(', ')}</Text>
                  <Text style={styles.detail}>
                    미처리 신청은 최대 {state.terms!.unprocessedMaxDays}일 보관 · 동의 증빙{' '}
                    {state.terms!.evidenceRetentionDays}일 보관
                  </Text>
                </View>
                <Check
                  label="연락처 확인"
                  text="제가 연락받을 수 있는 번호를 확인했어요"
                  checked={state.contactConfirmed}
                  disabled={!editable}
                  onPress={() =>
                    session.current?.update({ contactConfirmed: !state.contactConfirmed })
                  }
                />
                <Check
                  label="개인정보 제3자 제공 동의"
                  text="위 내용을 확인하고 개인정보 제공에 동의해요"
                  checked={state.agreed}
                  disabled={!editable}
                  onPress={() => session.current?.update({ agreed: !state.agreed })}
                />
                <Text style={styles.detail}>
                  {kind === 'BROKER_LISTING'
                    ? '동의하지 않으면 상담을 신청할 수 없어요. 매물 정보는 동의 없이 볼 수 있어요.'
                    : kind === 'MOVING' || kind === 'INTERIOR'
                      ? '동의하지 않으면 상담을 신청할 수 없어요. 다른 앱 기능은 그대로 이용할 수 있어요.'
                      : '동의하지 않으면 상담을 신청할 수 없어요. 공식 분양 안내는 동의 없이 볼 수 있어요.'}
                </Text>
              </>
            ) : null}
            {state.message ? (
              <Text
                accessibilityRole="alert"
                accessibilityLiveRegion="polite"
                style={styles.feedback}
              >
                {state.message}
              </Text>
            ) : null}
            {['ERROR', 'UNAVAILABLE'].includes(state.phase) && !state.campaignInvalidated ? (
              <Pressable
                accessibilityRole="button"
                onPress={() => {
                  void session.current?.load();
                }}
                style={({ pressed }) => [styles.secondary, pressed && styles.pressed]}
              >
                <Text style={styles.secondaryText}>안내 다시 확인</Text>
              </Pressable>
            ) : null}
            {state.phase === 'UNCERTAIN' ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="접수 결과 확인"
                onPress={() => {
                  void session.current?.retry();
                }}
                style={({ pressed }) => [styles.button, pressed && styles.pressed]}
              >
                <Text style={styles.buttonText}>접수 결과 확인</Text>
              </Pressable>
            ) : form ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="상담 신청 접수"
                disabled={!ready}
                accessibilityState={{ disabled: !ready, busy }}
                onPress={() => {
                  void session.current?.submit();
                }}
                style={({ pressed }) => [
                  styles.button,
                  !ready && styles.disabled,
                  pressed && styles.pressed,
                ]}
              >
                {busy ? <ActivityIndicator color={SURFACE_COLOR} /> : null}
                <Text style={styles.buttonText}>{busy ? '접수 확인 중' : '상담 신청하기'}</Text>
              </Pressable>
            ) : null}
            {state.phase === 'RECEIVED' ? (
              onViewRequests ? (
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel="내 제휴 상담 요청 보기"
                  onPress={() => {
                    session.current?.dispose();
                    onViewRequests();
                  }}
                  style={({ pressed }) => [styles.button, pressed && styles.pressed]}
                >
                  <Text style={styles.buttonText}>내 상담 요청 보기</Text>
                </Pressable>
              ) : (
                <Pressable
                  accessibilityRole="button"
                  onPress={close}
                  style={({ pressed }) => [styles.button, pressed && styles.pressed]}
                >
                  <Text style={styles.buttonText}>확인</Text>
                </Pressable>
              )
            ) : null}
          </ScrollView>
        </View>
      </KeyboardAvoidingView>
    </Modal>
  );
}
function Check({
  label,
  text,
  checked,
  disabled,
  onPress,
}: {
  label: string;
  text: string;
  checked: boolean;
  disabled: boolean;
  onPress: () => void;
}) {
  return (
    <Pressable
      accessibilityRole="checkbox"
      accessibilityLabel={label}
      accessibilityState={{ checked, disabled }}
      disabled={disabled}
      onPress={onPress}
      style={({ pressed }) => [styles.checkRow, pressed && styles.pressed]}
    >
      <Ionicons
        name={checked ? 'checkbox' : 'square-outline'}
        size={24}
        color={DARK_GREEN_COLOR}
        accessible={false}
      />
      <Text style={styles.checkText}>{text}</Text>
    </Pressable>
  );
}
const styles = StyleSheet.create({
  scrim: { flex: 1, backgroundColor: MODAL_SCRIM_COLOR, justifyContent: 'flex-end' },
  sheet: {
    width: '100%',
    maxWidth: 560,
    alignSelf: 'center',
    backgroundColor: SURFACE_COLOR,
    borderTopLeftRadius: 28,
    borderTopRightRadius: 28,
    paddingTop: 12,
  },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingLeft: 24,
    paddingRight: 12,
    paddingVertical: 12,
    gap: 12,
  },
  heading: { flex: 1, gap: 6 },
  title: { fontSize: 21, lineHeight: 30, color: DARK_GREEN_COLOR, fontFamily: TAB_LABEL_FONT_BOLD },
  subtitle: { fontSize: 13, lineHeight: 21, color: LABEL_COLOR },
  close: {
    width: 48,
    height: 48,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 24,
  },
  content: { paddingHorizontal: 24, paddingTop: 8, paddingBottom: 8, gap: 16 },
  recipient: { backgroundColor: SOFT_GREEN_COLOR, borderRadius: 20, padding: 18, gap: 6 },
  recipientName: {
    fontSize: 17,
    lineHeight: 26,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_BOLD,
  },
  label: {
    fontSize: 14,
    lineHeight: 22,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_SEMIBOLD,
  },
  body: { fontSize: 14, lineHeight: 23, color: LABEL_COLOR },
  detail: { fontSize: 12, lineHeight: 20, color: LABEL_COLOR },
  field: { gap: 8 },
  input: {
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 16,
    minHeight: 52,
    paddingHorizontal: 16,
    paddingVertical: 12,
    fontSize: 16,
    lineHeight: 24,
    color: DARK_GREEN_COLOR,
  },
  terms: { borderWidth: 1, borderColor: BORDER_COLOR, borderRadius: 20, padding: 18, gap: 8 },
  checkRow: {
    flexDirection: 'row',
    minHeight: 48,
    alignItems: 'center',
    gap: 12,
    paddingVertical: 8,
  },
  checkText: { flex: 1, fontSize: 14, lineHeight: 23, color: DARK_GREEN_COLOR },
  button: {
    minHeight: 52,
    borderRadius: 18,
    backgroundColor: DARK_GREEN_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
    flexDirection: 'row',
    paddingHorizontal: 20,
    paddingVertical: 15,
    gap: 10,
  },
  buttonText: {
    fontSize: 15,
    lineHeight: 23,
    color: SURFACE_COLOR,
    fontFamily: TAB_LABEL_FONT_BOLD,
  },
  secondary: {
    minHeight: 50,
    borderRadius: 18,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
    padding: 14,
  },
  secondaryText: {
    fontSize: 14,
    lineHeight: 22,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_SEMIBOLD,
  },
  feedback: {
    fontSize: 14,
    lineHeight: 23,
    color: DARK_GREEN_COLOR,
    backgroundColor: SOFT_GREEN_COLOR,
    padding: 16,
    borderRadius: 16,
  },
  status: { paddingVertical: 24, gap: 16, alignItems: 'center' },
  successIcon: {
    width: 60,
    height: 60,
    borderRadius: 30,
    backgroundColor: SOFT_GREEN_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  disabled: { opacity: 0.42 },
  pressed: { opacity: 0.7 },
});
