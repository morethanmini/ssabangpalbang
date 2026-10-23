import Ionicons from '@expo/vector-icons/Ionicons';
import { useMemo, useState, useSyncExternalStore, useEffect } from 'react';
import { Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  LABEL_COLOR,
  PRIMARY_COLOR,
  SCREEN_BACKGROUND_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import { AdPreferencesPanel } from './AdPreferencesPanel';
import { SponsoredCard, SponsoredMarker } from './SponsoredCard';
import { createAdPreferencesSession, type SponsoredContent } from './adModel';

/** 개발 전용 fixture. 실제 지도·단지 조회에 섞지 않는다. 브라우저 검증도 이 컴포넌트를 사용한다. */
const EXAMPLES: SponsoredContent[] = [
  {
    id: 'preview-presale',
    advertiserName: '예시 분양사',
    category: 'PRESALE',
    title: '관심 지역의 새로운 집',
    description: '서울 강남구 · 분양 일정과 공식 안내를 확인해 보세요.',
    actionLabel: '분양 정보 보기',
    status: 'APPROVED',
    businessActive: true,
    startsAt: '2026-01-01',
    endsAt: '2027-01-01',
    placements: ['map', 'list'],
    regionCodes: ['11680'],
  },
  {
    id: 'preview-service',
    advertiserName: '예시 인테리어 업체',
    category: 'SERVICE',
    title: '둘러본 집, 나답게 바꾸기',
    description: '강남구에서 상담 가능한 인테리어 업체를 살펴보세요.',
    actionLabel: '제휴 업체 알아보기',
    status: 'APPROVED',
    businessActive: true,
    startsAt: '2026-01-01',
    endsAt: '2027-01-01',
    placements: ['detail'],
    regionCodes: ['11680'],
  },
  {
    id: 'preview-listing',
    advertiserName: '예시 공인중개사사무소',
    category: 'LISTING',
    title: '이 단지의 매물 둘러보기',
    description: '해당 아파트에 연결된 매물과 중개사 정보를 확인해요.',
    actionLabel: '연결된 매물 보기',
    status: 'APPROVED',
    businessActive: true,
    startsAt: '2026-01-01',
    endsAt: '2027-01-01',
    placements: ['detail'],
    regionCodes: ['11680'],
  },
];
const REGIONS = [
  { code: '11680', name: '강남구' },
  { code: '11650', name: '서초구' },
  { code: '11710', name: '송파구' },
  { code: '11200', name: '성동구' },
  { code: '11440', name: '마포구' },
  { code: '11170', name: '용산구' },
];

export function AdPreviewExperience({ onBack }: { onBack?: () => void }) {
  const insets = useSafeAreaInsets();
  const [tab, setTab] = useState<'map' | 'list' | 'detail' | 'preferences'>('list');
  const [feedback, setFeedback] = useState<string | null>(null);
  const [simulateFailure, setSimulateFailure] = useState(false);
  const [empty, setEmpty] = useState(false);
  const [saving, setSaving] = useState(false);
  const session = useMemo(() => {
    const disk = new Map<string, string>();
    return createAdPreferencesSession(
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
  const card = (ad: SponsoredContent, compact = false) => {
    if (empty || snapshot.preferences.hiddenIds.includes(ad.id)) return null;
    return (
      <SponsoredCard
        key={ad.id}
        ad={ad}
        compact={compact}
        onPreferences={() => setTab('preferences')}
        onOpen={() => setFeedback('미리보기예요. 실제 광고 상세로 이동하지 않아요.')}
        onHide={async () => {
          if (simulateFailure) throw new Error('preview failure');
          await session.update((p) => ({ ...p, hiddenIds: [...p.hiddenIds, ad.id] }));
        }}
        onReport={async () => {
          if (simulateFailure) throw new Error('preview failure');
          setFeedback('신고 성공 화면 미리보기예요. 실제 신고는 전송하지 않았어요.');
        }}
      />
    );
  };
  const presale = EXAMPLES[0]!;

  return (
    <View style={styles.screen}>
      <View style={[styles.header, { paddingTop: insets.top + 12 }]}>
        {onBack && (
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="설정으로 돌아가기"
            onPress={onBack}
            style={styles.back}
          >
            <Ionicons name="chevron-back" size={24} color={DARK_GREEN_COLOR} />
          </Pressable>
        )}
        <View style={styles.headerCopy}>
          <Text style={styles.kicker}>싸방팔방</Text>
          <Text style={styles.headerTitle}>광고 화면 미리보기</Text>
        </View>
        <View style={styles.previewBadge}>
          <Text style={styles.previewBadgeText}>개발 전용</Text>
        </View>
      </View>
      <View style={styles.tabs}>
        {(
          [
            ['map', '지도'],
            ['list', '아파트 목록'],
            ['detail', '단지 상세'],
            ['preferences', '광고 선택'],
          ] as const
        ).map(([value, label]) => (
          <Pressable
            key={value}
            accessibilityRole="tab"
            accessibilityState={{ selected: tab === value }}
            onPress={() => {
              setTab(value);
              setFeedback(null);
            }}
            style={[styles.tab, tab === value && styles.tabSelected]}
          >
            <Text style={[styles.tabText, tab === value && styles.tabTextSelected]}>{label}</Text>
          </Pressable>
        ))}
      </View>
      <ScrollView contentContainerStyle={[styles.content, { paddingBottom: insets.bottom + 30 }]}>
        <Text style={styles.previewNote}>
          예시 업체·예시 내용이에요. 실제 광고나 신고를 전송하지 않아요.
        </Text>
        {tab === 'map' ? (
          <>
            <View style={styles.mapArea}>
              <View style={styles.mapStreetOne} />
              <View style={styles.mapStreetTwo} />
              <Text style={styles.mapAreaName}>강남구</Text>
              <View style={styles.ordinaryPin}>
                <Text style={styles.ordinaryPinText}>24.8억</Text>
              </View>
              {!empty && !snapshot.preferences.hiddenIds.includes(presale.id) && (
                <View style={styles.adPin}>
                  <SponsoredMarker
                    ad={presale}
                    selected
                    onPress={() => setFeedback('아래 광고 카드에서 분양 정보를 확인해요.')}
                  />
                </View>
              )}
              <Text style={styles.mapCaption}>지도 배경은 배치 확인용이에요</Text>
            </View>
            {card(presale, true)}
          </>
        ) : tab === 'list' ? (
          <>
            <View style={styles.sectionHeading}>
              <View>
                <Text style={styles.sectionTitle}>관심 지역의 아파트</Text>
                <Text style={styles.sectionSubtitle}>서울 강남구 · 일반 단지 정보</Text>
              </View>
              <Ionicons name="options-outline" size={20} color={LABEL_COLOR} />
            </View>
            <OrganicRow
              name="도곡렉슬"
              description="도곡동 · 3,002세대"
              price="최근 실거래 24억 8,000만 원"
            />
            <OrganicRow
              name="래미안 대치팰리스"
              description="대치동 · 1,608세대"
              price="최근 실거래 정보 보기"
            />
            {card(presale, true)}
            <OrganicRow
              name="대치 아이파크"
              description="대치동 · 768세대"
              price="최근 실거래 정보 보기"
            />
          </>
        ) : tab === 'detail' ? (
          <>
            <View style={styles.detailIntro}>
              <Text style={styles.kicker}>서울 강남구 도곡동</Text>
              <Text style={styles.detailTitle}>도곡렉슬</Text>
              <Text style={styles.sectionSubtitle}>단지 정보와 광고를 구분해서 보여드려요.</Text>
            </View>
            <Text style={styles.sectionTitle}>이 단지의 매물</Text>
            {card(EXAMPLES[2]!, true)}
            <Text style={styles.sectionTitle}>이사를 준비하고 있다면</Text>
            {card(EXAMPLES[1]!)}
          </>
        ) : (
          <AdPreferencesPanel
            preferences={snapshot.preferences}
            ready={snapshot.ready}
            saving={saving}
            error={snapshot.error}
            regions={REGIONS}
            onRetry={() => {
              void session.load();
            }}
            onChange={async (change) => {
              setSaving(true);
              try {
                if (simulateFailure) throw new Error('preview failure');
                await session.update((p) => ({ ...p, ...change }));
              } finally {
                setSaving(false);
              }
            }}
          />
        )}
        {feedback && (
          <Text accessibilityLiveRegion="polite" style={styles.feedback}>
            {feedback}
          </Text>
        )}
        <View style={styles.tools}>
          <Text style={styles.toolsTitle}>상태 확인</Text>
          <View style={styles.toolButtons}>
            <Pressable
              accessibilityRole="button"
              onPress={() => setSimulateFailure((value) => !value)}
              style={styles.toolButton}
            >
              <Text style={styles.toolText}>
                {simulateFailure ? '오류 모드 끄기' : '저장·신고 오류 모드'}
              </Text>
            </Pressable>
            <Pressable
              accessibilityRole="button"
              onPress={() => setEmpty((value) => !value)}
              style={styles.toolButton}
            >
              <Text style={styles.toolText}>{empty ? '광고 다시 표시' : '광고 없는 상태'}</Text>
            </Pressable>
            <Pressable
              accessibilityRole="button"
              onPress={() => void session.update((p) => ({ ...p, hiddenIds: [] }))}
              style={styles.toolButton}
            >
              <Text style={styles.toolText}>숨김 초기화</Text>
            </Pressable>
          </View>
          <Text style={styles.toolCaption}>
            목록 간격과 노출 개수는 예시이며, 운영값은 팀 합의 필요.
          </Text>
        </View>
      </ScrollView>
    </View>
  );
}

function OrganicRow({
  name,
  description,
  price,
}: {
  name: string;
  description: string;
  price: string;
}) {
  return (
    <View style={styles.organicRow}>
      <View style={styles.organicIcon}>
        <Ionicons name="business-outline" size={26} color={PRIMARY_COLOR} />
      </View>
      <View style={styles.headerCopy}>
        <Text style={styles.organicTitle}>{name}</Text>
        <Text style={styles.organicDescription}>{description}</Text>
        <Text style={styles.organicPrice}>{price}</Text>
      </View>
      <Ionicons name="chevron-forward" size={17} color={LABEL_COLOR} />
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: SCREEN_BACKGROUND_COLOR },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    paddingHorizontal: 20,
    paddingBottom: 18,
  },
  back: { width: 40, height: 44, alignItems: 'center', justifyContent: 'center' },
  headerCopy: { flex: 1 },
  kicker: { color: PRIMARY_COLOR, fontSize: 12, fontWeight: '700', marginBottom: 5 },
  headerTitle: { color: DARK_GREEN_COLOR, fontSize: 23, fontWeight: '800', letterSpacing: -0.8 },
  previewBadge: { backgroundColor: SOFT_GREEN_COLOR, borderRadius: 10, padding: 8 },
  previewBadgeText: { color: DARK_GREEN_COLOR, fontSize: 11, fontWeight: '700' },
  tabs: {
    flexDirection: 'row',
    paddingHorizontal: 16,
    gap: 4,
    paddingBottom: 10,
    borderBottomWidth: 1,
    borderColor: BORDER_COLOR,
  },
  tab: { flex: 1, paddingVertical: 11, borderRadius: 14, alignItems: 'center' },
  tabSelected: { backgroundColor: DARK_GREEN_COLOR },
  tabText: { color: LABEL_COLOR, fontSize: 12, fontWeight: '600' },
  tabTextSelected: { color: SURFACE_COLOR },
  content: { padding: 20, gap: 14 },
  previewNote: { fontSize: 11, color: LABEL_COLOR, lineHeight: 18 },
  sectionHeading: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    marginTop: 5,
  },
  sectionTitle: { color: DARK_GREEN_COLOR, fontSize: 18, fontWeight: '800', letterSpacing: -0.5 },
  sectionSubtitle: { color: LABEL_COLOR, fontSize: 12, marginTop: 7, lineHeight: 19 },
  organicRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    paddingVertical: 16,
    borderBottomWidth: 1,
    borderColor: BORDER_COLOR,
  },
  organicIcon: {
    width: 60,
    height: 66,
    borderRadius: 15,
    backgroundColor: SOFT_GREEN_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  organicTitle: { color: TEXT_COLOR, fontSize: 16, fontWeight: '700', letterSpacing: -0.4 },
  organicDescription: { color: LABEL_COLOR, fontSize: 12, marginTop: 5 },
  organicPrice: { color: DARK_GREEN_COLOR, fontSize: 12, fontWeight: '700', marginTop: 8 },
  detailIntro: {
    backgroundColor: SOFT_GREEN_COLOR,
    borderRadius: 24,
    padding: 22,
    marginBottom: 12,
  },
  detailTitle: { color: DARK_GREEN_COLOR, fontSize: 31, fontWeight: '800', letterSpacing: -1 },
  feedback: { color: PRIMARY_COLOR, fontSize: 13, lineHeight: 21 },
  tools: { borderTopWidth: 1, borderColor: BORDER_COLOR, marginTop: 12, paddingTop: 18 },
  toolsTitle: { color: LABEL_COLOR, fontSize: 12, fontWeight: '700' },
  toolButtons: { flexDirection: 'row', flexWrap: 'wrap', gap: 7, marginTop: 9 },
  toolButton: {
    paddingHorizontal: 11,
    paddingVertical: 10,
    backgroundColor: SURFACE_COLOR,
    borderColor: BORDER_COLOR,
    borderWidth: 1,
    borderRadius: 11,
  },
  toolText: { color: LABEL_COLOR, fontSize: 11 },
  toolCaption: { color: LABEL_COLOR, fontSize: 11, lineHeight: 18, marginTop: 10 },
  mapArea: { backgroundColor: SOFT_GREEN_COLOR, height: 245, borderRadius: 24, overflow: 'hidden' },
  mapStreetOne: {
    position: 'absolute',
    backgroundColor: SURFACE_COLOR,
    top: 55,
    left: -30,
    width: 420,
    height: 22,
    transform: [{ rotate: '-24deg' }],
  },
  mapStreetTwo: {
    position: 'absolute',
    backgroundColor: SURFACE_COLOR,
    top: 10,
    left: 145,
    width: 22,
    height: 330,
    transform: [{ rotate: '-12deg' }],
  },
  mapAreaName: {
    position: 'absolute',
    top: 25,
    left: 24,
    color: LABEL_COLOR,
    fontSize: 14,
    fontWeight: '600',
  },
  ordinaryPin: {
    position: 'absolute',
    top: 80,
    right: 30,
    backgroundColor: SURFACE_COLOR,
    padding: 12,
    borderRadius: 14,
  },
  ordinaryPinText: { color: DARK_GREEN_COLOR, fontWeight: '800', fontSize: 14 },
  adPin: { position: 'absolute', top: 140, left: 25 },
  mapCaption: { position: 'absolute', bottom: 15, left: 20, color: LABEL_COLOR, fontSize: 10 },
});
