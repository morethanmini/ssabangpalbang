import Ionicons from '@expo/vector-icons/Ionicons';
import { memo } from 'react';
import { Image, Pressable, StyleSheet, Text, View } from 'react-native';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import { apartmentImageSource } from '@/features/apartment/apartmentImage';
import { formatShortAddress } from '@/features/apartment/format';

export interface ApartmentListRow {
  id: number;
  name: string;
  address: string;
  priceDetailLabel: string;
  dongName: string | null;
  distanceLabel: string | null;
  /** 공개 리포트 수(MENTOR-05). 검색 결과처럼 모르면 생략하고, 1 이상일 때만 표시한다. */
  publishedReportCount?: number;
}
/** 지도 실제 목록과 개발 미리보기가 같은 행을 렌더링한다. 가상화 목록의 memo 경계 유지. */
export const ApartmentListCard = memo(function ApartmentListCard({
  apartment,
  isSelected = false,
  onPress,
}: {
  apartment: ApartmentListRow;
  isSelected?: boolean;
  onPress: (id: number) => void;
}) {
  return (
    <Pressable
      accessibilityLabel={`${apartment.name} 상세 보기`}
      accessibilityRole="button"
      onPress={() => onPress(apartment.id)}
      style={({ pressed }) => [
        styles.row,
        isSelected && styles.selected,
        pressed && styles.pressed,
      ]}
    >
      <Image source={apartmentImageSource(apartment.id)} style={styles.thumb} />
      <View style={styles.main}>
        <Text numberOfLines={1} style={styles.name}>
          {apartment.name}
        </Text>
        <Text numberOfLines={1} style={styles.description}>
          {[apartment.distanceLabel, apartment.dongName, formatShortAddress(apartment.address)]
            .filter(Boolean)
            .join(' · ')}
        </Text>
        <Text style={styles.price}>{apartment.priceDetailLabel}</Text>
        {(apartment.publishedReportCount ?? 0) > 0 ? (
          <Text style={styles.publishedReports}>
            {`공개 리포트 ${apartment.publishedReportCount}개`}
          </Text>
        ) : null}
      </View>
      <Ionicons color={MUTED_TEXT_COLOR} name="chevron-forward" size={20} />
    </Pressable>
  );
});
const styles = StyleSheet.create({
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    padding: 12,
    borderRadius: 12,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SURFACE_COLOR,
  },
  selected: { borderColor: PRIMARY_COLOR, backgroundColor: SOFT_GREEN_COLOR },
  thumb: { width: 56, height: 56, borderRadius: 12, resizeMode: 'cover' },
  main: { flex: 1, minWidth: 0, gap: 2 },
  name: { fontSize: 16, fontWeight: '700', color: '#011D4E' },
  description: { marginTop: 4, fontSize: 12, color: '#5E6A72' },
  price: { marginTop: 2, fontSize: 15, fontWeight: '700', color: DARK_GREEN_COLOR },
  publishedReports: { marginTop: 2, fontSize: 12, fontWeight: '700', color: PRIMARY_COLOR },
  pressed: { opacity: 0.6 },
});
