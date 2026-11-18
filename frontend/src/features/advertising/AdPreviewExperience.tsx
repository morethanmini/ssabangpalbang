import Ionicons from '@expo/vector-icons/Ionicons';
import { useMemo, useState, useSyncExternalStore, useEffect } from 'react';
import { Image, Pressable, ScrollView, StyleSheet, Text, TextInput, View } from 'react-native';
import { GlassIconButton } from '@/components/GlassIconButton';
import { GlassTabBarBackground } from '@/components/GlassTabBarBackground';
import { FloatingTabBar } from '@/components/FloatingTabBar';
import { SheetHandleIconBadge } from '@/components/SheetHandleIconBadge';
import { TAB_LABEL_FONT_BOLD } from '@/components/TabIcon';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  LABEL_COLOR,
  MUTED_TEXT_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import { ApartmentDetailScene } from '@/features/apartment/components/detail/ApartmentDetailScene';
import type { ApartmentDetail } from '@/features/apartment/api/apartmentDetail';
import { ApartmentListCard, type ApartmentListRow } from '@/features/map/ApartmentListCard';
import { AdvertisingProvider, type AdvertisingSource } from './AdPlacements';
import { SponsoredCard, SponsoredMarker } from './SponsoredCard';
import { ListingDetailScene } from './ListingDetailScene';
import { PresaleDetailScene } from './PresaleDetailScene';
import { buildPresaleDetail, type PresaleDetailModel } from './presaleDetail';
import { buildListingDetailPresentation, type ListingCardModel } from './listingModel';
import {
  createAdVisibilitySession,
  insertSponsoredRows,
  selectSponsoredContent,
  type SponsoredContent,
} from './adModel';

