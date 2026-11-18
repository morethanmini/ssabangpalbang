import { BottomSheetTextInput } from '@gorhom/bottom-sheet';
import Ionicons from '@expo/vector-icons/Ionicons';
import * as Crypto from 'expo-crypto';
import { Image } from 'expo-image';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { ActivityIndicator, Keyboard, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';

import { appAlert } from '@/components/AppDialog';
import { palbangiPaths } from '@/features/palbangi/palbangiSpeechModel';
import { usePalbangiSpeech } from '@/features/palbangi/usePalbangiSpeech';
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
  addChecklistItemFromCatalog,
  applyPhotoDraft,
  cancelPhotoDraft,
  getPhotoDraft,
  PhotoDraftApiError,
  type PhotoDraft,
} from '@/features/checklist/api/photoDrafts';
import {
  ANALYSIS_POLL_INTERVAL_MS,
  ANALYSIS_POLL_MAX,
  addManualCard,
  analysisNotice,
  applyKeyFor,
  buildPhotoDraftApply,
  cardKey,
  cardsFromSuggestions,
  mergeCards,
  removeCard,
  resolveCatalogEntries,
  shouldPollDraft,
  updateCard,
  type PhotoDraftCard,
} from '@/features/checklist/photoDraftModel';

export interface PhotoDraftItemOption {
  checklistItemId: number;
  title: string;
  isCompleted: boolean;
}

interface PhotoDraftReviewViewProps {
  studyId: number;
  draftId: number;
  /** 방금 찍은 사진의 기기 안 주소. 서버 사진 주소를 따로 받지 않고 미리보기에 씁니다. */
  photoUri: string;
  items: PhotoDraftItemOption[];
  onClose: () => void;
  /** 적용한 항목들의 기록 수·완료 상태를 새로 고치도록 알립니다. */
  onApplied: (checklistItemIds: number[]) => void;
  onInputFocusChange: (isFocused: boolean) => void;
}

type LoadState =
  | { kind: 'loading' }
  | { kind: 'ready'; draft: PhotoDraft }
  | { kind: 'error'; message: string };

const SAVE_BUTTON_TEXT_COLOR = '#AEFBCF';
const PHOTO_DRAFT_KEYBOARD_DONE_ID = 'photo-draft-keyboard-done';
const newKey = () => Crypto.randomUUID();

/**
 * 사진 한 장을 여러 체크리스트 항목에 기록하는 검토 화면(FE-006).
 *
 * 처음에는 아무 항목도 고르지 않은 상태이고, 적용 버튼을 누르기 전에는 기록·체크가 바뀌지 않습니다.
 * 고른 항목마다 같은 사진과 관찰문이 새 기록으로 더해지며(기존 메모는 그대로), 완료를 켠 항목은 완료로 표시됩니다.
 * "완료"는 현장에서 확인·기록했다는 뜻이지 양호하다는 판정이 아닙니다.
 */
