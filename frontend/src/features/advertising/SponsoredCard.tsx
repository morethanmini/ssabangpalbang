import Ionicons from '@expo/vector-icons/Ionicons';
import { useState } from 'react';
import {
  ActivityIndicator,
  Image,
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { TAB_LABEL_FONT_BOLD, TAB_LABEL_FONT_SEMIBOLD } from '@/components/TabIcon';

import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  ERROR_COLOR,
  LABEL_COLOR,
  MODAL_SCRIM_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SOFT_BACKGROUND_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import type { AdCategory, AdReportReason, SponsoredContent } from './adModel';
import { useAdPhotos } from './useAdPhotos';
import { useAdMetrics } from '@/features/metrics/useAdMetrics';

const CATEGORIES: Record<AdCategory, { label: string; icon: keyof typeof Ionicons.glyphMap }> = {
  PRESALE: { label: '분양 안내', icon: 'business-outline' },
  SERVICE: { label: '이사·인테리어', icon: 'home-outline' },
  LISTING: { label: '중개 매물', icon: 'key-outline' },
};
const REPORT_REASONS: { value: AdReportReason; label: string }[] = [
  { value: 'MISLEADING', label: '잘못되거나 과장된 정보예요' },
  { value: 'INAPPROPRIATE', label: '부적절한 내용이 있어요' },
  { value: 'WRONG_REGION', label: '지역이나 단지 정보가 달라요' },
  { value: 'OTHER', label: '그 밖의 문제가 있어요' },
];

export function AdDisclosure({ category }: { category: AdCategory }) {
  return (
    <View style={styles.disclosure}>
      <Text style={styles.disclosureText}>{category === 'SERVICE' ? '광고 · 제휴' : '광고'}</Text>
    </View>
  );
}

/** Mapbox MarkerView 내부에서 재사용. 일반 아파트 가격 마커와 다른 광고 배지를 유지한다. */
export function SponsoredMarker({
  ad,
  selected,
  onPress,
}: {
  ad: SponsoredContent;
  selected?: boolean;
  onPress: () => void;
}) {
  const { ref: measurementRef, click: measureClick } = useAdMetrics(ad, 'MAP');
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={`광고, ${ad.title}, ${ad.advertiserName}`}
      accessibilityState={{ selected }}
      ref={measurementRef}
      onPress={()=>{measureClick();onPress();}}
      style={[styles.marker, selected && styles.markerSelected]}
    >
      <View style={[styles.markerBadge, selected && styles.markerBadgeSelected]}>
        <Text style={[styles.markerBadgeText, selected && styles.markerBadgeTextSelected]}>
          광고
        </Text>
      </View>
      <Text numberOfLines={1} style={[styles.markerTitle, selected && styles.markerTitleSelected]}>
        {ad.title}
      </Text>
    </Pressable>
  );
}

export interface SponsoredCardProps {
  ad: Pick<
    SponsoredContent,
    | 'id'
    | 'category'
    | 'advertiserName'
    | 'title'
    | 'description'
    | 'actionLabel'
    | 'imageUri'
    | 'imageSource'
    | 'photos'
    | 'representativePhotoId'
    | 'serviceType'
    | 'measurementSource'
  >;
  /** Structured asking-price cards must not truncate significant money digits. */
  titleLines?: number;
  metricPlacement?: 'MAP' | 'LIST' | 'DETAIL';
  measurementLive?: boolean;
  descriptionLines?: number;
  compact?: boolean;
  /** 선택 카드만 닫는다. 광고 숨김 설정과는 별개의 지도 탐색 동작. */
  onDismiss?: () => void;
  onOpen: () => void;
  onHide: () => Promise<void>;
  /** 실제 신고 API 성공 시에만 resolve. 없으면 성공을 꾸며내지 말고 호출부에서 연결한다. */
  onReport: (request: { contentId: string; reason: AdReportReason }) => Promise<void>;
}

