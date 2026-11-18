import { useState } from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import { TAB_LABEL_FONT_BOLD, TAB_LABEL_FONT_SEMIBOLD } from '@/components/TabIcon';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  LABEL_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import type { AdReportReason, SponsoredContent } from './adModel';
import { filterPartnerCards, type PartnerFilter } from './partnerCards';
import { SponsoredCard } from './SponsoredCard';

const FILTERS: { value: PartnerFilter; label: string }[] = [
  { value: 'ALL', label: '전체' },
  { value: 'MOVING_PARTNER', label: '이사' },
  { value: 'INTERIOR_PARTNER', label: '인테리어' },
];

export function PartnerServiceSection({
  ads,
  onHide,
  onReport,
  onOpen,
}: {
  ads: readonly SponsoredContent[];
  onHide: (id: string) => Promise<void>;
  onReport: (request: { contentId: string; reason: AdReportReason }) => Promise<void>;
  onOpen: (ad: SponsoredContent) => void;
}) {
  const [filter, setFilter] = useState<PartnerFilter>('ALL');
  const selected = filterPartnerCards(ads, filter);
  return (
    <View style={styles.section}>
      <Text style={styles.heading}>이사·인테리어</Text>
      <View style={styles.filters}>
        {FILTERS.map((item) => (
          <Pressable
            key={item.value}
            accessibilityRole="tab"
            accessibilityLabel={`${item.label} 제휴 업체`}
            accessibilityState={{ selected: filter === item.value }}
            onPress={() => setFilter(item.value)}
            style={[styles.filter, filter === item.value && styles.filterSelected]}
          >
            <Text style={[styles.filterText, filter === item.value && styles.filterTextSelected]}>
              {item.label}
            </Text>
          </Pressable>
        ))}
      </View>
      {selected.length === 0 ? (
        <View style={styles.empty} accessibilityLiveRegion="polite">
          <Text style={styles.emptyTitle}>해당 업종의 제휴 업체가 없어요.</Text>
          <Text style={styles.emptyNote}>다른 업종을 선택해 확인해 보세요.</Text>
        </View>
      ) : (
        selected.map((ad) => (
          <SponsoredCard
            key={ad.id}
            ad={ad}
            compact
            onHide={() => onHide(ad.id)}
            onReport={onReport}
            onOpen={() => onOpen(ad)}
          />
        ))
      )}
    </View>
  );
}
const styles = StyleSheet.create({
  section: { gap: 12 },
  heading: {
    fontSize: 15,
    lineHeight: 22,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_BOLD,
  },
  filters: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  filter: {
    minHeight: 44,
    paddingHorizontal: 16,
    paddingVertical: 10,
    borderRadius: 22,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SURFACE_COLOR,
    justifyContent: 'center',
  },
  filterSelected: { borderColor: DARK_GREEN_COLOR, backgroundColor: SOFT_GREEN_COLOR },
  filterText: { color: LABEL_COLOR, fontSize: 12, lineHeight: 18 },
  filterTextSelected: { color: DARK_GREEN_COLOR, fontFamily: TAB_LABEL_FONT_SEMIBOLD },
  empty: {
    paddingHorizontal: 16,
    paddingVertical: 20,
    gap: 6,
    borderRadius: 16,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SURFACE_COLOR,
  },
  emptyTitle: {
    color: DARK_GREEN_COLOR,
    fontSize: 13,
    lineHeight: 20,
    fontFamily: TAB_LABEL_FONT_SEMIBOLD,
  },
  emptyNote: { color: LABEL_COLOR, fontSize: 12, lineHeight: 19 },
});