export function PhotoDraftReviewView({
  studyId,
  draftId,
  photoUri,
  items,
  onClose,
  onApplied,
  onInputFocusChange,
}: PhotoDraftReviewViewProps) {
  const [loadState, setLoadState] = useState<LoadState>({ kind: 'loading' });
  const [cards, setCards] = useState<PhotoDraftCard[]>([]);
  const [showPicker, setShowPicker] = useState(false);
  const [isApplying, setIsApplying] = useState(false);
  const [applyError, setApplyError] = useState<string | null>(null);
  const applyingRef = useRef(false);
  const applyKeyRef = useRef<{ key: string; fingerprint: string } | null>(null);
  const requestRef = useRef(0);
  // 이미 내 체크리스트에 추가한 전체 목록 항목(코드 → 항목 ID). 적용을 다시 눌러도 다시 추가하지 않습니다.
  const addedCatalogIdsRef = useRef(new Map<string, number>());

  const itemById = useMemo(() => new Map(items.map((item) => [item.checklistItemId, item])), [items]);
  // 체크리스트가 새로 고쳐져도 편집 중인 카드를 다시 불러오지 않도록 항목 목록은 ref로 읽습니다.
  const itemByIdRef = useRef(itemById);
  useEffect(() => {
    itemByIdRef.current = itemById;
  }, [itemById]);

  const load = useCallback(
    async (signal?: AbortSignal) => {
      const requestId = ++requestRef.current;
      try {
        const draft = await getPhotoDraft(studyId, draftId, signal);
        if (signal?.aborted || requestId !== requestRef.current) return;
        // 내 항목 추천은 지금 체크리스트에 있는 것만 보입니다. 전체 목록 추천(inChecklist=false)은 그대로 둡니다.
        const fresh = cardsFromSuggestions(
          draft.suggestions.filter(
            (s) => s.inChecklist === false || (s.checklistItemId != null && itemByIdRef.current.has(s.checklistItemId)),
          ),
        );
        // 다시 불러와도(추천이 바뀐 경우) 직접 더한 카드와 고친 문장은 지킵니다.
        setCards((current) => mergeCards(current, fresh));
        setLoadState({ kind: 'ready', draft });
      } catch (error) {
        if (signal?.aborted || requestId !== requestRef.current) return;
        setLoadState({
          kind: 'error',
          message: error instanceof Error ? error.message : '사진 초안을 불러오지 못했습니다.',
        });
      }
    },
    [draftId, studyId],
  );

  useEffect(() => {
    // 첫 상태가 이미 loading이라 마운트 때 동기로 다시 세팅하지 않습니다(react-hooks/set-state-in-effect).
    const controller = new AbortController();
    void Promise.resolve().then(() => {
      if (!controller.signal.aborted) void load(controller.signal);
    });
    return () => controller.abort();
  }, [load]);

  // 분석 중이면 추천이 올 때까지 잠깐씩 다시 불러옵니다(기다리지 않고 직접 골라도 됩니다).
  const [pollCount, setPollCount] = useState(0);
  const shouldPoll =
    loadState.kind === 'ready' && !isApplying && shouldPollDraft(loadState.draft.status, pollCount);
  useEffect(() => {
    if (!shouldPoll) return;
    const controller = new AbortController();
    const timer = setTimeout(() => {
      setPollCount((count) => count + 1);
      void load(controller.signal);
    }, ANALYSIS_POLL_INTERVAL_MS);
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [shouldPoll, loadState, load]);

  // AI-019: 추천이 나오면 음성으로 읽어 줍니다(추천이 없으면 "추천 없음"). 분석 실패·대체 결과면 말하지 않습니다.
  // 음성이 준비될 때까지(최대 PALBANGI_SYNC_HOLD_MS) 결과를 미뤄 체크리스트와 소리가 함께 나오게 합니다.
  const voice = usePalbangiSpeech(palbangiPaths.photoSuggestions(studyId, draftId), {
    enabled: loadState.kind === 'ready' && loadState.draft.analysis.state === 'SUCCEEDED',
    autoPlay: true,
  });

  const plan = useMemo(() => buildPhotoDraftApply(cards), [cards]);
  const invalidIds = useMemo(() => new Set(plan.invalidItemIds), [plan.invalidItemIds]);
  const selectedCount = cards.filter((card) => card.selected).length;
  const cardIds = useMemo(() => new Set(cards.map((card) => card.checklistItemId)), [cards]);
  const catalogSelectedCount = cards.filter((card) => card.selected && card.checklistItemId === null).length;

  const editCards = useCallback((change: (current: PhotoDraftCard[]) => PhotoDraftCard[]) => {
    setApplyError(null);
    setCards(change);
  }, []);

  /** 입력칸이 포커스인 채로 카드가 사라지면 blur가 오지 않을 수 있어 키보드와 게이트를 먼저 내립니다. */
  const dropFocus = useCallback(() => {
    Keyboard.dismiss();
    onInputFocusChange(false);
  }, [onInputFocusChange]);

  const finishAsApplied = useCallback(
    (draft: PhotoDraft) => {
      onApplied(draft.appliedRecords.map((record) => record.checklistItemId));
      onClose();
    },
    [onApplied, onClose],
  );

  const closeWithoutApplying = useCallback(async () => {
    if (applyingRef.current) return;
    dropFocus();
    if (loadState.kind === 'ready' && loadState.draft.status === 'APPLIED') {
      finishAsApplied(loadState.draft);
      return;
    }
    // 적용하지 않고 닫으면 초안만 취소합니다. 적용 응답을 못 받았던 경우 서버에는 이미 기록됐을 수 있어
    // 취소 결과를 확인하고, 이미 기록됐으면 목록을 새로 고친 뒤 알립니다.
    try {
      await cancelPhotoDraft(studyId, draftId);
    } catch (error) {
      if (error instanceof PhotoDraftApiError && error.code === 'FIELD_PHOTO_DRAFT_ALREADY_APPLIED') {
        try {
          const draft = await getPhotoDraft(studyId, draftId);
          appAlert('이미 기록됐어요', `${draft.appliedRecords.length}개 항목에 사진과 관찰문이 저장돼 있어요.`);
          finishAsApplied(draft);
          return;
        } catch {
          appAlert('이미 기록됐어요', '목록을 새로 고쳐 확인해 주세요.');
          onApplied([]);
        }
      }
      // 그 밖의 실패는 기록·체크가 바뀌지 않은 상태라 그대로 닫습니다(남은 초안은 적용되지 않음).
    }
    onClose();
  }, [dropFocus, draftId, finishAsApplied, loadState, onApplied, onClose, studyId]);

  const handleApply = useCallback(async () => {
    if (applyingRef.current || loadState.kind !== 'ready' || selectedCount === 0) return;
    if (plan.invalidItemIds.length > 0) {
      setApplyError('관찰문이 비었거나 2000자를 넘는 항목이 있어요. 고친 뒤 다시 적용해 주세요.');
      return;
    }
    applyingRef.current = true;
    setIsApplying(true);
    setApplyError(null);
    // 고른 전체 목록 항목을 먼저 내 체크리스트에 추가합니다. 실패하면 적용하지 않습니다.
    const addedNow: number[] = [];
    try {
      for (const { itemCode } of plan.catalogEntries) {
        if (addedCatalogIdsRef.current.has(itemCode)) continue;
        const added = await addChecklistItemFromCatalog(studyId, itemCode);
        addedCatalogIdsRef.current.set(itemCode, added.checklistItemId);
        addedNow.push(added.checklistItemId);
      }
    } catch (error) {
      setApplyError(error instanceof Error ? error.message : '체크리스트에 항목을 추가하지 못했습니다.');
      // 일부만 추가됐으면 목록에 보이도록 새로 고칩니다(추가된 항목은 비어 있는 채로 남음).
      if (addedNow.length > 0) onApplied(addedNow);
      applyingRef.current = false;
      setIsApplying(false);
      return;
    }
    const entries = resolveCatalogEntries(plan, addedCatalogIdsRef.current);
    const applyKey = applyKeyFor(entries, applyKeyRef.current, newKey);
    applyKeyRef.current = applyKey;
    try {
      const result = await applyPhotoDraft(
        studyId,
        draftId,
        applyKey.key,
        loadState.draft.suggestionVersion,
        entries,
      );
      dropFocus();
      onApplied(result.records.map((record) => record.checklistItemId));
      appAlert('사진을 기록했어요', `${result.records.length}개 항목에 사진과 관찰문을 더했어요. 기존 메모는 그대로예요.`);
      onClose();
    } catch (error) {
      const code = error instanceof PhotoDraftApiError ? error.code : 'UNKNOWN';
      if (code === 'FIELD_PHOTO_DRAFT_STALE' || code === 'FIELD_PHOTO_DRAFT_ALREADY_APPLIED') {
        // 추천이 바뀌었거나 이미 다른 요청으로 적용됐습니다. 지금 상태를 다시 읽어 보여 줍니다.
        setApplyError(
          code === 'FIELD_PHOTO_DRAFT_STALE'
            ? '사진 추천이 바뀌었어요. 다시 확인한 뒤 적용해 주세요.'
            : '이미 이 사진을 기록했어요.',
        );
        void load();
        return;
      }
      // 네트워크 오류 등은 같은 내용으로 다시 누르면 같은 키라 중복 기록되지 않습니다.
      setApplyError(error instanceof Error ? error.message : '고른 항목에 기록하지 못했습니다.');
      // 방금 추가한 항목은 체크리스트에 보이도록 새로 고칩니다.
      if (addedNow.length > 0) onApplied(addedNow);
    } finally {
      applyingRef.current = false;
      setIsApplying(false);
    }
  }, [draftId, dropFocus, load, loadState, onApplied, onClose, plan, selectedCount, studyId]);


  const analyzingBox = (
    <View accessibilityLiveRegion="polite" accessibilityRole="progressbar" style={styles.waitingBox}>
      <ActivityIndicator color={PRIMARY_COLOR} size="large" />
      <View style={styles.waitingTextColumn}>
        <Text style={styles.waitingTitle}>사진을 분석하고 있어요. 잠시만 기다려 주세요</Text>
        <Text style={styles.mutedText}>맞춤 체크리스트를 찾고 있어요. 잠시만 기다려주세요!</Text>
      </View>
    </View>
  );
  return (
    <View style={styles.container}>
      <Pressable
        accessibilityLabel="뒤로, 기록하지 않고 닫기"
        accessibilityRole="button"
        accessibilityState={{ disabled: isApplying }}
        disabled={isApplying}
        hitSlop={8}
        onPress={() => void closeWithoutApplying()}
        style={styles.backRow}
      >
        <Ionicons color={DARK_GREEN_COLOR} name="chevron-back" size={20} />
        <View style={styles.backTextColumn}>
          <Text style={styles.title}>사진 한 장으로 여러 항목 기록</Text>
          <Text style={styles.subtitle}>
            고른 항목에만 사진과 관찰문이 더해져요. 적용하기 전에는 아무것도 바뀌지 않아요.
          </Text>
        </View>
      </Pressable>

      <Image accessibilityLabel="기록할 사진" contentFit="cover" source={{ uri: photoUri }} style={styles.photo} />

      {loadState.kind === 'loading' ? (
        <View style={styles.centerBox}>
          <ActivityIndicator color={PRIMARY_COLOR} />
          <Text style={styles.mutedText}>사진을 준비하는 중…</Text>
        </View>
      ) : loadState.kind === 'error' ? (
        <View style={styles.centerBox}>
          <Text style={styles.mutedText}>{loadState.message}</Text>
          <Pressable
            accessibilityRole="button"
            onPress={() => {
              setLoadState({ kind: 'loading' });
              void load();
            }}
            style={({ pressed }) => [styles.pillButton, pressed && styles.pressed]}
          >
            <Text style={styles.pillButtonText}>다시 불러오기</Text>
          </Pressable>
        </View>
      ) : loadState.draft.status === 'APPLIED' ? (
        <View style={styles.centerBox}>
          <Text style={styles.mutedText}>
            이미 {loadState.draft.appliedRecords.length}개 항목에 기록한 사진이에요.
          </Text>
          <Pressable
            accessibilityRole="button"
            onPress={() => finishAsApplied(loadState.draft)}
            style={({ pressed }) => [styles.pillButton, pressed && styles.pressed]}
          >
            <Text style={styles.pillButtonText}>닫기</Text>
          </Pressable>
        </View>
      ) : loadState.draft.status === 'CANCELED' ? (
        <View style={styles.centerBox}>
          <Text style={styles.mutedText}>취소한 사진이에요. 기록하려면 사진을 다시 올려 주세요.</Text>
          <Pressable
            accessibilityRole="button"
            onPress={onClose}
            style={({ pressed }) => [styles.pillButton, pressed && styles.pressed]}
          >
            <Text style={styles.pillButtonText}>닫기</Text>
          </Pressable>
        </View>
      ) : voice.holding && loadState.draft.status !== 'ANALYZING' ? (
        analyzingBox
      ) : (
        <>
          {loadState.draft.status === 'ANALYZING' && pollCount < ANALYSIS_POLL_MAX ? (
            // 분석 중에는 기다리는 중인 게 바로 보이도록 눈에 띄는 상자로 보여 줍니다.
            analyzingBox
          ) : (
            <Text style={styles.notice}>
              {loadState.draft.status === 'ANALYZING'
                ? '분석이 오래 걸리고 있어요. 기록할 항목을 직접 골라 주세요.'
                : analysisNotice(loadState.draft.analysis.state, cards.filter((c) => c.observationId).length)}
            </Text>
          )}

          {cards.map((card) => {
            const key = cardKey(card);
            const isCatalog = card.checklistItemId === null;
            const item = isCatalog ? undefined : itemById.get(card.checklistItemId as number);
            const title = item?.title ?? card.itemTitle ?? '알 수 없는 항목';
            return (
              <View
                key={String(key)}
                style={[
                  styles.card,
                  card.selected && styles.cardSelected,
                  invalidIds.has(key) && styles.cardInvalid,
                ]}
              >
                <Pressable
                  accessibilityLabel={
                    isCatalog ? `${title}, 내 체크리스트에 없는 항목, 추가하고 기록` : `${title}에 기록`
                  }
                  accessibilityRole="checkbox"
                  accessibilityState={{ checked: card.selected }}
                  onPress={() => {
                    if (card.selected) dropFocus();
                    editCards((current) => updateCard(current, key, { selected: !card.selected }));
                  }}
                  style={styles.cardHeader}
                >
                  <Ionicons
                    color={card.selected ? PRIMARY_COLOR : MUTED_TEXT_COLOR}
                    name={card.selected ? 'checkbox' : 'square-outline'}
                    size={20}
                  />
                  <Text numberOfLines={2} style={styles.cardTitle}>
                    {title}
                  </Text>
                  {isCatalog && <Text style={styles.newBadge}>새 항목</Text>}
                  {card.uncertainty === 'HIGH' && <Text style={styles.warnBadge}>추가 확인 필요</Text>}
                  {item?.isCompleted && <Text style={styles.doneBadge}>이미 완료</Text>}
                </Pressable>
                {isCatalog ? (
                  <Text style={styles.mutedText}>
                    내 체크리스트에 없는 항목이에요{card.itemCategory ? `(${card.itemCategory})` : ''}. 고르고 기록하면
                    체크리스트에 추가돼요.
                  </Text>
                ) : null}
                {card.reason ? <Text style={styles.mutedText}>추천 이유: {card.reason}</Text> : null}

                {card.selected && (
                  <>
                    <BottomSheetTextInput
                      accessibilityLabel={`${title} 관찰문`}
                      inputAccessoryViewID={PHOTO_DRAFT_KEYBOARD_DONE_ID}
                      multiline
                      onBlur={() => onInputFocusChange(false)}
                      onChangeText={(text) =>
                        editCards((current) => updateCard(current, key, { text }))
                      }
                      onFocus={() => onInputFocusChange(true)}
                      placeholder="사진에서 본 것을 적어 주세요"
                      style={styles.textInput}
                      value={card.text}
                    />
                    <View style={styles.cardActions}>
                      {item?.isCompleted ? (
                        // 이미 완료된 항목은 적용해도 완료가 풀리지 않습니다(서버는 complete=false면 건드리지 않음).
                        <Text style={styles.mutedText}>이미 확인 완료된 항목이에요. 완료는 그대로 둬요.</Text>
                      ) : (
                        <Pressable
                          accessibilityLabel={`${title} 확인 완료로 표시`}
                          accessibilityRole="switch"
                          accessibilityState={{ checked: card.complete }}
                          hitSlop={6}
                          onPress={() =>
                            editCards((current) =>
                              updateCard(current, key, { complete: !card.complete }),
                            )
                          }
                          style={styles.toggleRow}
                        >
                          <Ionicons
                            color={card.complete ? PRIMARY_COLOR : MUTED_TEXT_COLOR}
                            name={card.complete ? 'checkmark-circle' : 'ellipse-outline'}
                            size={18}
                          />
                          <Text style={styles.toggleText}>확인 완료로 표시</Text>
                        </Pressable>
                      )}
                      {card.observationId === null && (
                        <Pressable
                          accessibilityLabel={`${title} 제외`}
                          accessibilityRole="button"
                          hitSlop={6}
                          onPress={() => {
                            dropFocus();
                            editCards((current) => removeCard(current, key));
                          }}
                        >
                          <Text style={styles.linkText}>제외</Text>
                        </Pressable>
                      )}
                    </View>
                  </>
                )}
              </View>
            );
          })}

          <Pressable
            accessibilityRole="button"
            onPress={() => setShowPicker((current) => !current)}
            style={({ pressed }) => [styles.pillButton, styles.addButton, pressed && styles.pressed]}
          >
            <Ionicons color={DARK_GREEN_COLOR} name={showPicker ? 'chevron-up' : 'add'} size={16} />
            <Text style={styles.pillButtonText}>{showPicker ? '항목 고르기 닫기' : '내 항목 직접 고르기'}</Text>
          </Pressable>
          {showPicker && (
            <ScrollView
              contentContainerStyle={styles.chipRow}
              horizontal
              keyboardShouldPersistTaps="handled"
              showsHorizontalScrollIndicator={false}
            >
              {items
                .filter((item) => !cardIds.has(item.checklistItemId))
                .map((item) => (
                  <Pressable
                    accessibilityHint="이 항목을 기록할 항목으로 더해요"
                    accessibilityRole="button"
                    key={item.checklistItemId}
                    onPress={() => editCards((current) => addManualCard(current, item.checklistItemId))}
                    style={({ pressed }) => [styles.chip, pressed && styles.pressed]}
                  >
                    <Text numberOfLines={1} style={styles.chipText}>
                      {item.title}
                    </Text>
                  </Pressable>
                ))}
            </ScrollView>
          )}

          <Text style={styles.mutedText}>
            &apos;확인 완료&apos;는 현장에서 확인했다는 표시예요. 상태가 좋다는 뜻은 아니에요.
          </Text>

          {catalogSelectedCount > 0 && (
            <Text style={styles.mutedText}>
              새 항목 {catalogSelectedCount}개는 기록할 때 내 체크리스트에 추가돼요.
            </Text>
          )}

          <KeyboardDoneBar nativeID={PHOTO_DRAFT_KEYBOARD_DONE_ID} />
          {applyError && <Text style={styles.errorText}>{applyError}</Text>}

          <Pressable
            accessibilityRole="button"
            accessibilityState={{ disabled: selectedCount === 0 || isApplying }}
            disabled={selectedCount === 0 || isApplying}
            onPress={() => void handleApply()}
            style={({ pressed }) => [
              styles.saveButton,
              (selectedCount === 0 || isApplying) && styles.saveButtonDisabled,
              pressed && styles.pressed,
            ]}
          >
            <GlossyFill base="#223028" glossOpacity={0.24} light="#3B4D43" radius={14} />
            {isApplying ? (
              <ActivityIndicator color={SAVE_BUTTON_TEXT_COLOR} size="small" />
            ) : (
              <Text style={styles.saveButtonText}>
                {selectedCount > 0 ? `${selectedCount}개 항목에 기록하기` : '기록할 항목을 골라 주세요'}
              </Text>
            )}
          </Pressable>
          <Pressable
            accessibilityRole="button"
            accessibilityState={{ disabled: isApplying }}
            disabled={isApplying}
            hitSlop={6}
            onPress={() => void closeWithoutApplying()}
            style={styles.cancelRow}
          >
            <Text style={styles.linkText}>기록하지 않고 닫기</Text>
          </Pressable>
        </>
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  container: { gap: 12 },
  backRow: { flexDirection: 'row', alignItems: 'flex-start', gap: 8 },
  backTextColumn: { flex: 1, gap: 2 },
  title: { fontSize: 15, fontFamily: TAB_LABEL_FONT_BOLD, color: '#000000' },
  subtitle: { fontSize: 12, color: MUTED_TEXT_COLOR, lineHeight: 17 },
  photo: { width: '100%', aspectRatio: 4 / 3, borderRadius: 12, backgroundColor: '#E9EEEB' },
  centerBox: { alignItems: 'center', gap: 10, paddingVertical: 16 },
  notice: { fontSize: 12, color: DARK_GREEN_COLOR, lineHeight: 17 },
  waitingBox: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    padding: 14,
    borderRadius: 12,
    backgroundColor: '#E4FFF0',
  },
  waitingTextColumn: { flex: 1, gap: 4 },
  waitingTitle: { fontSize: 14, fontFamily: TAB_LABEL_FONT_BOLD, color: DARK_GREEN_COLOR },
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
  cardSelected: { borderColor: PRIMARY_COLOR },
  cardInvalid: { borderColor: ERROR_COLOR },
  cardHeader: { flexDirection: 'row', alignItems: 'center', gap: 8, minHeight: 32 },
  cardTitle: { flex: 1, fontSize: 13, fontWeight: '700', color: DARK_GREEN_COLOR },
  warnBadge: { fontSize: 11, fontWeight: '700', color: ERROR_COLOR },
  newBadge: { fontSize: 11, fontWeight: '700', color: PRIMARY_COLOR },
  doneBadge: { fontSize: 11, color: MUTED_TEXT_COLOR },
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
  cardActions: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  toggleRow: { flexDirection: 'row', alignItems: 'center', gap: 6, minHeight: 32 },
  toggleText: { fontSize: 12, fontWeight: '700', color: DARK_GREEN_COLOR },
  chipRow: { gap: 6, paddingRight: 4 },
  chip: {
    maxWidth: 180,
    paddingHorizontal: 10,
    height: 32,
    borderRadius: 16,
    justifyContent: 'center',
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: '#E4FFF0',
  },
  chipText: { fontSize: 12, fontWeight: '700', color: DARK_GREEN_COLOR },
  linkText: { fontSize: 12, fontWeight: '700', color: PRIMARY_COLOR },
  pillButton: {
    paddingHorizontal: 12,
    height: 36,
    borderRadius: 18,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: '#E4FFF0',
  },
  addButton: { flexDirection: 'row', gap: 4, alignSelf: 'flex-start' },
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
  cancelRow: { alignSelf: 'center', minHeight: 32, justifyContent: 'center' },
  pressed: { opacity: 0.82, transform: [{ scale: 0.97 }] },
});
