import Ionicons from '@expo/vector-icons/Ionicons';
import { useState } from 'react';
import {
  Image,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
  type ImageSourcePropType,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { GlassIconButton } from '@/components/GlassIconButton';
import { TAB_LABEL_FONT_BOLD, TAB_LABEL_FONT_SEMIBOLD } from '@/components/TabIcon';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  LABEL_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import {
  formatListingPrice,
  normalizeListingCard,
  type ListingCardModel,
  type ListingDetailMedia,
} from './listingModel';
import { AdPhotoGallery, type AdImageSource } from './AdPhotoGallery';
export function ListingDetailScene({
  item,
  media,
  imageSource,
  photoRevision,
  onBack,
  onRequestInquiry,
}: {
  item: ListingCardModel;
  media?: ListingDetailMedia;
  imageSource?: AdImageSource;
  photoRevision?: number;
  onBack: () => void;
  onRequestInquiry?: () => void;
}) {
  const insets = useSafeAreaInsets(),
    row = normalizeListingCard(item);
  if (!row) return null;
  return (
    <ScrollView
      style={styles.root}
      contentContainerStyle={[
        styles.content,
        { paddingTop: insets.top + 14, paddingBottom: Math.max(30, insets.bottom + 20) },
      ]}
    >
      <View style={styles.header}>
        <GlassIconButton accessibilityLabel="매물 목록으로 돌아가기" onPress={onBack}>
          <Ionicons name="chevron-back" size={24} color={DARK_GREEN_COLOR} />
        </GlassIconButton>
        <Text style={styles.headerTitle}>매물 정보</Text>
        <View style={styles.badge}>
          <Text style={styles.badgeText}>광고 · 호가</Text>
        </View>
      </View>
      <ListingDetailPhotos
        key={JSON.stringify([row.listingId, photoRevision, media])}
        media={media}
        imageSource={imageSource}
        name={row.apartmentName}
      />
      <View style={styles.summary}>
        <Text style={styles.eyebrow}>중개 매물 광고</Text>
        <Text style={styles.name}>{row.apartmentName}</Text>
        <Text style={styles.title}>{row.title}</Text>
        <Text style={styles.price}>{formatListingPrice(row)}</Text>
      </View>
      <View style={styles.facts}>
        {[
          ['전용면적', row.exclusiveArea + '㎡'],
          ['층 정보', row.floorDescription],
          ['입주', row.moveInDescription],
        ].map(([label, value]) => (
          <View key={label} style={styles.fact}>
            <Text style={styles.label}>{label}</Text>
            <Text style={styles.value}>{value}</Text>
          </View>
        ))}
      </View>
      <View style={styles.office}>
        <Ionicons name="storefront-outline" size={23} color={DARK_GREEN_COLOR} />
        <View style={styles.officeCopy}>
          <Text style={styles.label}>정보 제공 중개업소</Text>
          <Text style={styles.officeName}>{row.officeName}</Text>
        </View>
      </View>
      {onRequestInquiry ? (
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="중개사에게 문의"
          onPress={onRequestInquiry}
          style={({ pressed }) => [styles.inquiryButton, pressed && styles.pressed]}
        >
          <Ionicons name="chatbubble-ellipses-outline" size={20} color={SURFACE_COLOR} />
          <Text style={styles.inquiryButtonText}>중개사에게 문의</Text>
        </Pressable>
      ) : null}
      <View style={styles.notice}>
        <Ionicons name="information-circle-outline" size={19} color={DARK_GREEN_COLOR} />
        <Text style={styles.noticeText}>
          호가는 실제 거래금액과 다를 수 있어요. 사진·표시 정보와 거래 조건은 별도 확인이 필요해요.
        </Text>
      </View>
    </ScrollView>
  );
}
function ListingDetailPhotos({
  media,
  name,
  imageSource,
}: {
  media?: ListingDetailMedia;
  name: string;
  imageSource?: AdImageSource;
}) {
  if (media?.photos != null && (!Array.isArray(media.photos) || media.photos.length > 0))
    return (
      <AdPhotoGallery
        swipe
        imageSource={imageSource}
        photos={media.photos}
        representativeId={media.representativePhotoId}
        accessibilityLabel={`${name} 매물`}
      />
    );
  const source = media?.imageSource ?? (media?.imageUri ? { uri: media.imageUri } : undefined);
  return source ? <SingleListingPhoto source={source} name={name} /> : null;
}
function SingleListingPhoto({ source, name }: { source: ImageSourcePropType; name: string }) {
  const [failed, setFailed] = useState(false);
  if (failed)
    return (
      <View style={styles.photoFallback}>
        <Ionicons name="image-outline" size={20} color={LABEL_COLOR} />
        <Text style={styles.label}>사진을 불러올 수 없어요</Text>
      </View>
    );
  return (
    <Image
      source={source}
      style={styles.photo}
      resizeMode="cover"
      accessibilityLabel={`${name} 매물 사진`}
      accessibilityIgnoresInvertColors
      onError={() => setFailed(true)}
    />
  );
}
const styles = StyleSheet.create({
  root: { flex: 1, backgroundColor: SURFACE_COLOR },
  content: { paddingHorizontal: 22, gap: 22 },
  photo: { height: 190, width: '100%', borderRadius: 16, backgroundColor: SOFT_GREEN_COLOR },
  photoFallback: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    padding: 12,
    backgroundColor: SOFT_GREEN_COLOR,
    borderRadius: 12,
  },
  header: { flexDirection: 'row', alignItems: 'center', gap: 12, flexWrap: 'wrap' },
  headerTitle: { flex: 1, fontSize: 15, color: DARK_GREEN_COLOR, fontFamily: TAB_LABEL_FONT_BOLD },
  badge: {
    paddingHorizontal: 10,
    paddingVertical: 6,
    backgroundColor: SOFT_GREEN_COLOR,
    borderRadius: 12,
  },
  badgeText: { fontSize: 11, color: DARK_GREEN_COLOR },
  summary: { paddingTop: 12, gap: 10 },
  eyebrow: { fontSize: 12, color: LABEL_COLOR },
  name: { fontSize: 23, lineHeight: 32, color: DARK_GREEN_COLOR, fontFamily: TAB_LABEL_FONT_BOLD },
  title: { fontSize: 14, lineHeight: 22, color: LABEL_COLOR },
  price: { fontSize: 29, lineHeight: 40, color: DARK_GREEN_COLOR, fontFamily: TAB_LABEL_FONT_BOLD },
  facts: { borderWidth: 1, borderColor: BORDER_COLOR, borderRadius: 22, padding: 18, gap: 18 },
  fact: { flexDirection: 'row', alignItems: 'flex-start', gap: 20 },
  label: { fontSize: 12, lineHeight: 20, color: LABEL_COLOR },
  value: {
    flex: 1,
    textAlign: 'right',
    fontSize: 14,
    lineHeight: 22,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_SEMIBOLD,
  },
  office: { flexDirection: 'row', alignItems: 'center', gap: 12 },
  officeCopy: { flex: 1, gap: 4 },
  inquiryButton: {
    minHeight: 52,
    borderRadius: 16,
    backgroundColor: DARK_GREEN_COLOR,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: 18,
    gap: 8,
  },
  inquiryButtonText: { fontSize: 16, color: SURFACE_COLOR, fontFamily: TAB_LABEL_FONT_SEMIBOLD },
  pressed: { opacity: 0.78 },
  officeName: {
    fontSize: 15,
    lineHeight: 22,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_SEMIBOLD,
  },
  notice: {
    flexDirection: 'row',
    alignItems: 'flex-start',
    gap: 8,
    backgroundColor: SOFT_GREEN_COLOR,
    padding: 15,
    borderRadius: 18,
  },
  noticeText: { flex: 1, fontSize: 12, lineHeight: 20, color: DARK_GREEN_COLOR },
});
