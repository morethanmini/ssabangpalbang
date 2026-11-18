import { BottomSheetTextInput } from '@gorhom/bottom-sheet';
import Ionicons from '@expo/vector-icons/Ionicons';
import * as Crypto from 'expo-crypto';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';

import { appAlert } from '@/components/AppDialog';
import { GlossyFill } from '@/components/GlossyFill';
import { KeyboardDoneBar } from '@/components/KeyboardDoneBar';
import { TAB_LABEL_FONT_BOLD } from '@/components/TabIcon';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  ERROR_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import {
  applyVoiceDistribution,
  getVoiceDistribution,
  VoiceDistributionApiError,
} from '@/features/checklist/api/voiceDistribution';
import {
  assignItem,
  buildApplyPlan,
  canMergeWithNext,
  canSplit,
  draftsFromSuggestion,
  editText,
  formatOffset,
  mergeWithNext,
  split,
  type VoiceDraft,
} from '@/features/checklist/voiceDistributionModel';

export interface DistributionItemOption {
  checklistItemId: number;
  title: string;
}

interface VoiceDistributionReviewViewProps {
  studyId: number;
  recordId: number;
  items: DistributionItemOption[];
  onClose: () => void;
  /** 반영된 항목들의 기록 수 배지를 새로 고치도록 알립니다. */
  onApplied: (checklistItemIds: number[]) => void;
  onInputFocusChange: (isFocused: boolean) => void;
}

type LoadState =
  | { kind: 'loading' }
  | { kind: 'ready' }
  | { kind: 'error'; message: string; canRetry: boolean };

const SAVE_BUTTON_TEXT_COLOR = '#AEFBCF';
const VOICE_REVIEW_KEYBOARD_DONE_ID = 'voice-review-keyboard-done';
const newId = () => Crypto.randomUUID();

/**
 * 음성 메모를 항목별 글 메모로 나누는 검토 화면(FE-007).
 *
 * 제안(AI-008)은 참고일 뿐이고, 사용자가 항목을 고른 문장만 저장합니다. 항목을 고르지 않은
 * 문장은 미분류로 남아 기록이 되지 않습니다. 저장은 한 번에 하며, 같은 내용을 다시 보내도
 * 서버가 중복 없이 처리합니다.
 */