export function SponsoredCard({
  ad,
  titleLines = 2,
  descriptionLines,
  compact = false,
  metricPlacement = 'DETAIL',
  measurementLive = false,
  onDismiss,
  onOpen,
  onHide,
  onReport,
}: SponsoredCardProps) {
  const insets = useSafeAreaInsets();
  const [sheet, setSheet] = useState<'options' | 'report' | null>(null);
  const { ref: measurementRef, click: measureClick } = useAdMetrics(
    { ...ad, ...(measurementLive ? { measurementSource: 'LIVE' as const } : {}) },
    metricPlacement,
    sheet !== null,
  );
  const [reason, setReason] = useState<AdReportReason | null>(null);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [failedImageKey, setFailedImageKey] = useState<string | null>(null);
  const photos = useAdPhotos(ad.photos);
  const photo = photos.find((item) => item.id === ad.representativePhotoId) ?? photos[0];
  const imageSource = photo
    ? { uri: photo.url }
    : (ad.imageSource ?? (ad.imageUri ? { uri: ad.imageUri } : undefined));
  const imageKey = imageSource === undefined ? null : JSON.stringify(imageSource);
  const category = CATEGORIES[ad.category];
  const close = () => {
    if (!pending) {
      setSheet(null);
      setError(null);
      setReason(null);
    }
  };
  const hide = async () => {
    if (pending) return;
    setPending(true);
    setError(null);
    try {
      await onHide();
      setSheet(null);
    } catch {
      setError('광고를 숨기지 못했어요. 다시 시도해 주세요.');
    } finally {
      setPending(false);
    }
  };
  const report = async () => {
    if (!reason || pending) return;
    setPending(true);
    setError(null);
    try {
      await onReport({ contentId: ad.id, reason });
      setSheet(null);
      setReason(null);
      setNotice('신고를 보냈어요. 내용을 확인할게요.');
    } catch {
      setError('신고를 보내지 못했어요. 다시 시도해 주세요.');
    } finally {
      setPending(false);
    }
  };

  return (
    <View ref={measurementRef} style={[styles.card, compact && styles.cardCompact]}>
      <View style={styles.header}>
        <AdDisclosure category={ad.category} />
        <Text numberOfLines={1} style={styles.advertiser}>
          {ad.advertiserName}
        </Text>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel={`${ad.title} 광고 메뉴`}
          hitSlop={4}
          onPress={() => {
            setNotice(null);
            setSheet('options');
          }}
          style={styles.more}
        >
          <Ionicons name="ellipsis-horizontal" size={20} color={LABEL_COLOR} />
        </Pressable>
        {onDismiss && (
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="선택 광고 닫고 아파트 목록 보기"
            onPress={onDismiss}
            style={styles.more}
          >
            <Ionicons name="close" size={20} color={LABEL_COLOR} />
          </Pressable>
        )}
      </View>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel={`${category.label}, ${ad.title}, ${ad.actionLabel}`}
        onPress={()=>{measureClick();onOpen();}}
        style={({ pressed }) => [
          styles.body,
          compact && styles.bodyCompact,
          pressed && styles.pressed,
        ]}
      >
        <View style={[styles.art, compact && styles.artCompact]}>
          {imageKey !== null && imageKey !== failedImageKey ? (
            <Image
              source={imageSource}
              style={StyleSheet.absoluteFill}
              resizeMode="cover"
              onError={() => setFailedImageKey(imageKey)}
              accessibilityIgnoresInvertColors
            />
          ) : (
            <Ionicons name={category.icon} size={compact ? 27 : 38} color={PRIMARY_COLOR} />
          )}
        </View>
        <View style={styles.copy}>
          {!compact && <Text style={styles.eyebrow}>{category.label}</Text>}
          <Text numberOfLines={titleLines} style={[styles.title, compact && styles.titleCompact]}>
            {ad.title}
          </Text>
          <Text
            numberOfLines={descriptionLines ?? (compact ? 1 : 3)}
            style={[styles.description, compact && styles.descriptionCompact]}
          >
            {ad.description}
          </Text>
          <View style={[styles.cta, compact && styles.ctaCompact]}>
            <Text style={styles.ctaText}>{ad.actionLabel}</Text>
            <Ionicons name="arrow-forward" size={15} color={DARK_GREEN_COLOR} />
          </View>
        </View>
      </Pressable>
      {notice && (
        <Text accessibilityLiveRegion="polite" style={styles.notice}>
          {notice}
        </Text>
      )}
      <Modal
        visible={sheet !== null}
        transparent
        animationType="fade"
        statusBarTranslucent
        onRequestClose={close}
      >
        <View style={styles.modalRoot}>
          <Pressable
            accessibilityLabel="광고 메뉴 닫기"
            disabled={pending}
            onPress={close}
            style={styles.scrim}
          />
          <View
            accessibilityViewIsModal
            style={[styles.sheet, { paddingBottom: Math.max(24, insets.bottom + 12) }]}
          >
            <View style={styles.handle} />
            <View style={styles.sheetHeading}>
              <Text style={styles.sheetTitle}>
                {sheet === 'report' ? '어떤 문제가 있나요?' : '광고 안내'}
              </Text>
              <Pressable
                accessibilityLabel="광고 메뉴 닫기"
                accessibilityRole="button"
                disabled={pending}
                onPress={close}
                style={styles.more}
              >
                <Ionicons name="close" size={22} color={DARK_GREEN_COLOR} />
              </Pressable>
            </View>
            <ScrollView style={styles.sheetScroll} contentContainerStyle={styles.sheetContent}>
              <Text style={styles.sheetDescription}>
                {sheet === 'report'
                  ? '해당하는 이유를 선택해 주세요.'
                  : `${ad.advertiserName}에서 제공하는 유료 광고예요. 일반 단지 정보와 실거래 정보는 광고와 별도로 표시해요.`}
              </Text>
              {sheet === 'options' ? (
                <>
                  <MenuRow
                    icon="eye-off-outline"
                    title="이 광고 숨기기"
                    detail="이 광고를 목록에서 숨겨요"
                    disabled={pending}
                    onPress={() => void hide()}
                  />
                  <MenuRow
                    icon="flag-outline"
                    title="광고 신고하기"
                    detail="잘못된 정보나 불편한 내용을 알려 주세요"
                    disabled={pending}
                    onPress={() => setSheet('report')}
                  />
                </>
              ) : (
                REPORT_REASONS.map((item) => (
                  <Pressable
                    key={item.value}
                    accessibilityRole="radio"
                    accessibilityState={{ checked: reason === item.value, disabled: pending }}
                    disabled={pending}
                    onPress={() => setReason(item.value)}
                    style={[styles.reason, reason === item.value && styles.reasonSelected]}
                  >
                    <Ionicons
                      name={reason === item.value ? 'radio-button-on' : 'radio-button-off'}
                      color={reason === item.value ? PRIMARY_COLOR : MUTED_TEXT_COLOR}
                      size={22}
                    />
                    <Text style={styles.reasonText}>{item.label}</Text>
                  </Pressable>
                ))
              )}
              {error && (
                <Text accessibilityLiveRegion="polite" style={styles.error}>
                  {error}
                </Text>
              )}
              {sheet === 'report' && (
                <Pressable
                  accessibilityRole="button"
                  accessibilityState={{ disabled: !reason || pending }}
                  disabled={!reason || pending}
                  onPress={() => void report()}
                  style={[styles.submit, (!reason || pending) && styles.disabled]}
                >
                  {pending ? (
                    <ActivityIndicator color={SURFACE_COLOR} />
                  ) : (
                    <Text style={styles.submitText}>신고 보내기</Text>
                  )}
                </Pressable>
              )}
              {pending && sheet === 'options' && <ActivityIndicator color={PRIMARY_COLOR} />}
            </ScrollView>
          </View>
        </View>
      </Modal>
    </View>
  );
}