/** 예시 데이터는 개발 화면에만 주입한다. 실제 지도/목록/단지 컴포넌트를 실행한다. */
const LAYOUT = require('../../../assets/images/apartments/raemian-oksu-riverzen-layout.png');
const PRICE_MARKER = require('../../../assets/images/map/apartment-price-marker.png');
const BOUNDS = { ne: [127.03, 37.55], sw: [127.0, 37.53] };
const LISTING_EXAMPLES: ListingCardModel[] = [
  {
    listingId: 411,
    apartmentId: 1,
    apartmentName: '래미안 옥수리버젠',
    title: '채광 좋은 거실 · 예시 매물',
    officeName: '옥수 예시 공인중개사사무소',
    priceType: 'ASKING',
    tradeType: 'SALE',
    price: { saleWon: '1450000000' },
    exclusiveArea: '84.95',
    floorDescription: '중층 / 20층',
    moveInDescription: '입주일 협의',
    confirmedOn: '2026-10-20',
    location: { longitude: 127.015, latitude: 37.54 },
  },
  {
    listingId: 412,
    apartmentId: 1,
    apartmentName: '래미안 옥수리버젠',
    title: '가족을 위한 전세 · 예시 매물',
    officeName: '옥수 예시 공인중개사사무소',
    priceType: 'ASKING',
    tradeType: 'JEONSE',
    price: { depositWon: '750000000' },
    exclusiveArea: '84.95',
    floorDescription: '고층 / 20층',
    moveInDescription: '12월 협의',
    confirmedOn: '2026-10-21',
    location: { longitude: 127.015, latitude: 37.54 },
  },
  {
    listingId: 413,
    apartmentId: 1,
    apartmentName: '래미안 옥수리버젠',
    title: '둘이 살기 좋은 공간 · 예시 매물',
    officeName: '옥수 예시 공인중개사사무소',
    priceType: 'ASKING',
    tradeType: 'MONTHLY_RENT',
    price: { depositWon: '100000000', monthlyRentWon: '1800000' },
    exclusiveArea: '59.9',
    floorDescription: '저층 / 20층',
    moveInDescription: '입주일 협의',
    confirmedOn: '2026-10-22',
    location: { longitude: 127.015, latitude: 37.54 },
  },
];
const EXAMPLES: SponsoredContent[] = [
  {
    id: 'presale-12',
    presale: {
      campaignId: 12,
      siteName: '옥수 리버파크 · 예시',
      address: '서울특별시 성동구 옥수동 · 예시 위치',
      supply: { totalUnits: 240, availableUnits: 12, asOf: '2026-10-27', source: '예시 모집 공고' },
      price: {
        minWon: '1450000000',
        maxWon: '1600000000',
        basis: '전용 84㎡ · 예시 가격',
        asOf: '2026-10-27',
        source: '예시 모집 공고',
      },
      officialUrl: null,
      officialLinkReviewed: false,
    },
    photos: [
      { id: 'layout', url: 'https://fixtures.example.test/layout.png' },
      { id: 'layout-two', url: 'https://fixtures.example.test/layout-two.png' },
    ],
    representativePhotoId: 'layout',
    advertiserName: '분양사 · 예시',
    category: 'PRESALE',
    title: '옥수동 신규 분양 안내',
    description: '모집 일정과 공식 분양 정보를 확인해 보세요.',
    actionLabel: '분양 정보 보기',
    imageSource: LAYOUT,
    status: 'APPROVED',
    businessActive: true,
    startsAt: '2026-01-01',
    endsAt: '2027-01-01',
    placements: ['map', 'list'],
    regionCodes: ['11200'],
    location: { longitude: 127.015, latitude: 37.54 },
  },
  ...LISTING_EXAMPLES.map((listing): SponsoredContent => ({
    id: 'listing-' + listing.listingId,
    advertiserName: listing.officeName,
    category: 'LISTING',
    listing,
    title: '래미안 옥수리버젠 매물',
    description: '이 단지의 매매·전세 매물과 중개사 정보를 확인해요.',
    actionLabel: '매물 둘러보기',
    imageSource: LAYOUT,
    status: 'APPROVED',
    businessActive: true,
    startsAt: '2026-01-01',
    endsAt: '2027-01-01',
    placements: ['detail'],
    regionCodes: ['11200'],
    apartmentIds: [1],
    location: listing.location,
  })),
  {
    id: 'preview-service',
    advertiserName: '이사·인테리어 업체 · 예시',
    category: 'SERVICE',
    serviceType: 'MOVING_PARTNER',
    title: '이사 준비도 가까운 곳에서',
    description: '성동구에서 상담 가능한 제휴 업체를 확인해요.',
    actionLabel: '제휴 업체 보기',
    status: 'APPROVED',
    businessActive: true,
    startsAt: '2026-01-01',
    endsAt: '2027-01-01',
    placements: ['detail'],
    regionCodes: ['11200'],
  },
  {
    id: 'preview-interior',
    advertiserName: '인테리어 업체 · 예시',
    category: 'SERVICE',
    serviceType: 'INTERIOR_PARTNER',
    title: '우리 집에 맞는 공간 계획',
    description: '성동구 인테리어 상담 업체예요. 비용은 현장 확인 후 달라질 수 있어요.',
    actionLabel: '제휴 업체 보기',
    status: 'APPROVED',
    businessActive: true,
    startsAt: '2026-01-01',
    endsAt: '2027-01-01',
    placements: ['detail'],
    regionCodes: ['11200'],
  },
];
const ROWS: ApartmentListRow[] = [
  {
    id: 1,
    name: '래미안 옥수리버젠',
    address: '서울특별시 성동구 매봉길 15',
    dongName: '옥수동',
    distanceLabel: null,
    priceDetailLabel: '최근 실거래 정보 보기',
  },
  {
    id: 2,
    name: 'e편한세상 옥수파크힐스',
    address: '서울특별시 성동구 매봉길 50',
    dongName: '옥수동',
    distanceLabel: null,
    priceDetailLabel: '최근 실거래 정보 보기',
  },
  {
    id: 3,
    name: '옥수하이츠',
    address: '서울특별시 성동구 한림말길 50',
    dongName: '옥수동',
    distanceLabel: null,
    priceDetailLabel: '최근 실거래 정보 보기',
  },
];
const DETAIL: ApartmentDetail = {
  apartmentId: 1,
  name: '래미안 옥수리버젠',
  address: '서울특별시 성동구 매봉길 15',
  districtCode: '11200',
  districtName: '성동구',
  dongName: '옥수동',
  latitude: 37.54,
  longitude: 127.015,
  householdCount: 1821,
  completionYearMonth: '2012-12',
  imageUrl: null,
  parkingSpaceCount: null,
  parkingSpacesPerHousehold: 1.5,
  latestTransaction: null,
  latestTransactionAvailable: false,
  recruitingStudyCount: 2,
  completedReportCount: 5,
  publishedReportCount: 0,
  favoritedByMe: false,
};
export type AdPreviewScreen = 'map' | 'list' | 'detail';
export function AdPreviewExperience({
  onBack,
  initialScreen = 'map',
  showControls = true,
}: {
  onBack?: () => void;
  initialScreen?: AdPreviewScreen;
  showControls?: boolean;
}) {
  const [screen, setScreen] = useState<AdPreviewScreen>(initialScreen);
  const [selectedAd, setSelectedAd] = useState<string | null>(null);
  const [selectedListing, setSelectedListing] =
    useState<ReturnType<typeof buildListingDetailPresentation>>(null);
  const [selectedPresale, setSelectedPresale] = useState<PresaleDetailModel | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [favorite, setFavorite] = useState(true);
  const [now] = useState(Date.now);
  const session = useMemo(() => {
    const disk = new Map<string, string>();
    return createAdVisibilitySession(
      {
        getItem: async (key) => disk.get(key) ?? null,
        setItem: async (key, value) => {
          disk.set(key, value);
        },
      },
      'preview',
    );
  }, []);
  const snapshot = useSyncExternalStore(
    session.subscribe,
    session.getSnapshot,
    session.getSnapshot,
  );
  useEffect(() => {
    void session.load();
  }, [session]);
  const source: AdvertisingSource = {
    candidates: EXAMPLES,
    ready: snapshot.ready,
    hiddenIds: snapshot.hiddenIds,
    shownAt: {},
    now,
    policy: { maxCount: 6, minRepeatMs: 0 },
    listGap: 2,
    hide: session.hide,
    report: async () => {
      throw new Error('실제 신고 API는 연결 전입니다.');
    },
    open: (ad) => {
      const presentation = buildListingDetailPresentation(ad);
      if (presentation) {
        setSelectedListing(presentation);
        setNotice(null);
      } else {
        const presale = buildPresaleDetail(ad, now);
        if (presale) {
          setSelectedPresale(presale);
          setNotice(null);
        } else setNotice('예시 광고예요. 실제 광고 상세·상담 연결은 API 연동 후 제공돼요.');
      }
    },
  };
  const ads = selectSponsoredContent(EXAMPLES, {
    placement: 'list',
    bounds: BOUNDS,
    hiddenIds: snapshot.hiddenIds,
    shownAt: {},
    now,
    policy: source.policy,
  });
  const list = insertSponsoredRows(ROWS, ads, source.listGap);
  const mapAd = ads.find((ad) => ad.category === 'PRESALE');
  const selectedMapAd = ads.find((ad) => ad.id === selectedAd);
  const openApartment = () => {
    setNotice(null);
    setScreen('detail');
  };
  return (
    <AdvertisingProvider source={source}>
      <View style={styles.root}>
        {showControls && (
          <View style={styles.tools}>
            {onBack && (
              <Pressable accessibilityRole="button" onPress={onBack}>
                <Ionicons name="chevron-back" size={20} />
              </Pressable>
            )}
            {(['map', 'list', 'detail'] as const).map((value) => (
              <Pressable
                key={value}
                accessibilityRole="tab"
                accessibilityState={{ selected: screen === value }}
                onPress={() => {
                  setNotice(null);
                  setSelectedListing(null);
                  setSelectedPresale(null);
                  setScreen(value);
                }}
                style={[styles.tool, screen === value && styles.toolActive]}
              >
                <Text style={styles.toolText}>
                  {value === 'map' ? '지도' : value === 'list' ? '목록' : '단지 상세'}
                </Text>
              </Pressable>
            ))}
            <Text style={styles.devLabel}>예시 데이터</Text>
          </View>
        )}
        <View style={styles.scene}>
          {selectedListing ? (
            <ListingDetailScene
              item={selectedListing.item}
              media={selectedListing.media}
              onBack={() => setSelectedListing(null)}
            />
          ) : selectedPresale ? (
            <PresaleDetailScene item={selectedPresale} onBack={() => setSelectedPresale(null)} />
          ) : screen === 'detail' ? (
            <>
              <ApartmentDetailScene
                detail={{ ...DETAIL, favoritedByMe: favorite }}
                favoritePending={false}
                onBack={() => setScreen('map')}
                onShare={() => setNotice('화면 배치 확인용 예시 단지예요.')}
                onToggleFavorite={() => setFavorite((v) => !v)}
                onOpenChatbot={() => setNotice('기존 챗봇 진입부를 유지해요.')}
                onOpenStudies={() => setNotice('기존 스터디 진입부를 유지해요.')}
                onOpenReports={() => setNotice('기존 리포트 진입부를 유지해요.')}
                transactions={[]}
              />
            </>
          ) : (
            <>
              <MapReviewBackground />
              <View style={styles.search}>
                <Ionicons name="search" size={18} color={MUTED_TEXT_COLOR} />
                <TextInput
                  accessibilityLabel="아파트 검색"
                  editable={false}
                  placeholder="아파트명, 동 이름으로 검색"
                  style={styles.searchText}
                />
                <Ionicons name="options-outline" size={18} color={LABEL_COLOR} />
              </View>
              <View style={styles.controls}>
                <GlassIconButton
                  accessibilityLabel="지도 2D 표시"
                  onPress={() => setNotice('네이티브 지도 조작은 APK에서 확인할 수 있어요.')}
                >
                  <Text style={styles.dimension}>2D</Text>
                </GlassIconButton>
                <GlassIconButton
                  accessibilityLabel="내 위치"
                  onPress={() => setNotice('웹 검토에서는 위치를 수집하지 않아요.')}
                >
                  <Ionicons name="locate-outline" size={22} color={DARK_GREEN_COLOR} />
                </GlassIconButton>
                <GlassIconButton
                  accessibilityLabel="지도 필터"
                  onPress={() => setNotice('기존 지도 필터 위치를 유지해요.')}
                >
                  <Ionicons name="options-outline" size={22} color={DARK_GREEN_COLOR} />
                </GlassIconButton>
              </View>
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="일반 아파트 마커, 상세 보기"
                onPress={openApartment}
                style={styles.normalMarker}
              >
                <Image source={PRICE_MARKER} style={styles.priceMarkerImage} />
                <Text style={styles.priceMarkerText}>아파트</Text>
              </Pressable>
              {mapAd && (
                <View style={styles.sponsorMarker}>
                  <SponsoredMarker
                    ad={mapAd}
                    selected={selectedAd === mapAd.id}
                    onPress={() => {
                      setSelectedAd(mapAd.id);
                      setScreen('map');
                    }}
                  />
                </View>
              )}
              <View
                style={[styles.mapSheet, screen === 'list' ? styles.expanded : styles.collapsed]}
              >
                <GlassTabBarBackground radius={28} />
                <View style={styles.grip} />
                <Pressable
                  accessibilityRole="button"
                  accessibilityLabel={screen === 'list' ? '아파트 목록 접기' : '아파트 목록 펼치기'}
                  onPress={() => {
                    setSelectedAd(null);
                    setScreen(screen === 'list' ? 'map' : 'list');
                  }}
                  style={styles.sheetHeader}
                >
                  <SheetHandleIconBadge iconName="business" />
                  <View style={styles.headingCopy}>
                    <Text style={styles.sheetTitle}>내 주변 아파트</Text>
                    <Text style={styles.sheetSubtitle}>현재 지도 영역 · 예시 단지 3개</Text>
                  </View>
                  <Ionicons
                    name={screen === 'list' ? 'chevron-down' : 'chevron-up'}
                    size={18}
                    color={MUTED_TEXT_COLOR}
                  />
                </Pressable>
                <ScrollView contentContainerStyle={styles.list}>
                  {screen === 'map' && selectedMapAd ? (
                    <SponsoredCard
                      ad={selectedMapAd}
                      compact
                      onDismiss={() => setSelectedAd(null)}
                      onOpen={() => source.open(selectedMapAd)}
                      onHide={() => source.hide(selectedMapAd.id)}
                      onReport={source.report}
                    />
                  ) : (
                    <>
                      {list.map((item) =>
                        'advertiserName' in item ? (
                          <SponsoredCard
                            key={item.id}
                            ad={item}
                            compact
                            onOpen={() => source.open(item)}
                            onHide={() => source.hide(item.id)}
                            onReport={source.report}
                          />
                        ) : (
                          <ApartmentListCard
                            key={item.id}
                            apartment={item}
                            onPress={openApartment}
                          />
                        ),
                      )}
                    </>
                  )}
                </ScrollView>
              </View>
              <Text style={styles.mapNotice}>지도 배경은 웹 배치 검토용</Text>
            </>
          )}
          {!selectedListing && !selectedPresale ? <FloatingTabBar activeTab="map" /> : null}
          {notice && (
            <Pressable
              accessibilityRole="button"
              accessibilityLabel="안내 닫기"
              onPress={() => setNotice(null)}
              style={styles.toast}
            >
              <Text style={styles.toastText}>{notice}</Text>
              <Ionicons name="close" color={SURFACE_COLOR} size={16} />
            </Pressable>
          )}
        </View>
      </View>
    </AdvertisingProvider>
  );
}
function MapReviewBackground() {
  return (
    <View pointerEvents="none" style={styles.mapBackground}>
      <View style={styles.park} />
      <View style={styles.river} />
      <View style={[styles.road, { top: '32%', transform: [{ rotate: '-32deg' }] }]} />
      <View style={[styles.road, { top: '59%', transform: [{ rotate: '18deg' }] }]} />
      <View
        style={[
          styles.road,
          { left: '14%', width: '140%', top: '48%', transform: [{ rotate: '83deg' }] },
        ]}
      />
      <Text style={[styles.place, { top: '23%', left: '13%' }]}>금호동</Text>
      <Text style={[styles.place, { top: '39%', left: '45%' }]}>옥수동</Text>
      <Text style={[styles.place, { top: '57%', left: '12%' }]}>한강</Text>
    </View>
  );
}
const styles = StyleSheet.create({
  root: { flex: 1, backgroundColor: SURFACE_COLOR },
  scene: { flex: 1, overflow: 'hidden' },
  tools: {
    flexWrap: 'wrap',
    minHeight: 42,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    paddingHorizontal: 12,
    borderBottomWidth: 1,
    borderColor: BORDER_COLOR,
  },
  tool: { paddingHorizontal: 12, paddingVertical: 6, borderRadius: 12 },
  toolActive: { backgroundColor: '#EDF7F0' },
  toolText: { color: DARK_GREEN_COLOR, fontSize: 12 },
  devLabel: { marginLeft: 'auto', fontSize: 10, color: MUTED_TEXT_COLOR },
  mapBackground: {
    position: 'absolute',
    top: 0,
    left: 0,
    bottom: 0,
    right: 0,
    backgroundColor: '#ECEEE8',
    overflow: 'hidden',
  },
  park: {
    position: 'absolute',
    width: 190,
    height: 190,
    borderRadius: 80,
    backgroundColor: '#D9E6D3',
    left: -40,
    top: '12%',
    transform: [{ rotate: '25deg' }],
  },
  river: {
    position: 'absolute',
    backgroundColor: '#C8E0E8',
    width: '180%',
    height: 100,
    top: '60%',
    left: -70,
    transform: [{ rotate: '-22deg' }],
  },
  road: {
    position: 'absolute',
    left: '-20%',
    width: '150%',
    height: 14,
    borderWidth: 2,
    borderColor: '#E2E3DA',
    backgroundColor: '#FEFEF9',
  },
  place: { position: 'absolute', color: '#829080', fontSize: 12, fontWeight: '600' },
  search: {
    position: 'absolute',
    top: 14,
    left: 16,
    right: 16,
    minHeight: 46,
    borderRadius: 25,
    backgroundColor: SURFACE_COLOR,
    flexDirection: 'row',
    gap: 8,
    alignItems: 'center',
    paddingHorizontal: 14,
    boxShadow: '0 3px 12px rgba(16,39,30,0.10)',
  },
  searchText: { flex: 1, fontSize: 14, color: DARK_GREEN_COLOR },
  controls: { position: 'absolute', top: 76, right: 16, gap: 10 },
  dimension: { fontSize: 13, fontWeight: '800', color: DARK_GREEN_COLOR },
  normalMarker: {
    position: 'absolute',
    top: '24%',
    left: '22%',
    width: 58,
    height: 58,
    alignItems: 'center',
    justifyContent: 'center',
  },
  priceMarkerImage: { width: 58, height: 58 },
  priceMarkerText: {
    position: 'absolute',
    top: 14,
    fontSize: 10,
    fontWeight: '800',
    color: SURFACE_COLOR,
  },
  sponsorMarker: { position: 'absolute', top: '36%', left: '34%' },
  mapSheet: {
    position: 'absolute',
    left: 14,
    right: 14,
    bottom: 96,
    borderRadius: 28,
    overflow: 'hidden',
    borderWidth: 1,
    borderColor: 'rgba(255,255,255,0.9)',
    boxShadow: '0 6px 24px rgba(16,39,30,0.10)',
  },
  expanded: { top: 86 },
  collapsed: { height: 268 },
  grip: {
    width: 48,
    height: 5,
    borderRadius: 3,
    backgroundColor: BORDER_COLOR,
    alignSelf: 'center',
    marginTop: 12,
  },
  sheetHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    padding: 16,
    paddingTop: 12,
    borderBottomWidth: 1,
    borderColor: BORDER_COLOR,
  },
  headingCopy: { flex: 1, gap: 2 },
  sheetTitle: { fontSize: 17, color: '#5F6E66', fontFamily: TAB_LABEL_FONT_BOLD },
  sheetSubtitle: { fontSize: 11, color: MUTED_TEXT_COLOR },
  list: { padding: 12, gap: 8, paddingBottom: 20 },
  mapNotice: { position: 'absolute', top: 65, left: 20, fontSize: 9, color: '#66756A' },
  toast: {
    position: 'absolute',
    bottom: 230,
    left: 24,
    right: 24,
    borderRadius: 16,
    backgroundColor: DARK_GREEN_COLOR,
    padding: 14,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    zIndex: 50,
  },
  toastText: { flex: 1, color: SURFACE_COLOR, fontSize: 12, lineHeight: 19 },
});