export function VoiceDistributionReviewView({
  studyId,
  recordId,
  items,
  onClose,
  onApplied,
  onInputFocusChange,
}: VoiceDistributionReviewViewProps) {
  const [loadState, setLoadState] = useState<LoadState>({ kind: 'loading' });
  const [drafts, setDrafts] = useState<VoiceDraft[]>([]);
  const [sourceVersion, setSourceVersion] = useState<string | null>(null);
  const [isApplying, setIsApplying] = useState(false);
  const [applyError, setApplyError] = useState<string | null>(null);
  const [expandedKey, setExpandedKey] = useState<string | null>(null);
  const requestRef = useRef(0);
  const applyingRef = useRef(false);

  const titleById = useMemo(
    () => new Map(items.map((item) => [item.checklistItemId, item.title])),
    [items],
  );

  const load = useCallback(
    async (showLoading: boolean, signal?: AbortSignal) => {
      const requestId = ++requestRef.current;
      if (showLoading) {
        setLoadState({ kind: 'loading' });
        setApplyError(null);
      }
      try {
        const suggestion = await getVoiceDistribution(studyId, recordId, signal);
        if (signal?.aborted || requestId !== requestRef.current) return;
        setDrafts(draftsFromSuggestion(suggestion.spans, newId));
        setSourceVersion(suggestion.sourceVersion);
        setLoadState({ kind: 'ready' });
      } catch (error) {
        if (signal?.aborted || requestId !== requestRef.current) return;
        setLoadState(loadErrorState(error));
      }
    },
    [recordId, studyId],
  );

  useEffect(() => {
    // 첫 화면 상태가 이미 loading이라 마운트 때는 동기로 다시 세팅하지 않습니다
    // (RecordComposerView와 같은 패턴, react-hooks/set-state-in-effect).
    const controller = new AbortController();
    void Promise.resolve().then(() => {
      if (!controller.signal.aborted) void load(false, controller.signal);
    });
    return () => controller.abort();
  }, [load]);

  const plan = useMemo(() => buildApplyPlan(drafts), [drafts]);
  const invalidKeys = useMemo(() => new Set(plan.invalidKeys), [plan.invalidKeys]);

  const handleApply = useCallback(async () => {
    if (applyingRef.current || sourceVersion === null || plan.entries.length === 0) return;
    if (plan.invalidKeys.length > 0) {
      setApplyError('비어 있거나 2000자를 넘는 문장이 있어요. 고친 뒤 다시 저장해 주세요.');
      return;
    }
    applyingRef.current = true;
    setIsApplying(true);
    setApplyError(null);
    try {
      const result = await applyVoiceDistribution(studyId, recordId, sourceVersion, plan.entries);
      onApplied([...new Set(result.records.map((record) => record.checklistItemId))]);
      appAlert(
        '항목별 메모로 저장했어요',
        `${savedSummary(result.createdCount, result.alreadyAppliedCount)}${
          plan.unassignedCount > 0 ? ` 미분류 ${plan.unassignedCount}개는 저장하지 않았어요.` : ''
        } 원래 음성 메모는 그대로 남아 있어요.`,
      );
      onClose();
    } catch (error) {
      if (error instanceof VoiceDistributionApiError
        && error.code === 'FIELD_RECORD_DISTRIBUTION_SOURCE_CHANGED') {
        setLoadState({
          kind: 'error',
          message: '그 사이 음성 메모 문장이 바뀌었어요. 제안을 다시 불러와 확인해 주세요.',
          canRetry: true,
        });
        return;
      }
      // 네트워크 오류 등은 같은 키로 다시 눌러도 중복 저장되지 않습니다.
      setApplyError(error instanceof Error ? error.message : '항목별 메모로 저장하지 못했습니다.');
    } finally {
      applyingRef.current = false;
      setIsApplying(false);
    }
  }, [onApplied, onClose, plan, recordId, sourceVersion, studyId]);

  return (
    <View style={styles.container}>
      <Pressable accessibilityRole="button" hitSlop={8} onPress={onClose} style={styles.backRow}>
        <Ionicons color={DARK_GREEN_COLOR} name="chevron-back" size={20} />
        <View style={styles.backTextColumn}>
          <Text style={styles.title}>음성 메모 항목별로 나누기</Text>
          <Text style={styles.subtitle}>
            항목을 고른 문장만 그 항목의 메모로 저장돼요. 원래 음성 메모는 그대로 남아요.
          </Text>
        </View>
      </Pressable>

      {loadState.kind === 'loading' ? (
        <View style={styles.centerBox}>
          <ActivityIndicator color={PRIMARY_COLOR} />
          <Text style={styles.mutedText}>문장을 항목별로 나누는 중…</Text>
        </View>
      ) : loadState.kind === 'error' ? (
        <View style={styles.centerBox}>
          <Text style={styles.mutedText}>{loadState.message}</Text>
          {loadState.canRetry && (
            <Pressable
              accessibilityRole="button"
              onPress={() => void load(true)}
              style={({ pressed }) => [styles.pillButton, pressed && styles.pressed]}
            >
              <Text style={styles.pillButtonText}>다시 불러오기</Text>
            </Pressable>
          )}
        </View>
      ) : drafts.length === 0 ? (
        <Text style={styles.mutedText}>나눌 문장이 없어요.</Text>
      ) : (
        <>
          {drafts.map((draft, index) => {
            const offset = formatOffset(draft.sources[0]?.startMs ?? null);
            const itemTitle = draft.checklistItemId === null
              ? null
              : titleById.get(draft.checklistItemId) ?? '알 수 없는 항목';
            const expanded = expandedKey === draft.key;
            const suggested = draft.suggestedItemIds.filter((id) => titleById.has(id));
            const options = expanded
              ? items.map((item) => item.checklistItemId)
              : suggested;
            return (
              <View
                key={draft.key}
                style={[styles.card, invalidKeys.has(draft.key) && styles.cardInvalid]}
              >
                <View style={styles.cardHeader}>
                  <Text style={styles.cardIndex}>
                    {index + 1}
                    {offset ? ` · ${offset}` : ''}
                  </Text>
                  <Text
                    style={[styles.statusBadge, itemTitle === null && styles.statusBadgeUnassigned]}
                    numberOfLines={1}
                  >
                    {itemTitle ?? '미분류 · 저장 안 함'}
                  </Text>
                </View>

                <BottomSheetTextInput
                  accessibilityLabel={`${index + 1}번째 문장`}
                  inputAccessoryViewID={VOICE_REVIEW_KEYBOARD_DONE_ID}
                  multiline
                  onBlur={() => onInputFocusChange(false)}
                  onChangeText={(text) => setDrafts((current) => editText(current, draft.key, text, newId))}
                  onFocus={() => onInputFocusChange(true)}
                  style={styles.textInput}
                  value={draft.text}
                />

                <ScrollView
                  contentContainerStyle={styles.chipRow}
                  horizontal
                  keyboardShouldPersistTaps="handled"
                  showsHorizontalScrollIndicator={false}
                >
                  {options.map((itemId) => (
                    <Chip
                      key={itemId}
                      label={titleById.get(itemId) ?? ''}
                      onPress={() =>
                        setDrafts((current) => assignItem(current, draft.key, itemId, newId))
                      }
                      selected={draft.checklistItemId === itemId}
                    />
                  ))}
                  <Chip
                    label={expanded ? '추천 항목만' : '다른 항목'}
                    onPress={() => setExpandedKey(expanded ? null : draft.key)}
                    selected={false}
                    subtle
                  />
                  <Chip
                    label="미분류"
                    onPress={() => setDrafts((current) => assignItem(current, draft.key, null, newId))}
                    selected={draft.checklistItemId === null}
                    subtle
                  />
                </ScrollView>

                <View style={styles.cardActions}>
                  {canMergeWithNext(drafts, draft.key) && (
                    <Pressable
                      accessibilityRole="button"
                      hitSlop={6}
                      onPress={() => setDrafts((current) => mergeWithNext(current, draft.key, newId))}
                    >
                      <Text style={styles.linkText}>다음 문장과 합치기</Text>
                    </Pressable>
                  )}
                  {canSplit(draft) && (
                    <Pressable
                      accessibilityRole="button"
                      hitSlop={6}
                      onPress={() => setDrafts((current) => split(current, draft.key, newId))}
                    >
                      <Text style={styles.linkText}>원래 문장으로 나누기</Text>
                    </Pressable>
                  )}
                </View>
              </View>
            );
          })}

          <KeyboardDoneBar nativeID={VOICE_REVIEW_KEYBOARD_DONE_ID} />
          {applyError && <Text style={styles.errorText}>{applyError}</Text>}

          <Pressable
            accessibilityRole="button"
            accessibilityState={{ disabled: plan.entries.length === 0 || isApplying }}
            disabled={plan.entries.length === 0 || isApplying}
            onPress={() => void handleApply()}
            style={({ pressed }) => [
              styles.saveButton,
              (plan.entries.length === 0 || isApplying) && styles.saveButtonDisabled,
              pressed && styles.pressed,
            ]}
          >
            <GlossyFill base="#223028" glossOpacity={0.24} light="#3B4D43" radius={14} />
            {isApplying ? (
              <ActivityIndicator color={SAVE_BUTTON_TEXT_COLOR} size="small" />
            ) : (
              <Text style={styles.saveButtonText}>
                {plan.entries.length > 0
                  ? `${plan.entries.length}개 항목별 메모로 저장`
                  : '저장할 문장의 항목을 골라 주세요'}
              </Text>
            )}
          </Pressable>
          {plan.unassignedCount > 0 && (
            <Text style={styles.mutedText}>미분류 {plan.unassignedCount}개는 저장하지 않아요.</Text>
          )}
        </>
      )}
    </View>
  );
}

