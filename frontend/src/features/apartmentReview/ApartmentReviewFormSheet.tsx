import Ionicons from '@expo/vector-icons/Ionicons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { type Href, useRouter } from 'expo-router';
import { useCallback, useEffect, useRef, useState } from 'react';
import {
  ActivityIndicator,
  Keyboard,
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
import { GestureHandlerRootView } from 'react-native-gesture-handler';

import { appAlert } from '@/components/AppDialog';
import { KeyboardDoneBar } from '@/components/KeyboardDoneBar';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  ERROR_BACKGROUND_COLOR,
  ERROR_COLOR,
  LABEL_COLOR,
  MODAL_SCRIM_COLOR,
  MUTED_TEXT_COLOR,
  PLACEHOLDER_COLOR,
  PRIMARY_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import {
  APARTMENT_REVIEW_CONTENT_MAX_LENGTH,
  APARTMENT_REVIEW_EXPERIENCE_OPTIONS,
  EMPTY_APARTMENT_REVIEW_FORM,
  apartmentReviewErrorMessage,
  buildApartmentReviewRequest,
  canSubmitApartmentReview,
  formFromMyReview,
  formatReviewRating,
  isApartmentReviewFormEmpty,
  type ApartmentReviewForm,
  type MyApartmentReview,
} from '@/features/apartmentReview/apartmentReview';
import {
  ApartmentReviewApiError,
  apartmentReviewQueryKeys,
  getMyApartmentReview,
  upsertMyApartmentReview,
} from '@/features/apartmentReview/api/apartmentReviewApi';
import {
  loadApartmentReviewDraft,
  saveApartmentReviewDraft,
} from '@/features/apartmentReview/apartmentReviewDraftStorage';
import { ReviewStarInput } from '@/features/apartmentReview/ReviewStars';
import { useMyProfile } from '@/features/member/api/useMyProfile';
import { AuthSessionChangedError, AuthSessionExpiredError } from '@/lib/authenticatedFetch';
import { isCoreTrack } from '@/lib/releaseTrack';

/** 입력이 멈춘 뒤 이만큼 지나면 임시 입력을 기기에 쓴다. */
const DRAFT_SAVE_DELAY_MS = 600;
const REVIEW_KEYBOARD_DONE_ID = 'apartment-review-keyboard-done';

interface ApartmentReviewFormSheetProps {
  visible: boolean;
  apartmentId: number;
  apartmentName: string | null;
  /** 임장을 마친 직후 띄운 경우. 안내 문구만 달라진다. */
  afterFieldVisit?: boolean;
  onClose: () => void;
  onSaved?: (review: MyApartmentReview) => void;
}

/**
 * 아파트 리뷰 작성·수정 시트(FE-037). 1인 1리뷰라 이미 쓴 리뷰가 있으면 수정으로 연다(PM-025 #5).
 * 별점은 처음에 선택되지 않은 상태로 시작하고, 경험 유형과 함께 필수다.
 * 쓰다 닫아도 기기에 임시 입력이 남아 다시 열면 이어 쓸 수 있다.
 */
export function ApartmentReviewFormSheet({
  visible,
  apartmentId,
  apartmentName,
  afterFieldVisit = false,
  onClose,
  onSaved,
}: ApartmentReviewFormSheetProps) {
  const insets = useSafeAreaInsets();
  const router = useRouter();
  const queryClient = useQueryClient();
  const profileQuery = useMyProfile();
  const memberKey =
    profileQuery.data?.memberId === undefined ? null : `member-${profileQuery.data.memberId}`;

  const [form, setForm] = useState<ApartmentReviewForm>(EMPTY_APARTMENT_REVIEW_FORM);
  const [initializedKey, setInitializedKey] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [restoredDraft, setRestoredDraft] = useState(false);
  const [trackingRating, setTrackingRating] = useState(false);
  const onRatingChange = useCallback((rating: number) => {
    setError(null);
    setForm(previous => previous.rating === rating ? previous : { ...previous, rating });
  }, []);
  const submittedRef = useRef(false);

  const myReviewQuery = useQuery({
    queryKey: apartmentReviewQueryKeys.mine(apartmentId),
    enabled: visible,
    queryFn: () => getMyApartmentReview(apartmentId),
  });
  const myReview = myReviewQuery.data ?? null;
  const isHidden = myReview?.status === 'HIDDEN';

  // 시트를 열 때 한 번만 폼을 채운다: 기기 임시 입력 > 내 리뷰 > 빈 폼.
  const openKey = visible && memberKey !== null ? `${memberKey}:${apartmentId}` : null;
  if (openKey !== null && initializedKey !== openKey && !myReviewQuery.isPending) {
    const draft = loadApartmentReviewDraft(memberKey as string, apartmentId);
    setForm(
      draft ?? (myReview === null ? EMPTY_APARTMENT_REVIEW_FORM : formFromMyReview(myReview)),
    );
    setRestoredDraft(draft !== null);
    setError(null);
    setInitializedKey(openKey);
  }
  if (!visible && initializedKey !== null) {
    setInitializedKey(null);
  }
  if (!visible && trackingRating) setTrackingRating(false);

  // 다시 열면 이전 제출 표시를 지운다.
  useEffect(() => {
    if (visible) submittedRef.current = false;
  }, [visible]);

  // 입력이 바뀌면 잠시 뒤 임시 입력을 남긴다. 제출에 성공한 뒤에는 남기지 않는다.
  useEffect(() => {
    if (!visible || memberKey === null || initializedKey === null || isHidden) return;
    const timer = setTimeout(() => {
      if (submittedRef.current) return;
      const unchanged =
        myReview !== null && JSON.stringify(form) === JSON.stringify(formFromMyReview(myReview));
      saveApartmentReviewDraft(
        memberKey,
        apartmentId,
        unchanged || isApartmentReviewFormEmpty(form) ? null : form,
      );
    }, DRAFT_SAVE_DELAY_MS);
    return () => clearTimeout(timer);
  }, [apartmentId, form, initializedKey, isHidden, memberKey, myReview, visible]);

  const saveMutation = useMutation({
    mutationFn: () => upsertMyApartmentReview(apartmentId, buildApartmentReviewRequest(form)),
    onSuccess: (saved) => {
      submittedRef.current = true;
      if (memberKey !== null) saveApartmentReviewDraft(memberKey, apartmentId, null);
      queryClient.setQueryData(apartmentReviewQueryKeys.mine(apartmentId), saved);
      void queryClient.invalidateQueries({ queryKey: apartmentReviewQueryKeys.all(apartmentId) });
      // 리뷰를 내면 서버가 같은 단지의 작성 대기를 완료한다.
      void queryClient.invalidateQueries({ queryKey: apartmentReviewQueryKeys.pendings });
      onSaved?.(saved);
      onClose();
      appAlert(
        myReview === null ? '리뷰를 남겼어요' : '리뷰를 고쳤어요',
        '다른 사람들이 단지를 고를 때 큰 도움이 돼요.',
      );
    },
    onError: (mutationError) => {
      if (
        mutationError instanceof AuthSessionExpiredError ||
        mutationError instanceof AuthSessionChangedError
      ) {
        return;
      }
      setError(
        apartmentReviewErrorMessage(
          mutationError instanceof ApartmentReviewApiError ? mutationError.code : undefined,
        ),
      );
    },
  });

  const pending = saveMutation.isPending;
  const loading = visible && (myReviewQuery.isPending || initializedKey === null);
  const canSubmit = canSubmitApartmentReview(form) && !pending && !isHidden && !loading;

  const close = () => {
    if (pending) return;
    // 닫는 순간에도 바로 남긴다(타이머를 기다리지 않음).
    if (memberKey !== null && !submittedRef.current && !isHidden) {
      const unchanged =
        myReview !== null && JSON.stringify(form) === JSON.stringify(formFromMyReview(myReview));
      saveApartmentReviewDraft(
        memberKey,
        apartmentId,
        unchanged || isApartmentReviewFormEmpty(form) ? null : form,
      );
    }
    onClose();
  };

  const update = (patch: Partial<ApartmentReviewForm>) => {
    setError(null);
    setForm((previous) => ({ ...previous, ...patch }));
  };

  const title = myReview === null ? '단지 리뷰 남기기' : '내 리뷰 고치기';
  const description = afterFieldVisit
    ? '방금 임장한 단지는 어땠나요? 지금 남기지 않아도 리포트는 그대로 볼 수 있어요.'
    : '이름·동호수 같은 개인정보는 공개되지 않아요. 한 단지에 리뷰는 하나만 남길 수 있어요.';

  return (
    <Modal
      animationType="fade"
      onRequestClose={close}
      statusBarTranslucent
      transparent
      visible={visible}
    >
      <GestureHandlerRootView style={styles.gestureRoot}>
      <KeyboardAvoidingView
        behavior={Platform.OS === 'ios' ? 'padding' : 'height'}
        style={styles.modalRoot}
      >
        {/* 키보드가 떠 있을 때 바깥을 누르면 쓰던 리뷰 창을 닫지 않고 키보드만 내립니다(iOS는 키보드를 내릴 다른 방법이 없음). */}
        <Pressable
          accessibilityLabel="리뷰 작성 닫기"
          onPress={() => (Keyboard.isVisible() ? Keyboard.dismiss() : close())}
          style={styles.scrim}
        />
        <View
          accessibilityViewIsModal
          style={[styles.sheet, { paddingBottom: Math.max(8, insets.bottom) }]}
        >
          <View style={styles.handle} />
          <View style={styles.heading}>
            <View style={styles.headingText}>
              {apartmentName ? (
                <Text numberOfLines={1} style={styles.eyebrow}>
                  {apartmentName}
                </Text>
              ) : null}
              <Text style={styles.title}>{title}</Text>
            </View>
            <Pressable
              accessibilityLabel="리뷰 작성 닫기"
              accessibilityRole="button"
              disabled={pending}
              onPress={close}
              style={styles.close}
            >
              <Ionicons color={DARK_GREEN_COLOR} name="close" size={22} />
            </Pressable>
          </View>

          {loading ? (
            <View style={styles.loading}>
              <ActivityIndicator color={PRIMARY_COLOR} />
            </View>
          ) : (
            <>
              <ScrollView
                scrollEnabled={!trackingRating}
                contentContainerStyle={styles.content}
                keyboardShouldPersistTaps="handled"
                style={styles.scroll}
              >
                <Text style={styles.description}>{description}</Text>
                {restoredDraft ? <Text style={styles.notice}>쓰던 내용을 불러왔어요.</Text> : null}
                {isHidden ? (
                  <Text style={[styles.notice, styles.noticeError]}>
                    운영 정책에 따라 숨겨진 리뷰라 수정할 수 없어요. 궁금한 점은 설정의 문의하기로
                    알려 주세요.
                  </Text>
                ) : null}

                <View style={styles.ratingHeader}>
                  <Text style={styles.ratingLabel}>별점</Text>
                  <Text style={styles.ratingValue}>
                    {form.rating === null ? '선택 전' : `${formatReviewRating(form.rating)}점`}
                  </Text>
                </View>
                <ReviewStarInput
                  disabled={pending || isHidden}
                  onChange={onRatingChange}
                  onTrackingChange={setTrackingRating}
                  rating={form.rating}
                />
                <Text style={styles.label}>어떤 경험인가요?</Text>
                <View style={styles.experienceRow}>
                  {APARTMENT_REVIEW_EXPERIENCE_OPTIONS.map((option) => {
                    const selected = form.experienceType === option.value;
                    return (
                      <Pressable
                        key={option.value}
                        accessibilityHint={option.description}
                        accessibilityRole="radio"
                        accessibilityState={{ checked: selected, disabled: pending || isHidden }}
                        disabled={pending || isHidden}
                        onPress={() => update({ experienceType: option.value })}
                        style={[styles.experience, selected && styles.experienceSelected]}
                      >
                        <Text
                          style={[styles.experienceTitle, selected && styles.experienceTitleOn]}
                        >
                          {option.label}
                        </Text>
                        <Text style={styles.experienceDescription}>{option.description}</Text>
                      </Pressable>
                    );
                  })}
                </View>
                <Text style={styles.hint}>
                  본인이 고르는 값이에요. 실제 거주·임장 인증 배지는 따로 표시돼요.
                </Text>
                {form.experienceType === 'RESIDENT' && !isCoreTrack ? (
                  <Pressable
                    accessibilityHint="리뷰 작성을 닫고 거주 인증 화면으로 가요. 쓰던 내용은 남아요."
                    accessibilityRole="link"
                    disabled={pending}
                    onPress={() => {
                      close();
                      router.push(
                        `/(app)/residence-verification?${new URLSearchParams({
                          apartmentId: String(apartmentId),
                          ...(apartmentName ? { apartmentName } : {}),
                        }).toString()}` as Href,
                      );
                    }}
                    style={styles.residenceLink}
                  >
                    <Ionicons color={DARK_GREEN_COLOR} name="shield-checkmark-outline" size={16} />
                    <Text style={styles.residenceLinkText}>
                      거주 인증 받기 (선택) · 인증 없이도 리뷰는 남길 수 있어요
                    </Text>
                  </Pressable>
                ) : null}

                <Text style={styles.label}>후기 (선택)</Text>
                <TextInput
                  accessibilityLabel="리뷰 내용(선택)"
                  editable={!pending && !isHidden}
                  inputAccessoryViewID={REVIEW_KEYBOARD_DONE_ID}
                  maxLength={APARTMENT_REVIEW_CONTENT_MAX_LENGTH}
                  multiline
                  onChangeText={(content) => update({ content })}
                  placeholder="교통·소음·주변 시설처럼 직접 보고 느낀 점을 적어 주세요."
                  placeholderTextColor={PLACEHOLDER_COLOR}
                  style={styles.input}
                  textAlignVertical="top"
                  value={form.content}
                />
                <KeyboardDoneBar nativeID={REVIEW_KEYBOARD_DONE_ID} />
                <Text style={styles.counter}>
                  {`${form.content.length}/${APARTMENT_REVIEW_CONTENT_MAX_LENGTH}`}
                </Text>

                {error ? (
                  <Text accessibilityLiveRegion="polite" style={styles.error}>
                    {error}
                  </Text>
                ) : null}
              </ScrollView>
              <Pressable
                accessibilityRole="button"
                accessibilityState={{ disabled: !canSubmit }}
                disabled={!canSubmit}
                onPress={() => {
                  setError(null);
                  saveMutation.mutate();
                }}
                style={[styles.submit, !canSubmit && styles.disabled]}
              >
                {pending ? (
                  <ActivityIndicator color={SURFACE_COLOR} />
                ) : (
                  <Text style={styles.submitText}>
                    {myReview === null ? '리뷰 남기기' : '수정하기'}
                  </Text>
                )}
              </Pressable>
              <Pressable
                accessibilityRole="button"
                disabled={pending}
                onPress={close}
                style={styles.later}
              >
                <Text style={styles.laterText}>나중에 쓸게요</Text>
              </Pressable>
            </>
          )}
        </View>
      </KeyboardAvoidingView>
      </GestureHandlerRootView>
    </Modal>
  );
}

const styles = StyleSheet.create({
  gestureRoot: { flex: 1 },
  modalRoot: { flex: 1, justifyContent: 'flex-end' },
  scrim: {
    position: 'absolute',
    top: 0,
    right: 0,
    bottom: 0,
    left: 0,
    backgroundColor: MODAL_SCRIM_COLOR,
  },
  sheet: {
    maxHeight: '90%',
    paddingHorizontal: 20,
    paddingTop: 10,
    borderTopLeftRadius: 28,
    borderTopRightRadius: 28,
    backgroundColor: SURFACE_COLOR,
  },
  handle: {
    width: 38,
    height: 4,
    borderRadius: 2,
    backgroundColor: BORDER_COLOR,
    alignSelf: 'center',
    marginBottom: 12,
  },
  heading: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  headingText: { flex: 1 },
  eyebrow: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '700', marginBottom: 2 },
  title: { color: DARK_GREEN_COLOR, fontSize: 20, fontWeight: '800', letterSpacing: -0.5 },
  close: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 22,
  },
  loading: { paddingVertical: 48, alignItems: 'center' },
  scroll: { flexShrink: 1 },
  content: { paddingBottom: 4 },
  description: { color: LABEL_COLOR, fontSize: 13, lineHeight: 21, marginTop: 2 },
  notice: {
    marginTop: 10,
    padding: 12,
    borderRadius: 12,
    backgroundColor: SOFT_GREEN_COLOR,
    color: DARK_GREEN_COLOR,
    fontSize: 13,
    lineHeight: 19,
  },
  noticeError: { backgroundColor: ERROR_BACKGROUND_COLOR, color: ERROR_COLOR },
  label: { color: TEXT_COLOR, fontSize: 15, fontWeight: '800', marginTop: 20 },
  ratingHeader: {
    marginTop: 20,
    flexDirection: 'row',
    alignItems: 'baseline',
    justifyContent: 'space-between',
    gap: 8,
  },
  ratingLabel: { color: TEXT_COLOR, fontSize: 15, fontWeight: '800' },
  ratingValue: {
    color: DARK_GREEN_COLOR,
    fontSize: 16,
    fontWeight: '700',
    fontVariant: ['tabular-nums'],
  },
  hint: { color: MUTED_TEXT_COLOR, fontSize: 12, lineHeight: 18, marginTop: 6 },
  residenceLink: {
    marginTop: 10,
    paddingHorizontal: 12,
    paddingVertical: 10,
    borderRadius: 14,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
  },
  residenceLinkText: { flex: 1, color: DARK_GREEN_COLOR, fontSize: 12, fontWeight: '700' },
  experienceRow: { flexDirection: 'row', gap: 8, marginTop: 10 },
  experience: {
    flex: 1,
    padding: 12,
    borderRadius: 15,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
  },
  experienceSelected: { borderColor: PRIMARY_COLOR, backgroundColor: SOFT_GREEN_COLOR },
  experienceTitle: { color: TEXT_COLOR, fontSize: 14, fontWeight: '800' },
  experienceTitleOn: { color: DARK_GREEN_COLOR },
  experienceDescription: { color: MUTED_TEXT_COLOR, fontSize: 12, lineHeight: 17, marginTop: 4 },
  input: {
    minHeight: 110,
    marginTop: 10,
    padding: 14,
    borderRadius: 15,
    borderColor: BORDER_COLOR,
    borderWidth: 1,
    color: TEXT_COLOR,
    fontSize: 14,
    lineHeight: 21,
  },
  counter: { alignSelf: 'flex-end', color: MUTED_TEXT_COLOR, fontSize: 12, marginTop: 6 },
  error: { color: ERROR_COLOR, fontSize: 13, lineHeight: 20, marginTop: 12 },
  submit: {
    backgroundColor: DARK_GREEN_COLOR,
    minHeight: 50,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 16,
    marginTop: 18,
  },
  disabled: { opacity: 0.42 },
  submitText: { color: SURFACE_COLOR, fontSize: 15, fontWeight: '700' },
  later: { minHeight: 44, alignItems: 'center', justifyContent: 'center', marginTop: 4 },
  laterText: { color: MUTED_TEXT_COLOR, fontSize: 14, fontWeight: '700' },
});
