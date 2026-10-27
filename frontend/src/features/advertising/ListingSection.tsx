import Ionicons from '@expo/vector-icons/Ionicons';
import { ActivityIndicator, StyleSheet, Text, View } from 'react-native';
import { TAB_LABEL_FONT_BOLD } from '@/components/TabIcon';
import { DARK_GREEN_COLOR, LABEL_COLOR, SOFT_GREEN_COLOR } from '@/constants/colors';
import type { AdReportReason } from './adModel';
import { SponsoredCard } from './SponsoredCard';
import { listingSectionState, type ListingSectionMode } from './listingAccess';
import {
  filterListingModels,
  formatListingPrice,
  type ListingCardModel,
  type ListingContext,
} from './listingModel';
export function ListingSection({
  items,
  context,
  hiddenIds,
  onOpenListing,
  onHide,
  onReport,
  mode = 'READY',
}: {
  items: readonly ListingCardModel[];
  context: ListingContext;
  hiddenIds: readonly string[];
  onOpenListing: (item: ListingCardModel) => void;
  onHide?: (id: string) => Promise<void>;
  onReport?: (input: { contentId: string; reason: AdReportReason }) => Promise<void>;
  mode?: ListingSectionMode;
}) {
  const visible = filterListingModels(items, context, {}, hiddenIds),
    state = listingSectionState(mode, visible.length, context.placement);
  if (state === 'HIDDEN') return null;
  const notConnected = async () => {
    throw new Error('실제 광고 기능은 연결 전입니다.');
  };
  return (
    <View style={styles.root}>
      <View style={styles.heading}>
        <Ionicons name="key-outline" size={18} color={DARK_GREEN_COLOR} />
        <Text style={styles.title}>중개 매물 광고</Text>
        <View style={styles.asking}>
          <Text style={styles.askingText}>호가</Text>
        </View>
      </View>
      <Text style={styles.note}>실거래 정보와 구분된 중개 매물 광고예요.</Text>
      {state === 'LOADING' ? (
        <View style={styles.empty}>
          <ActivityIndicator color={DARK_GREEN_COLOR} />
          <Text style={styles.note}>매물을 확인하고 있어요.</Text>
        </View>
      ) : null}
      {state === 'ERROR' ? (
        <View style={styles.empty}>
          <Text accessibilityRole="alert" style={styles.note}>
            매물을 불러오지 못했어요. 잠시 후 다시 확인해 주세요.
          </Text>
        </View>
      ) : null}
      {state === 'EMPTY' ? (
        <View style={styles.empty}>
          <Ionicons name="search-outline" size={25} color={LABEL_COLOR} />
          <Text style={styles.emptyTitle}>지금 볼 수 있는 매물이 없어요</Text>
          <Text style={styles.note}>다른 단지 정보도 확인해 보세요.</Text>
        </View>
      ) : null}
      {state === 'READY'
        ? visible.map((item) => (
            <View key={item.listingId} style={styles.item}>
              <SponsoredCard
                compact
                titleLines={0}
                descriptionLines={0}
                ad={{
                  id: 'listing-' + item.listingId,
                  category: 'LISTING',
                  advertiserName: item.officeName,
                  title: formatListingPrice(item),
                  description:
                    item.apartmentName +
                    ' · ' +
                    item.exclusiveArea +
                    '㎡\n' +
                    item.floorDescription +
                    ' · ' +
                    item.moveInDescription,
                  actionLabel: '매물 자세히 보기',
                  imageUri: item.imageUri,
                }}
                onOpen={() => onOpenListing(item)}
                onHide={() => (onHide ? onHide('listing-' + item.listingId) : notConnected())}
                onReport={onReport ?? notConnected}
              />
            </View>
          ))
        : null}
    </View>
  );
}
const styles = StyleSheet.create({
  root: { gap: 12 },
  heading: { flexDirection: 'row', alignItems: 'center', gap: 7, flexWrap: 'wrap' },
  title: { fontSize: 16, color: DARK_GREEN_COLOR, fontFamily: TAB_LABEL_FONT_BOLD },
  asking: {
    backgroundColor: SOFT_GREEN_COLOR,
    borderRadius: 8,
    paddingHorizontal: 7,
    paddingVertical: 3,
  },
  askingText: { color: DARK_GREEN_COLOR, fontSize: 10 },
  note: { fontSize: 12, lineHeight: 19, color: LABEL_COLOR },
  empty: { paddingHorizontal: 12, paddingVertical: 28, gap: 8, alignItems: 'center' },
  emptyTitle: { fontSize: 14, color: DARK_GREEN_COLOR, fontFamily: TAB_LABEL_FONT_BOLD },
  item: { gap: 6 },
});