function MenuRow({
  icon,
  title,
  detail,
  onPress,
  disabled,
}: {
  icon: keyof typeof Ionicons.glyphMap;
  title: string;
  detail: string;
  onPress: () => void;
  disabled: boolean;
}) {
  return (
    <Pressable
      accessibilityRole="button"
      disabled={disabled}
      onPress={onPress}
      style={({ pressed }) => [styles.menuRow, pressed && styles.pressed]}
    >
      <View style={styles.menuIcon}>
        <Ionicons name={icon} size={21} color={DARK_GREEN_COLOR} />
      </View>
      <View style={styles.copy}>
        <Text style={styles.menuTitle}>{title}</Text>
        <Text style={styles.menuDetail}>{detail}</Text>
      </View>
      <Ionicons name="chevron-forward" size={18} color={MUTED_TEXT_COLOR} />
    </Pressable>
  );
}

const styles = StyleSheet.create({
  card: {
    backgroundColor: SURFACE_COLOR,
    borderColor: BORDER_COLOR,
    borderWidth: 1,
    borderRadius: 16,
    overflow: 'hidden',
  },
  cardCompact: { borderRadius: 12 },
  header: {
    paddingLeft: 12,
    paddingRight: 6,
    minHeight: 36,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  disclosure: {
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    paddingHorizontal: 5,
    paddingVertical: 2,
    borderRadius: 4,
    backgroundColor: SOFT_BACKGROUND_COLOR,
  },
  disclosureText: { fontSize: 11, fontWeight: '700', color: LABEL_COLOR },
  advertiser: { flex: 1, color: LABEL_COLOR, fontSize: 11 },
  more: { width: 44, height: 44, alignItems: 'center', justifyContent: 'center', borderRadius: 22 },
  body: { padding: 14, paddingTop: 0, gap: 12 },
  bodyCompact: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    paddingHorizontal: 12,
    paddingBottom: 12,
  },
  art: {
    height: 150,
    backgroundColor: SOFT_GREEN_COLOR,
    borderRadius: 12,
    alignItems: 'center',
    justifyContent: 'center',
    overflow: 'hidden',
  },
  artCompact: { width: 56, height: 56, flexShrink: 0 },
  copy: { flex: 1, minWidth: 0 },
  eyebrow: { color: PRIMARY_COLOR, fontSize: 11, fontWeight: '700', marginBottom: 4 },
  title: {
    color: DARK_GREEN_COLOR,
    fontSize: 16,
    fontFamily: TAB_LABEL_FONT_BOLD,
    letterSpacing: -0.5,
    lineHeight: 24,
  },
  titleCompact: { color: '#011D4E', lineHeight: 22 },
  description: { fontSize: 13, lineHeight: 20, color: LABEL_COLOR, marginTop: 5 },
  descriptionCompact: { fontSize: 12, lineHeight: 18, color: '#5E6A72', marginTop: 4 },
  cta: { flexDirection: 'row', alignItems: 'center', gap: 5, marginTop: 10 },
  ctaCompact: { marginTop: 6 },
  ctaText: { fontSize: 12, fontFamily: TAB_LABEL_FONT_SEMIBOLD, color: DARK_GREEN_COLOR },
  notice: { padding: 16, paddingTop: 0, color: PRIMARY_COLOR, fontSize: 13, lineHeight: 20 },
  pressed: { opacity: 0.72 },
  marker: {
    maxWidth: 164,
    flexDirection: 'row',
    gap: 6,
    alignItems: 'center',
    padding: 5,
    paddingRight: 10,
    backgroundColor: SURFACE_COLOR,
    borderColor: PRIMARY_COLOR,
    borderWidth: 1.5,
    borderRadius: 12,
    boxShadow: '0 3px 10px rgba(16,39,30,0.12)',
  },
  markerSelected: { backgroundColor: DARK_GREEN_COLOR, borderColor: DARK_GREEN_COLOR },
  markerBadge: {
    backgroundColor: SOFT_GREEN_COLOR,
    borderRadius: 7,
    paddingHorizontal: 6,
    paddingVertical: 4,
  },
  markerBadgeSelected: { backgroundColor: PRIMARY_COLOR },
  markerBadgeText: { color: DARK_GREEN_COLOR, fontSize: 10, fontWeight: '800' },
  markerBadgeTextSelected: { color: SURFACE_COLOR },
  markerTitle: { color: DARK_GREEN_COLOR, fontSize: 12, fontWeight: '700', flexShrink: 1 },
  markerTitleSelected: { color: SURFACE_COLOR },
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
    maxHeight: '85%',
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
  sheetHeading: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  sheetTitle: {
    flex: 1,
    color: DARK_GREEN_COLOR,
    fontSize: 20,
    fontWeight: '800',
    letterSpacing: -0.5,
  },
  sheetDescription: { color: LABEL_COLOR, fontSize: 13, lineHeight: 21, marginBottom: 13 },
  sheetScroll: { flexShrink: 1 },
  sheetContent: { paddingBottom: 4 },
  menuRow: {
    minHeight: 76,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    borderTopWidth: 1,
    borderColor: BORDER_COLOR,
  },
  menuIcon: {
    width: 42,
    height: 42,
    borderRadius: 14,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: SOFT_GREEN_COLOR,
  },
  menuTitle: { color: DARK_GREEN_COLOR, fontSize: 15, fontWeight: '700' },
  menuDetail: { marginTop: 4, color: LABEL_COLOR, fontSize: 12, lineHeight: 18 },
  reason: {
    flexDirection: 'row',
    gap: 10,
    alignItems: 'center',
    padding: 14,
    borderRadius: 15,
    borderColor: BORDER_COLOR,
    borderWidth: 1,
    marginTop: 8,
  },
  reasonSelected: { borderColor: PRIMARY_COLOR, backgroundColor: SOFT_GREEN_COLOR },
  reasonText: { flex: 1, color: TEXT_COLOR, fontSize: 14, lineHeight: 21 },
  submit: {
    backgroundColor: DARK_GREEN_COLOR,
    minHeight: 50,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 16,
    marginTop: 20,
  },
  disabled: { opacity: 0.42 },
  submitText: { color: SURFACE_COLOR, fontSize: 15, fontWeight: '700' },
  error: { color: ERROR_COLOR, fontSize: 13, lineHeight: 20, marginTop: 12 },
});
