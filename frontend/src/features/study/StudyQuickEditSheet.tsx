import Ionicons from '@expo/vector-icons/Ionicons';
import { useState } from 'react';
import {
  ActivityIndicator,
  KeyboardAvoidingView,
  Modal,
  Platform,
  Pressable,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import {
  BORDER_COLOR,
  ERROR_COLOR,
  LABEL_COLOR,
  MODAL_SCRIM_COLOR,
  MUTED_TEXT_COLOR,
  PLACEHOLDER_COLOR,
  PRIMARY_COLOR,
  SOFT_BACKGROUND_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';

import type { UpdateStudyDetailsInput } from './api/types';
import { useStudyDetail } from './useStudyDetail';
import { useUpdateStudyDetails } from './useStudyManagement';

// 서버 검증(StudyUpdateRequest·StudyService.validateCapacity)과 같은 범위입니다.
const STUDY_TITLE_MAX_LENGTH = 200;
const MIN_CAPACITY = 1;
const MAX_CAPACITY = 20;

export interface StudyQuickEditTarget {
  studyId: number;
  title: string;
  apartmentName: string;
}

/**
 * 마이 탭 스터디 목록에서 길게 눌러 여는 스터디명·정원 수정 시트입니다(스터디장 전용).
 * 목록 응답에는 정원과 현재 인원이 없어서, 열릴 때 스터디 상세를 한 번 조회해 채웁니다.
 */
export function StudyQuickEditSheet({
  onClose,
  study,
}: {
  onClose: () => void;
  study: StudyQuickEditTarget;
}) {
  const insets = useSafeAreaInsets();
  const detailQuery = useStudyDetail(study.studyId);
  const updateMutation = useUpdateStudyDetails(study.studyId);
  const detail = detailQuery.data;

  const [titleDraft, setTitleDraft] = useState(study.title);
  // 상세가 도착하기 전에는 null. 사용자가 −/+를 누르기 전까지는 서버 정원을 그대로 보여 줍니다.
  const [capacityDraft, setCapacityDraft] = useState<number | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const capacity = capacityDraft ?? detail?.capacity ?? null;
  // 이미 참여한 인원(스터디장 포함)보다 적게는 줄일 수 없습니다.
  const minCapacity = Math.max(MIN_CAPACITY, detail?.currentMemberCount ?? MIN_CAPACITY);
  const trimmedTitle = titleDraft.trim();
  const isTitleValid = trimmedTitle.length > 0 && trimmedTitle.length <= STUDY_TITLE_MAX_LENGTH;
  const titleChanged = trimmedTitle !== (detail?.title ?? study.title).trim();
  const capacityChanged = detail !== undefined && capacity !== null && capacity !== detail.capacity;
  const isPending = updateMutation.isPending;
  const canSubmit = isTitleValid && (titleChanged || capacityChanged) && !isPending;

  const close = () => {
    if (!isPending) onClose();
  };

  const changeCapacity = (delta: number) => {
    if (capacity === null) return;
    setErrorMessage(null);
    setCapacityDraft(Math.min(MAX_CAPACITY, Math.max(minCapacity, capacity + delta)));
  };

  const submit = () => {
    if (!canSubmit) return;
    const input: UpdateStudyDetailsInput = {};
    if (titleChanged) input.title = trimmedTitle;
    if (capacityChanged && capacity !== null) input.capacity = capacity;

    setErrorMessage(null);
    updateMutation.mutate(input, {
      onSuccess: onClose,
      onError: (error) => {
        setErrorMessage(error instanceof Error ? error.message : '스터디를 수정하지 못했습니다.');
      },
    });
  };

  return (
    <Modal animationType="slide" onRequestClose={close} statusBarTranslucent transparent visible>
      <KeyboardAvoidingView
        behavior={Platform.OS === 'ios' ? 'padding' : 'height'}
        style={styles.root}
      >
        <Pressable accessibilityLabel="스터디 수정 닫기" onPress={close} style={styles.scrim} />
        <View style={[styles.sheet, { paddingBottom: 20 + insets.bottom }]}>
          <View style={styles.handle} />
          <View style={styles.header}>
            <View style={styles.headerCopy}>
              <Text style={styles.eyebrow}>스터디 수정</Text>
              <Text numberOfLines={1} style={styles.apartment}>
                {study.apartmentName}
              </Text>
            </View>
            <Pressable
              accessibilityLabel="스터디 수정 닫기"
              accessibilityRole="button"
              disabled={isPending}
              onPress={close}
              style={({ pressed }) => [styles.closeButton, pressed && styles.pressed]}
            >
              <Ionicons color={TEXT_COLOR} name="close" size={22} />
            </Pressable>
          </View>

          <View style={styles.body}>
            <View style={styles.labelRow}>
              <Text style={styles.label}>스터디명</Text>
              <Text style={styles.counter}>
                {titleDraft.length}/{STUDY_TITLE_MAX_LENGTH}
              </Text>
            </View>
            <TextInput
              accessibilityLabel="스터디명"
              editable={!isPending}
              maxLength={STUDY_TITLE_MAX_LENGTH}
              onChangeText={(text) => {
                setErrorMessage(null);
                setTitleDraft(text);
              }}
              placeholder="스터디명을 입력해 주세요"
              placeholderTextColor={PLACEHOLDER_COLOR}
              style={styles.input}
              value={titleDraft}
            />
            {!isTitleValid ? <Text style={styles.errorText}>스터디명을 입력해 주세요.</Text> : null}

            <View style={[styles.labelRow, styles.capacityLabelRow]}>
              <Text style={styles.label}>정원</Text>
              <Text style={styles.counter}>(최대 {MAX_CAPACITY}명)</Text>
            </View>
            {detail === undefined ? (
              <View style={styles.capacityState}>
                {detailQuery.isError ? (
                  <Pressable
                    accessibilityRole="button"
                    onPress={() => void detailQuery.refetch()}
                    style={({ pressed }) => pressed && styles.pressed}
                  >
                    <Text style={styles.retryText}>정원을 불러오지 못했어요. 다시 시도</Text>
                  </Pressable>
                ) : (
                  <ActivityIndicator color={PRIMARY_COLOR} />
                )}
              </View>
            ) : (
              <>
                <View style={styles.capacityRow}>
                  <Pressable
                    accessibilityLabel="정원 줄이기"
                    accessibilityRole="button"
                    accessibilityState={{ disabled: capacity === null || capacity <= minCapacity }}
                    disabled={isPending || capacity === null || capacity <= minCapacity}
                    onPress={() => changeCapacity(-1)}
                    style={({ pressed }) => [
                      styles.capacityButton,
                      (capacity === null || capacity <= minCapacity) && styles.disabled,
                      pressed && styles.pressed,
                    ]}
                  >
                    <Ionicons color={TEXT_COLOR} name="remove" size={20} />
                  </Pressable>
                  <View style={styles.capacityValue}>
                    <Text style={styles.capacityNumber}>{capacity}</Text>
                    <Text style={styles.capacityUnit}>명</Text>
                  </View>
                  <Pressable
                    accessibilityLabel="정원 늘리기"
                    accessibilityRole="button"
                    accessibilityState={{ disabled: capacity === null || capacity >= MAX_CAPACITY }}
                    disabled={isPending || capacity === null || capacity >= MAX_CAPACITY}
                    onPress={() => changeCapacity(1)}
                    style={({ pressed }) => [
                      styles.capacityButton,
                      (capacity === null || capacity >= MAX_CAPACITY) && styles.disabled,
                      pressed && styles.pressed,
                    ]}
                  >
                    <Ionicons color={TEXT_COLOR} name="add" size={20} />
                  </Pressable>
                </View>
                <Text style={styles.helperText}>
                  지금 {detail.currentMemberCount}명이 참여 중이라 {minCapacity}명보다 적게 줄일 수 없어요.
                </Text>
              </>
            )}

            {errorMessage ? <Text style={styles.errorText}>{errorMessage}</Text> : null}
          </View>

          <Pressable
            accessibilityLabel="스터디 수정 저장"
            accessibilityRole="button"
            accessibilityState={{ disabled: !canSubmit }}
            disabled={!canSubmit}
            onPress={submit}
            style={({ pressed }) => [
              styles.submitButton,
              !canSubmit && styles.disabled,
              pressed && styles.pressed,
            ]}
          >
            {isPending ? (
              <ActivityIndicator color={SURFACE_COLOR} />
            ) : (
              <Text style={styles.submitText}>저장</Text>
            )}
          </Pressable>
        </View>
      </KeyboardAvoidingView>
    </Modal>
  );
}

const styles = StyleSheet.create({
  root: {
    flex: 1,
    justifyContent: 'flex-end',
  },
  scrim: {
    position: 'absolute',
    top: 0,
    right: 0,
    bottom: 0,
    left: 0,
    backgroundColor: MODAL_SCRIM_COLOR,
  },
  sheet: {
    paddingTop: 9,
    borderTopLeftRadius: 30,
    borderTopRightRadius: 30,
    backgroundColor: SURFACE_COLOR,
    overflow: 'hidden',
  },
  handle: {
    width: 42,
    height: 4,
    alignSelf: 'center',
    borderRadius: 2,
    backgroundColor: BORDER_COLOR,
  },
  header: {
    paddingHorizontal: 20,
    paddingTop: 17,
    paddingBottom: 13,
    borderBottomWidth: 1,
    borderBottomColor: BORDER_COLOR,
    flexDirection: 'row',
    alignItems: 'center',
  },
  headerCopy: {
    flex: 1,
  },
  eyebrow: {
    color: TEXT_COLOR,
    fontSize: 19,
    fontWeight: '900',
    letterSpacing: -0.5,
  },
  apartment: {
    marginTop: 4,
    color: MUTED_TEXT_COLOR,
    fontSize: 12,
    fontWeight: '600',
  },
  closeButton: {
    width: 40,
    height: 40,
    marginLeft: 12,
    borderRadius: 20,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: SOFT_BACKGROUND_COLOR,
  },
  body: {
    paddingHorizontal: 20,
    paddingTop: 18,
    paddingBottom: 20,
  },
  labelRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  capacityLabelRow: {
    marginTop: 22,
  },
  label: {
    color: LABEL_COLOR,
    fontSize: 14,
    fontWeight: '700',
  },
  counter: {
    color: MUTED_TEXT_COLOR,
    fontSize: 12,
    fontWeight: '600',
  },
  input: {
    minHeight: 50,
    marginTop: 10,
    paddingHorizontal: 14,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 16,
    backgroundColor: SURFACE_COLOR,
    color: TEXT_COLOR,
    fontSize: 15,
    fontWeight: '600',
  },
  capacityState: {
    minHeight: 64,
    alignItems: 'center',
    justifyContent: 'center',
  },
  retryText: {
    color: PRIMARY_COLOR,
    fontSize: 13,
    fontWeight: '700',
  },
  capacityRow: {
    marginTop: 12,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 20,
  },
  capacityButton: {
    width: 48,
    height: 48,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 24,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SOFT_BACKGROUND_COLOR,
  },
  capacityValue: {
    minWidth: 72,
    flexDirection: 'row',
    alignItems: 'baseline',
    justifyContent: 'center',
    gap: 3,
  },
  capacityNumber: {
    color: TEXT_COLOR,
    fontSize: 28,
    fontWeight: '800',
  },
  capacityUnit: {
    color: LABEL_COLOR,
    fontSize: 14,
    fontWeight: '600',
  },
  helperText: {
    marginTop: 10,
    color: MUTED_TEXT_COLOR,
    fontSize: 12,
    fontWeight: '600',
    textAlign: 'center',
  },
  errorText: {
    marginTop: 10,
    color: ERROR_COLOR,
    fontSize: 12,
    fontWeight: '600',
  },
  submitButton: {
    minHeight: 54,
    marginHorizontal: 20,
    borderRadius: 18,
    backgroundColor: PRIMARY_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  submitText: {
    color: SURFACE_COLOR,
    fontSize: 16,
    fontWeight: '800',
  },
  disabled: {
    opacity: 0.4,
  },
  pressed: {
    opacity: 0.7,
  },
});