function Chip({
  label,
  selected,
  subtle = false,
  onPress,
}: {
  label: string;
  selected: boolean;
  subtle?: boolean;
  onPress: () => void;
}) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ selected }}
      onPress={onPress}
      style={({ pressed }) => [
        styles.chip,
        subtle && styles.chipSubtle,
        selected && styles.chipSelected,
        pressed && styles.pressed,
      ]}
    >
      <Text numberOfLines={1} style={[styles.chipText, selected && styles.chipTextSelected]}>
        {label}
      </Text>
    </Pressable>
  );
}

function savedSummary(createdCount: number, alreadyAppliedCount: number): string {
  if (createdCount === 0) return '이미 저장된 문장이라 새로 만들지 않았어요.';
  if (alreadyAppliedCount === 0) return `${createdCount}개 문장을 저장했어요.`;
  return `${createdCount}개 문장을 저장했어요. ${alreadyAppliedCount}개는 이미 저장돼 있었어요.`;
}

function loadErrorState(error: unknown): LoadState {
  const code = error instanceof VoiceDistributionApiError ? error.code : 'UNKNOWN';
  if (code === 'FIELD_RECORD_DISTRIBUTION_NOT_READY') {
    return { kind: 'error', message: '음성 변환이 끝난 메모만 나눌 수 있어요.', canRetry: false };
  }
  if (code === 'FIELD_RECORD_DISTRIBUTION_UNAVAILABLE') {
    return {
      kind: 'error',
      message: '지금은 항목별 나누기를 사용할 수 없어요. 잠시 뒤 다시 시도해 주세요.',
      canRetry: true,
    };
  }
  return {
    kind: 'error',
    message: error instanceof Error ? error.message : '항목별 나누기 제안을 불러오지 못했습니다.',
    canRetry: true,
  };
}

