import Ionicons from '@expo/vector-icons/Ionicons';
import { createContext, useContext, useState, type ReactNode } from 'react';
import { Modal, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { GlassSurface } from '@/components/GlassSurface';
import { TAB_LABEL_FONT_BOLD } from '@/components/TabIcon';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  LABEL_COLOR,
  MODAL_SCRIM_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import {
  selectSponsoredContent,
  type AdExposurePolicy,
  type AdReportReason,
  type AdScreenContext,
  type SponsoredContent,
} from './adModel';
import { AdDisclosure, SponsoredCard } from './SponsoredCard';
import { isCoreTrack } from '@/lib/releaseTrack';

export interface AdvertisingSource {
  candidates: readonly SponsoredContent[];
  ready: boolean;
  hiddenIds: readonly string[];
  policy: AdExposurePolicy | null;
  listGap: number | null;
  shownAt: Readonly<Record<string, number>>;
  /** 조회·기간 경계·재노출 시 갱신하는 시각. 서버 어댑터가 만료 시 재발행해야 한다. */
  now: number;
  hide: (id: string) => Promise<void>;
  report: (request: { contentId: string; reason: AdReportReason }) => Promise<void>;
  open: (ad: SponsoredContent) => void;
}
const SourceContext = createContext<AdvertisingSource | null>(null);
/** 서버 어댑터 연결 전에는 기본값 null. 개발 fixture는 미리보기에서만 주입한다. */
export function AdvertisingProvider({
  source,
  children,
}: {
  source: AdvertisingSource;
  children: ReactNode;
}) {
  return <SourceContext.Provider value={source}>{children}</SourceContext.Provider>;
}
export function useSponsoredAds(context: AdScreenContext) {
  const source = useContext(SourceContext);
  const ads =
    isCoreTrack || !source?.ready
      ? []
      : selectSponsoredContent(source.candidates, {
          ...context,
          hiddenIds: source.hiddenIds,
          shownAt: source.shownAt,
          now: source.now,
          policy: source.policy,
        });
  return { ads, source: isCoreTrack ? null : source };
}
export function ContextualDetailAds({
  apartmentId,
  districtCode,
  reserveChatbotSpace = false,
}: {
  apartmentId: number;
  districtCode: string | null;
  reserveChatbotSpace?: boolean;
}) {
  const { ads, source } = useSponsoredAds({ placement: 'detail', apartmentId, districtCode });
  const [open, setOpen] = useState(false);
  const insets = useSafeAreaInsets();
  if (!source || ads.length === 0) return null;
  const hasListings = ads.some((ad) => ad.category === 'LISTING');
  const hasServices = ads.some((ad) => ad.category === 'SERVICE');
  return (
    <>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="이 단지의 중개 매물·제휴 광고 보기"
        onPress={() => setOpen(true)}
        style={[
          styles.entry,
          { bottom: Math.max(174, insets.bottom + 164), right: reserveChatbotSpace ? 110 : 14 },
        ]}
      >
        <GlassSurface tint="#FFFFFF" tintOpacity={0.76} radius={16} />
        <AdDisclosure category="LISTING" />
        <Text numberOfLines={1} style={styles.entryText}>
          {[hasListings && '이 단지 매물', hasServices && '이사·인테리어']
            .filter(Boolean)
            .join(' · ')}
        </Text>
        <Ionicons name="chevron-forward" color={DARK_GREEN_COLOR} size={17} />
      </Pressable>
      <Modal
        visible={open}
        transparent
        animationType="slide"
        statusBarTranslucent
        onRequestClose={() => setOpen(false)}
      >
        <View style={styles.modal}>
          <Pressable
            accessibilityLabel="단지 광고 닫기"
            style={styles.scrim}
            onPress={() => setOpen(false)}
          />
          <View
            accessibilityViewIsModal
            style={[styles.sheet, { paddingBottom: Math.max(24, insets.bottom + 12) }]}
          >
            <View style={styles.handle} />
            <View style={styles.heading}>
              <Text style={styles.title}>이 단지, 더 알아보기</Text>
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="단지 광고 닫기"
                onPress={() => setOpen(false)}
                style={styles.close}
              >
                <Ionicons name="close" size={23} color={DARK_GREEN_COLOR} />
              </Pressable>
            </View>
            <Text style={styles.note}>중개 매물·제휴 광고예요. 단지 실거래 정보와는 별개예요.</Text>
            <ScrollView contentContainerStyle={styles.cards}>
              {ads.map((ad) => (
                <SponsoredCard
                  key={ad.id}
                  ad={ad}
                  compact={ad.category === 'SERVICE'}
                  onHide={() => source.hide(ad.id)}
                  onReport={source.report}
                  onOpen={() => source.open(ad)}
                />
              ))}
            </ScrollView>
          </View>
        </View>
      </Modal>
    </>
  );
}
const styles = StyleSheet.create({
  entry: {
    position: 'absolute',
    left: 14,
    right: 14,
    minHeight: 48,
    zIndex: 22,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    paddingHorizontal: 14,
    borderRadius: 16,
    overflow: 'hidden',
    borderWidth: 1,
    borderColor: 'rgba(255,255,255,0.7)',
  },
  entryText: { flex: 1, color: DARK_GREEN_COLOR, fontSize: 12, fontFamily: TAB_LABEL_FONT_BOLD },
  modal: { flex: 1, justifyContent: 'flex-end' },
  scrim: {
    position: 'absolute',
    top: 0,
    left: 0,
    right: 0,
    bottom: 0,
    backgroundColor: MODAL_SCRIM_COLOR,
  },
  sheet: {
    maxHeight: '82%',
    borderTopLeftRadius: 28,
    borderTopRightRadius: 28,
    paddingHorizontal: 18,
    paddingTop: 12,
    backgroundColor: SURFACE_COLOR,
  },
  handle: {
    alignSelf: 'center',
    width: 40,
    height: 5,
    borderRadius: 3,
    backgroundColor: BORDER_COLOR,
    marginBottom: 8,
  },
  heading: { flexDirection: 'row', alignItems: 'center' },
  title: { flex: 1, fontSize: 20, color: DARK_GREEN_COLOR, fontFamily: TAB_LABEL_FONT_BOLD },
  close: { width: 44, height: 44, alignItems: 'center', justifyContent: 'center' },
  note: { color: LABEL_COLOR, fontSize: 12, lineHeight: 18, marginBottom: 14 },
  cards: { gap: 14, paddingBottom: 12 },
});
