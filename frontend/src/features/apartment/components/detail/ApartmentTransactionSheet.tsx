import Ionicons from '@expo/vector-icons/Ionicons';
import { useQuery } from '@tanstack/react-query';
import { useMemo, useState } from 'react';
import {
  ActivityIndicator,
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  ERROR_COLOR,
  MODAL_SCRIM_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SOFT_BACKGROUND_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import {
  getApartmentTransactions,
  type ApartmentTransaction,
} from '@/features/apartment/api/apartmentDetail';
import { formatDealDate, formatFloor, formatPriceDetail } from '@/features/apartment/format';
import {
  buildAreaChips,
  formatChatbotConditionLabel,
  formatExactArea,
  periodToParams,
  resolveTransactionListState,
  TRANSACTION_LIST_SORTS,
  TRANSACTION_PERIOD_PRESETS,
  type TransactionListSort,
  type TransactionPeriodPreset,
} from '@/features/apartment/transactionQuery';

/** 시트에서 한 번에 보여 줄 최대 건수. API 허용 범위(1~100) 안입니다. */
const TRANSACTION_LIST_SIZE = 100;

/** 면적 칩을 만들 때 살펴볼 최근 거래 수(필터 없이 조회). */
const AREA_SOURCE_SIZE = 100;

type ApartmentTransactionSheetProps = {
  apartmentId: number;
  apartmentName: string;
  /** 상세의 최신 거래 면적. 처음 열 때 이 면적으로 거릅니다. */
  latestArea: number | null;
  /**
   * 챗봇 실거래 답변에서 열 때의 조건(AI-001). 있으면 이 면적·시작일로 거르고 끝은 서버 기본값(오늘)입니다.
   * 다른 칩을 누르면 평소 조건으로 돌아갑니다.
   */
  initialFilter?: { exclusiveArea: number | null; fromDate: string } | null;
  onClose: () => void;
  visible: boolean;
};

function Chip({
  accessibilityLabel,
  label,
  onPress,
  selected,
}: {
  accessibilityLabel?: string;
  label: string;
  onPress: () => void;
  selected: boolean;
}) {
  return (
    <Pressable
      accessibilityLabel={accessibilityLabel ?? label}
      accessibilityRole="button"
      accessibilityState={{ selected }}
      onPress={onPress}
      style={({ pressed }) => [
        styles.chip,
        selected && styles.chipSelected,
        pressed && styles.pressed,
      ]}
    >
      <Text style={[styles.chipText, selected && styles.chipTextSelected]}>{label}</Text>
    </Pressable>
  );
}

function TransactionRow({ transaction }: { transaction: ApartmentTransaction }) {
  return (
    <View style={styles.row}>
      <View style={styles.rowMain}>
        <Text style={styles.rowPrice}>
          {transaction.price === null ? '가격 정보 없음' : formatPriceDetail(transaction.price)}
        </Text>
        <Text style={styles.rowMeta}>
          {[
            transaction.exclusiveArea === null
              ? '면적 정보 없음'
              : formatExactArea(transaction.exclusiveArea),
            formatFloor(transaction.floor),
          ].join(' · ')}
        </Text>
      </View>
      <Text style={styles.rowDate}>{formatDealDate(transaction.dealDate)}</Text>
    </View>
  );
}

export function ApartmentTransactionSheet({
  apartmentId,
  apartmentName,
  latestArea,
  initialFilter = null,
  onClose,
  visible,
}: ApartmentTransactionSheetProps) {
  const insets = useSafeAreaInsets();
  // undefined는 '사용자가 아직 고르지 않음'(최신 거래 면적 사용), null은 '전체 면적'입니다.
  const [selectedArea, setSelectedArea] = useState<number | null | undefined>(undefined);
  const [period, setPeriod] = useState<TransactionPeriodPreset>('THREE_YEARS');
  const [sort, setSort] = useState<TransactionListSort>('DEAL_DATE_DESC');
  // 챗봇 조건의 시작일. 값이 있는 동안은 기간 프리셋 대신 이 날짜부터 조회합니다.
  const [chatbotFromDate, setChatbotFromDate] = useState<string | null>(null);
  const area = selectedArea === undefined ? latestArea : selectedArea;
  const periodParams = useMemo(
    () =>
      chatbotFromDate !== null
        ? { fromDate: chatbotFromDate }
        : periodToParams(period, new Date()),
    [chatbotFromDate, period],
  );

  // 열릴 때 받은 조건이 바뀌면 상태를 맞춥니다(렌더 중 이전 값 비교, effect 없이).
  // 챗봇에서 열면 그 조건, 평소처럼 열면 남아 있던 챗봇 조건을 지웁니다.
  const [appliedFilter, setAppliedFilter] = useState(initialFilter);
  if (visible && initialFilter !== appliedFilter) {
    setAppliedFilter(initialFilter);
    if (initialFilter) {
      setSelectedArea(initialFilter.exclusiveArea);
      setChatbotFromDate(initialFilter.fromDate);
      setSort('DEAL_DATE_DESC');
    } else if (chatbotFromDate !== null) {
      setSelectedArea(undefined);
      setChatbotFromDate(null);
    }
  }

  const selectArea = (next: number | null) => {
    setChatbotFromDate(null);
    setSelectedArea(next);
  };

  const transactionsQuery = useQuery({
    queryKey: [
      'apartment',
      apartmentId,
      'transactions',
      'list',
      area,
      periodParams.fromDate,
      sort,
    ] as const,
    enabled: visible,
    queryFn: () =>
      getApartmentTransactions(apartmentId, {
        exclusiveArea: area ?? undefined,
        ...periodParams,
        page: 0,
        size: TRANSACTION_LIST_SIZE,
        sort,
      }),
  });

  // 면적 칩은 현재 필터와 무관하게 단지의 최근 거래 면적으로 만듭니다. 필터된 결과로 만들면
  // 고른 면적 외의 칩이 사라져 다른 면적으로 바로 옮길 수 없습니다.
  const areaSourceQuery = useQuery({
    queryKey: ['apartment', apartmentId, 'transactions', 'areas', AREA_SOURCE_SIZE] as const,
    enabled: visible,
    queryFn: () =>
      getApartmentTransactions(apartmentId, {
        page: 0,
        size: AREA_SOURCE_SIZE,
        sort: 'DEAL_DATE_DESC',
      }),
  });

  const items = transactionsQuery.data?.content ?? [];
  const totalElements = transactionsQuery.data?.totalElements;
  // 고른 면적(챗봇 조건 면적 포함)은 결과가 0건이어도 칩으로 남고, 그 칩의 대표 값이 됩니다.
  const areaChips = buildAreaChips(
    latestArea,
    (areaSourceQuery.data?.content ?? []).map((transaction) => transaction.exclusiveArea),
    area,
  );
  const listState = resolveTransactionListState({
    isError: transactionsQuery.isError,
    isPending: transactionsQuery.isPending,
    itemCount: items.length,
  });

  return (
    <Modal
      animationType="none"
      onRequestClose={onClose}
      statusBarTranslucent
      transparent
      visible={visible}
    >
      <View style={styles.modalRoot}>
        <Pressable accessibilityLabel="실거래 목록 닫기" onPress={onClose} style={styles.scrim} />
        <View
          accessibilityViewIsModal
          style={[styles.sheet, { paddingBottom: Math.max(18, insets.bottom + 12) }]}
        >
          <View style={styles.handle} />
          <View style={styles.sheetHeader}>
            <View style={styles.sheetTitleWrap}>
              <Text numberOfLines={1} style={styles.sheetEyebrow}>
                {apartmentName}
              </Text>
              <View style={styles.sheetTitleRow}>
                <Text style={styles.sheetTitle}>실거래 내역</Text>
                <View style={styles.countBadge}>
                  <Text style={styles.countBadgeText}>{totalElements ?? '—'}</Text>
                </View>
              </View>
            </View>
            <Pressable
              accessibilityLabel="실거래 목록 닫기"
              accessibilityRole="button"
              hitSlop={8}
              onPress={onClose}
              style={({ pressed }) => [styles.closeButton, pressed && styles.pressed]}
            >
              <Ionicons color={DARK_GREEN_COLOR} name="close" size={23} />
            </Pressable>
          </View>

          <View style={styles.filters}>
            <ScrollView
              contentContainerStyle={styles.chipRow}
              horizontal
              showsHorizontalScrollIndicator={false}
            >
              {chatbotFromDate !== null && (
                <Chip
                  accessibilityLabel="챗봇 답변과 같은 조건"
                  label={formatChatbotConditionLabel({
                    exclusiveArea: area,
                    fromDate: chatbotFromDate,
                  })}
                  onPress={() => undefined}
                  selected
                />
              )}
              <Chip
                label="전체 면적"
                onPress={() => selectArea(null)}
                selected={chatbotFromDate === null && area === null}
              />
              {areaSourceQuery.isPending && !areaSourceQuery.data ? (
                <ActivityIndicator accessibilityLabel="면적 불러오는 중" size="small" color={PRIMARY_COLOR} />
              ) : areaChips.map((chipArea) => (
                <Chip
                  key={chipArea}
                  accessibilityLabel={`전용면적 ${chipArea}제곱미터`}
                  label={formatExactArea(chipArea)}
                  onPress={() => selectArea(chipArea)}
                  selected={chatbotFromDate === null && area === chipArea}
                />
              ))}
            </ScrollView>
            <View style={styles.chipRow}>
              {TRANSACTION_PERIOD_PRESETS.map((preset) => (
                <Chip
                  key={preset.value}
                  label={preset.label}
                  onPress={() => {
                    setChatbotFromDate(null);
                    setPeriod(preset.value);
                  }}
                  selected={chatbotFromDate === null && period === preset.value}
                />
              ))}
              <View style={styles.chipDivider} />
              {TRANSACTION_LIST_SORTS.map((option) => (
                <Chip
                  key={option.value}
                  label={option.label}
                  onPress={() => setSort(option.value)}
                  selected={sort === option.value}
                />
              ))}
            </View>
            <Text style={styles.notice}>
              매매 기준이며 전월세는 아직 제공하지 않아요. 같은 날·같은 층·같은 면적의 거래는 하나로
              합쳐질 수 있어요.
            </Text>
          </View>

          {listState === 'loading' ? (
            <View style={styles.stateArea}>
              <ActivityIndicator color={PRIMARY_COLOR} />
              <Text style={styles.stateText}>실거래를 불러오고 있어요.</Text>
            </View>
          ) : listState === 'error' ? (
            <View style={styles.stateArea}>
              <Ionicons color={ERROR_COLOR} name="alert-circle-outline" size={28} />
              <Text style={styles.stateText}>
                {transactionsQuery.error instanceof Error
                  ? transactionsQuery.error.message
                  : '실거래를 불러오지 못했습니다.'}
              </Text>
              <Pressable
                accessibilityRole="button"
                onPress={() => void transactionsQuery.refetch()}
                style={({ pressed }) => [styles.retryButton, pressed && styles.pressed]}
              >
                <Text style={styles.retryText}>다시 시도</Text>
              </Pressable>
            </View>
          ) : listState === 'empty' ? (
            <View style={styles.stateArea}>
              <Ionicons color={MUTED_TEXT_COLOR} name="leaf-outline" size={29} />
              <Text style={styles.stateText}>조건에 맞는 실거래가 없어요.</Text>
            </View>
          ) : (
            <ScrollView
              contentContainerStyle={styles.listContent}
              showsVerticalScrollIndicator={false}
              style={styles.list}
            >
              {items.map((transaction) => (
                <TransactionRow key={transaction.transactionId} transaction={transaction} />
              ))}
              {totalElements !== undefined && totalElements > items.length ? (
                <Text style={styles.limitNoticeText}>
                  {`전체 ${totalElements}건 중 ${items.length}건을 표시하고 있어요.`}
                </Text>
              ) : null}
            </ScrollView>
          )}
        </View>
      </View>
    </Modal>
  );
}

const styles = StyleSheet.create({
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
    // 결과 건수가 바뀌어도 필터 칩 위치가 움직이지 않게 높이를 고정합니다.
    height: '82%',
    overflow: 'hidden',
    borderTopLeftRadius: 28,
    borderTopRightRadius: 28,
    backgroundColor: SURFACE_COLOR,
    shadowColor: DARK_GREEN_COLOR,
    shadowOffset: { width: 0, height: -8 },
    shadowOpacity: 0.18,
    shadowRadius: 22,
    elevation: 16,
  },
  handle: {
    alignSelf: 'center',
    width: 42,
    height: 4,
    marginTop: 10,
    borderRadius: 2,
    backgroundColor: BORDER_COLOR,
  },
  sheetHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    paddingTop: 13,
    paddingRight: 16,
    paddingBottom: 12,
    paddingLeft: 20,
  },
  sheetTitleWrap: { minWidth: 0, flex: 1 },
  sheetEyebrow: {
    fontSize: 11,
    lineHeight: 16,
    fontWeight: '600',
    color: MUTED_TEXT_COLOR,
  },
  sheetTitleRow: { flexDirection: 'row', alignItems: 'center', gap: 7 },
  sheetTitle: {
    flexShrink: 1,
    fontSize: 21,
    lineHeight: 28,
    fontWeight: '900',
    color: DARK_GREEN_COLOR,
    letterSpacing: -0.8,
  },
  countBadge: {
    minWidth: 25,
    height: 25,
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: 7,
    borderRadius: 13,
    backgroundColor: SOFT_GREEN_COLOR,
  },
  countBadgeText: { fontSize: 12, fontWeight: '800', color: PRIMARY_COLOR },
  closeButton: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 22,
    backgroundColor: SOFT_BACKGROUND_COLOR,
  },
  filters: {
    gap: 8,
    paddingBottom: 12,
    borderBottomWidth: 1,
    borderBottomColor: BORDER_COLOR,
  },
  chipRow: {
    flexDirection: 'row',
    alignItems: 'center',
    flexWrap: 'wrap',
    gap: 6,
    paddingHorizontal: 16,
  },
  chip: {
    minHeight: 32,
    justifyContent: 'center',
    paddingHorizontal: 12,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SURFACE_COLOR,
  },
  chipSelected: { borderColor: PRIMARY_COLOR, backgroundColor: SOFT_GREEN_COLOR },
  chipText: { fontSize: 12, fontWeight: '700', color: MUTED_TEXT_COLOR },
  chipTextSelected: { color: PRIMARY_COLOR },
  chipDivider: { width: 1, height: 18, marginHorizontal: 2, backgroundColor: BORDER_COLOR },
  notice: {
    paddingHorizontal: 20,
    fontSize: 11,
    lineHeight: 16,
    color: MUTED_TEXT_COLOR,
  },
  stateArea: {
    minHeight: 200,
    alignItems: 'center',
    justifyContent: 'center',
    gap: 12,
    paddingHorizontal: 28,
  },
  stateText: {
    fontSize: 14,
    lineHeight: 20,
    color: MUTED_TEXT_COLOR,
    textAlign: 'center',
  },
  retryButton: {
    minHeight: 44,
    justifyContent: 'center',
    paddingHorizontal: 20,
    borderRadius: 22,
    backgroundColor: SOFT_GREEN_COLOR,
  },
  retryText: { fontSize: 14, fontWeight: '800', color: PRIMARY_COLOR },
  list: { flexShrink: 1 },
  listContent: { paddingHorizontal: 20, paddingVertical: 4 },
  row: {
    minHeight: 60,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    borderBottomWidth: 1,
    borderBottomColor: BORDER_COLOR,
  },
  rowMain: { minWidth: 0, flex: 1, gap: 2 },
  rowPrice: { fontSize: 15, lineHeight: 21, fontWeight: '800', color: TEXT_COLOR },
  rowMeta: { fontSize: 12, lineHeight: 17, color: MUTED_TEXT_COLOR },
  rowDate: { fontSize: 12, fontWeight: '700', color: MUTED_TEXT_COLOR },
  limitNoticeText: {
    paddingVertical: 14,
    fontSize: 11,
    lineHeight: 16,
    color: MUTED_TEXT_COLOR,
    textAlign: 'center',
  },
  pressed: { opacity: 0.68 },
});