const styles = StyleSheet.create({
  container: { gap: 12 },
  backRow: { flexDirection: 'row', alignItems: 'flex-start', gap: 8 },
  backTextColumn: { flex: 1, gap: 2 },
  title: { fontSize: 15, fontFamily: TAB_LABEL_FONT_BOLD, color: '#000000' },
  subtitle: { fontSize: 12, color: MUTED_TEXT_COLOR, lineHeight: 17 },
  centerBox: { alignItems: 'center', gap: 10, paddingVertical: 16 },
  mutedText: { fontSize: 12, color: MUTED_TEXT_COLOR, lineHeight: 17 },
  errorText: { fontSize: 12, color: ERROR_COLOR },
  card: {
    padding: 12,
    borderRadius: 12,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SURFACE_COLOR,
    gap: 8,
  },
  cardInvalid: { borderColor: ERROR_COLOR },
  cardHeader: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 },
  cardIndex: { fontSize: 11, color: MUTED_TEXT_COLOR },
  statusBadge: { flexShrink: 1, fontSize: 11, fontWeight: '700', color: PRIMARY_COLOR },
  statusBadgeUnassigned: { color: MUTED_TEXT_COLOR },
  textInput: {
    minHeight: 44,
    padding: 10,
    borderRadius: 10,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: '#FFFFFF',
    fontSize: 13,
    color: DARK_GREEN_COLOR,
    textAlignVertical: 'top',
  },
  chipRow: { gap: 6, paddingRight: 4 },
  chip: {
    maxWidth: 180,
    paddingHorizontal: 10,
    height: 30,
    borderRadius: 15,
    justifyContent: 'center',
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: '#E4FFF0',
  },
  chipSubtle: { backgroundColor: '#FFFFFF' },
  chipSelected: { backgroundColor: DARK_GREEN_COLOR, borderColor: DARK_GREEN_COLOR },
  chipText: { fontSize: 12, fontWeight: '700', color: DARK_GREEN_COLOR },
  chipTextSelected: { color: SAVE_BUTTON_TEXT_COLOR },
  cardActions: { flexDirection: 'row', gap: 14 },
  linkText: { fontSize: 12, fontWeight: '700', color: PRIMARY_COLOR },
  pillButton: {
    paddingHorizontal: 12,
    height: 34,
    borderRadius: 17,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: '#E4FFF0',
  },
  pillButtonText: { fontSize: 12, fontWeight: '700', color: DARK_GREEN_COLOR },
  saveButton: {
    height: 48,
    borderRadius: 14,
    alignItems: 'center',
    justifyContent: 'center',
    boxShadow: '0px 4px 14px rgba(16, 39, 30, 0.2)',
  },
  saveButtonDisabled: { opacity: 0.4 },
  saveButtonText: { fontSize: 14, fontFamily: TAB_LABEL_FONT_BOLD, color: SAVE_BUTTON_TEXT_COLOR },
  pressed: { opacity: 0.82, transform: [{ scale: 0.97 }] },
});
