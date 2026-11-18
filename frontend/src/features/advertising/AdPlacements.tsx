import Ionicons from '@expo/vector-icons/Ionicons';
import { useRouter } from 'expo-router';
import { createContext, useContext, useState, type ReactNode } from 'react';
import {
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  useWindowDimensions,
  View,
} from 'react-native';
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
import { filterPartnerCards } from './partnerCards';
import { PartnerServiceSection } from './PartnerServiceSection';
import { partnerInquiryTarget } from './partnerInquiry';
import { ListingSection } from './ListingSection';
import { AdActionButton } from './AdRetryState';
import { listingModelsFromSponsored, listingNavigationTargets } from './listingModel';
import type { ListingLivePresentation } from './useListingFeedStatus';

export interface AdvertisingSource {
  candidates: readonly SponsoredContent[];
  ready: boolean;
  hiddenIds: readonly string[];
  policy: AdExposurePolicy | null;
  /** LIVE 지도/목록은 서로 다른 서버 정책과 후보를 소비한다. */
  placements?: Partial<
    Record<
      AdScreenContext['placement'],
      { candidates: readonly SponsoredContent[]; policy: AdExposurePolicy }
    >
  >;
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
export function useAdvertisingSource() {
  return useContext(SourceContext);
}
export function useSponsoredAds(context: AdScreenContext, override?: AdvertisingSource | null) {
  const inherited = useContext(SourceContext);
  const source = override === undefined ? inherited : override;
  const placement = source?.placements?.[context.placement];
  const ads =
    isCoreTrack || !source?.ready
      ? []
      : selectSponsoredContent(placement?.candidates ?? source.candidates, {
          ...context,
          hiddenIds: source.hiddenIds,
          shownAt: source.shownAt,
          now: source.now,
          policy: placement?.policy ?? source.policy,
        });
  return { ads, source: isCoreTrack ? null : source };
}
// 단지 상세의 실거래·리뷰 진입 줄(높이 36 + 간격 8)과 같은 높이에 겹치지 않도록 그만큼 올린다.
const DETAIL_ENTRY_ROW_SPACE = 44;
export function ContextualDetailAds({
  apartmentId,
  districtCode,
  reserveChatbotSpace = false,
  reserveEntryRowSpace = false,
  liveListings,
}: {
  apartmentId: number;
  districtCode: string | null;
  reserveChatbotSpace?: boolean;
  reserveEntryRowSpace?: boolean;
  liveListings?: ListingLivePresentation;
}) {
  const router = useRouter();
  const { ads, source } = useSponsoredAds({ placement: 'detail', apartmentId, districtCode });
  const [open, setOpen] = useState(false);
  const insets = useSafeAreaInsets();
  const { height, fontScale } = useWindowDimensions();
  // 짧은 화면에서는 기존 정보 말풍선과 하단 핵심 동작 위에 광고를 겹치지 않는다.
  // 진입 줄만큼 올릴 때는 그만큼 위 공간도 더 있어야 한다.
  const compactEntry =
    height - insets.top - insets.bottom <
      800 + (reserveEntryRowSpace ? DETAIL_ENTRY_ROW_SPACE : 0) || fontScale > 1.2;
  const partnerAds = filterPartnerCards(ads, 'ALL');
  const otherAds = ads.filter((ad) => ad.category !== 'SERVICE' && ad.category !== 'LISTING');
  const listingModels = liveListings ? liveListings.items : listingModelsFromSponsored(ads);
  const hasListings =
    listingModels.length > 0 ||
    liveListings?.mode === 'ERROR' ||
    (open && liveListings?.mode === 'LOADING') ||
    (liveListings?.mode === 'READY' && liveListings.hasMore);
  if (isCoreTrack || (!hasListings && (!source || otherAds.length + partnerAds.length === 0)))
    return null;
  const hasServices = partnerAds.length > 0;
  return (
    <>
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="이 단지의 중개 매물·제휴 광고 보기"
        onPress={() => setOpen(true)}
        style={[
          styles.entry,
          compactEntry
            ? [styles.entryCompact, { top: insets.top + 8 }]
            : {
                bottom:
                  Math.max(174, insets.bottom + 164) +
                  (reserveEntryRowSpace ? DETAIL_ENTRY_ROW_SPACE : 0),
                right: reserveChatbotSpace ? 110 : 14,
              },
        ]}
      >
        <GlassSurface tint="#FFFFFF" tintOpacity={0.76} radius={compactEntry ? 24 : 16} />
        {compactEntry ? (
          <>
            <Ionicons name="storefront-outline" color={DARK_GREEN_COLOR} size={18} />
            <Text style={styles.entryCompactLabel}>광고</Text>
          </>
        ) : (
          <>
            <AdDisclosure category={hasListings ? 'LISTING' : 'SERVICE'} />
            <View style={styles.entryCopy}>
              <Text numberOfLines={1} style={styles.entryText}>
                {hasListings ? '이 단지 매물' : '이사·인테리어'}
              </Text>
              {hasListings && hasServices && (
                <Text numberOfLines={1} style={styles.entryMeta}>
                  이사·인테리어
                </Text>
              )}
            </View>
            <Ionicons name="chevron-forward" color={DARK_GREEN_COLOR} size={17} />
          </>
        )}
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
              <Text style={styles.title}>중개·제휴 광고</Text>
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
            <ScrollView style={styles.scroll} contentContainerStyle={styles.cards}>
              {hasListings ? (
                <ListingSection
                  measurementLive={liveListings?.mode === 'READY'}
                  items={listingModels}
                  sponsoredAds={ads}
                  context={{ placement: 'DETAIL', apartmentId }}
                  hiddenIds={liveListings?.hiddenIds ?? source?.hiddenIds ?? []}
                  mode={liveListings?.mode ?? 'READY'}
                  onHide={liveListings?.hide ?? source?.hide}
                  onReport={source?.report}
                  onRetry={liveListings?.retry}
                  retrying={liveListings?.retrying}
                  onOpenListing={(item) => {
                    if (liveListings) {
                      const target = listingNavigationTargets(item);
                      if (
                        target &&
                        liveListings.items.some((row) => row.listingId === item.listingId)
                      ) {
                        setOpen(false);
                        router.push(target.listing);
                      }
                      return;
                    }
                    const ad = ads.find((value) => value.id === 'listing-' + item.listingId);
                    if (ad) source?.open(ad);
                  }}
                />
              ) : null}
              {liveListings?.hasMore ? (
                <AdActionButton
                  label="매물 더 보기"
                  accessibilityLabel="중개 매물 더 보기"
                  loading={liveListings.loadingMore}
                  onPress={liveListings.loadMore}
                  icon="chevron-down"
                />
              ) : null}
              {otherAds.map((ad) => (
                <SponsoredCard
                  key={ad.id}
                  ad={ad}
                  onHide={async () => {
                    if (!source) throw new Error('광고를 확인하지 못했습니다.');
                    await source.hide(ad.id);
                  }}
                  onReport={source!.report}
                  onOpen={() => source?.open(ad)}
                />
              ))}
              {hasServices && (
                <PartnerServiceSection
                  key={apartmentId}
                  ads={partnerAds}
                  onHide={source!.hide}
                  onReport={source!.report}
                  onOpen={(ad) => {
                    const target = partnerInquiryTarget(ad, { placement: 'detail', districtCode });
                    if (target) {
                      setOpen(false);
                      router.push({
                        pathname: '/(app)/partner-inquiry/[id]',
                        params: {
                          id: String(target.profileId),
                          kind: target.kind,
                          district: target.initialDistrict,
                        },
                      });
                    } else source?.open(ad);
                  }}
                />
              )}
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
    minHeight: 52,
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
  entryCompact: {
    left: 76,
    width: 48,
    height: 48,
    minHeight: 48,
    flexDirection: 'column',
    justifyContent: 'center',
    gap: 0,
    paddingHorizontal: 0,
    borderRadius: 24,
  },
  entryCompactLabel: { fontSize: 10, lineHeight: 14, color: LABEL_COLOR },
  entryCopy: { flex: 1, minWidth: 0 },
  entryText: {
    color: DARK_GREEN_COLOR,
    fontSize: 12,
    lineHeight: 18,
    fontFamily: TAB_LABEL_FONT_BOLD,
  },
  entryMeta: { color: LABEL_COLOR, fontSize: 11, lineHeight: 16 },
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
  scroll: { flexShrink: 1 },
  cards: { gap: 14, paddingBottom: 12 },
});
