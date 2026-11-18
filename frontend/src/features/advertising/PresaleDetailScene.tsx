import Ionicons from '@expo/vector-icons/Ionicons';
import { useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react';
import {
  AppState,
  Linking,
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { GlassIconButton } from '@/components/GlassIconButton';
import { TAB_LABEL_FONT_BOLD, TAB_LABEL_FONT_SEMIBOLD } from '@/components/TabIcon';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  LABEL_COLOR,
  MODAL_SCRIM_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import { AdPhotoGallery, type AdImageSource } from './AdPhotoGallery';
import {
  followOfficialLink,
  officialLinkTicket,
  presaleAvailable,
  presalePriceLabel,
  type OfficialLinkTicket,
  type PresaleDetailModel,
} from './presaleDetail';

export function PresaleDetailScene({
  item,
  onBack,
  imageSource,
  onFollowOfficial,
  nowMs,
  onRequestInquiry,
  inquiry,
}: {
  item: PresaleDetailModel;
  onBack: () => void;
  imageSource?: AdImageSource;
  nowMs?: number;
  onFollowOfficial?: (ticket: OfficialLinkTicket) => Promise<'OPENED' | 'UNAVAILABLE' | 'FAILED'>;
  onRequestInquiry?: () => void;
  inquiry?: ReactNode;
}) {
  const insets = useSafeAreaInsets(),
    [localNow, setNow] = useState(Date.now);
  const now = nowMs ?? localNow;
  const [ticket, setTicket] = useState<OfficialLinkTicket | null>(null),
    [notice, setNotice] = useState<string | null>(null),
    [opening, setOpening] = useState(false);
  const current = useRef<PresaleDetailModel | null>(item);
  useLayoutEffect(() => {
    current.current = item;
    return () => {
      current.current = null;
    };
  }, [item]);
  useEffect(() => {
    const future = [Date.parse(item.startsAt), Date.parse(item.endsAt)].filter((t) => t > now);
    const timer = future.length
      ? setTimeout(
          () => setNow(Date.now()),
          Math.min(2147483647, Math.max(1, Math.min(...future) - now)),
        )
      : undefined;
    const listener = AppState.addEventListener('change', (state) => {
      if (state === 'active') setNow(Date.now());
    });
    return () => {
      if (timer !== undefined) clearTimeout(timer);
      listener.remove();
    };
  }, [item.startsAt, item.endsAt, now]);
  const available = presaleAvailable(item, now),
    link = officialLinkTicket(item, now);
  const confirmOfficial = async () => {
    if (!ticket || opening) return;
    setTicket(null);
    setOpening(true);
    const result = onFollowOfficial
      ? await onFollowOfficial(ticket)
      : await followOfficialLink(ticket, current.current, Date.now(), (url) =>
          Linking.openURL(url),
        );
    if (!current.current) return;
    setOpening(false);
    if (result !== 'OPENED')
      setNotice(
        result === 'FAILED'
          ? '공식 안내를 열지 못했어요. 잠시 후 다시 시도해 주세요.'
          : '현재 연결할 수 없는 안내예요. 광고 상태를 확인해 주세요.',
      );
  };
  return (
    <View style={styles.root}>
      <ScrollView
        contentContainerStyle={[
          styles.content,
          { paddingTop: insets.top + 14, paddingBottom: Math.max(30, insets.bottom + 20) },
        ]}
      >
        <View style={styles.header}>
          <GlassIconButton accessibilityLabel="이전 화면으로 돌아가기" onPress={onBack}>
            <Ionicons name="chevron-back" size={24} color={DARK_GREEN_COLOR} />
          </GlassIconButton>
          <Text style={styles.headerTitle}>분양 안내</Text>
          <View style={styles.badge}>
            <Text style={styles.badgeText} numberOfLines={1}>
              광고 · {item.advertiserName}
            </Text>
          </View>
        </View>
        {!available ? (
          <View style={styles.unavailable}>
            <Ionicons name="business-outline" size={36} color={LABEL_COLOR} />
            <Text style={styles.name}>현재 볼 수 없는 광고예요</Text>
            <Text style={styles.label}>
              기간이 끝났거나 안내가 중지되었어요.{'\n'}이전 화면에서 다른 아파트를 살펴보세요.
            </Text>
          </View>
        ) : (
          <>
            <AdPhotoGallery
              swipe
              key={`${item.campaignId}:${item.photoRevision ?? 0}`}
              photos={item.photos}
              representativeId={item.representativePhotoId}
              accessibilityLabel={`${item.siteName} 분양`}
              imageSource={imageSource}
            />
            <View style={styles.summary}>
              <Text style={styles.eyebrow}>분양 · 미분양 안내</Text>
              <Text style={styles.name}>{item.siteName}</Text>
              <Text style={styles.description}>
                {item.description || item.title || '공식 모집 공고를 확인해 주세요.'}
              </Text>
              <View style={styles.location}>
                <Ionicons name="location-outline" size={16} color={LABEL_COLOR} />
                <Text style={styles.address}>{item.address ?? '위치 정보 미제공'}</Text>
              </View>
            </View>
            <View style={styles.section}>
              <Text style={styles.sectionTitle}>분양 가격 안내</Text>
              <Text style={styles.price}>{presalePriceLabel(item.price)}</Text>
              {item.price?.basis ? <Text style={styles.label}>{item.price.basis}</Text> : null}
              <Text style={styles.meta}>
                기준일 {item.price?.asOf ?? '미제공'} · 출처 {item.price?.source ?? '미제공'}
              </Text>
            </View>
            <View style={styles.facts}>
              <View style={styles.fact}>
                <Text style={styles.label}>전체 공급</Text>
                <Text style={styles.value}>
                  {item.supply?.totalUnits != null
                    ? item.supply.totalUnits.toLocaleString('ko-KR') + '세대'
                    : '미제공'}
                </Text>
              </View>
              <View style={styles.fact}>
                <Text style={styles.label}>잔여 세대</Text>
                <Text style={styles.value}>
                  {item.supply?.availableUnits != null
                    ? item.supply.availableUnits.toLocaleString('ko-KR') + '세대'
                    : '미제공'}
                </Text>
              </View>
              <Text style={styles.meta}>
                기준일 {item.supply?.asOf ?? '미제공'} · 출처 {item.supply?.source ?? '미제공'}
              </Text>
            </View>
            <Pressable
              accessibilityRole="button"
              accessibilityState={{ disabled: !link || opening }}
              disabled={!link || opening}
              onPress={() => {
                setNotice(null);
                setTicket(officialLinkTicket(current.current, now));
              }}
              style={[styles.button, (!link || opening) && styles.disabled]}
            >
              <Text style={styles.buttonText}>
                {opening ? '안내 여는 중' : link ? '공식 분양 안내 보기' : '공식 안내 연결 준비 중'}
              </Text>
              <Ionicons name="open-outline" size={18} color={SURFACE_COLOR} />
            </Pressable>
            {onRequestInquiry ? (
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="분양 상담 신청"
                onPress={onRequestInquiry}
                style={({ pressed }) => [styles.inquiry, pressed && styles.pressed]}
              >
                <Text style={styles.inquiryText}>분양 상담 신청</Text>
                <Ionicons
                  name="chatbubble-outline"
                  size={18}
                  color={DARK_GREEN_COLOR}
                  accessible={false}
                />
              </Pressable>
            ) : null}
          </>
        )}
        {notice ? (
          <Text accessibilityRole="alert" style={styles.feedback}>
            {notice}
          </Text>
        ) : null}
      </ScrollView>
      <Modal
        visible={ticket !== null}
        transparent
        animationType="fade"
        onRequestClose={() => setTicket(null)}
      >
        <View style={styles.scrim}>
          <View accessibilityViewIsModal style={styles.dialog}>
            <Text style={styles.dialogTitle}>공식 안내로 이동할까요?</Text>
            <Text style={styles.description}>아래 외부 홈페이지가 열려요.</Text>
            <Text style={styles.domain}>{ticket?.host}</Text>
            <Text style={styles.label}>상세 조건은 해당 홈페이지에서 확인해 주세요.</Text>
            <View style={styles.actions}>
              <Pressable
                accessibilityRole="button"
                onPress={() => setTicket(null)}
                style={styles.cancel}
              >
                <Text style={styles.cancelText}>취소</Text>
              </Pressable>
              <Pressable
                accessibilityRole="button"
                onPress={() => {
                  void confirmOfficial();
                }}
                style={[styles.button, styles.confirm]}
              >
                <Text style={styles.buttonText}>이동하기</Text>
              </Pressable>
            </View>
          </View>
        </View>
      </Modal>
      {inquiry}
    </View>
  );
}
const styles = StyleSheet.create({
  root: { flex: 1, backgroundColor: SURFACE_COLOR },
  content: { paddingHorizontal: 22, gap: 22 },
  header: { flexDirection: 'row', alignItems: 'center', gap: 12 },
  headerTitle: { flex: 1, fontSize: 15, color: DARK_GREEN_COLOR, fontFamily: TAB_LABEL_FONT_BOLD },
  badge: {
    maxWidth: '55%',
    paddingHorizontal: 10,
    paddingVertical: 6,
    backgroundColor: SOFT_GREEN_COLOR,
    borderRadius: 12,
  },
  badgeText: { fontSize: 11, color: DARK_GREEN_COLOR },
  summary: { gap: 10, paddingTop: 6 },
  eyebrow: { fontSize: 12, color: LABEL_COLOR },
  name: { fontSize: 23, lineHeight: 32, color: DARK_GREEN_COLOR, fontFamily: TAB_LABEL_FONT_BOLD },
  description: { fontSize: 14, lineHeight: 23, color: LABEL_COLOR },
  location: { flexDirection: 'row', alignItems: 'flex-start', gap: 6 },
  address: { flex: 1, fontSize: 12, lineHeight: 20, color: LABEL_COLOR },
  section: { gap: 10, paddingTop: 4 },
  sectionTitle: {
    fontSize: 14,
    lineHeight: 22,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_SEMIBOLD,
  },
  price: { fontSize: 26, lineHeight: 38, color: DARK_GREEN_COLOR, fontFamily: TAB_LABEL_FONT_BOLD },
  label: { fontSize: 12, lineHeight: 20, color: LABEL_COLOR },
  meta: { fontSize: 11, lineHeight: 19, color: LABEL_COLOR },
  facts: { borderWidth: 1, borderColor: BORDER_COLOR, borderRadius: 22, padding: 18, gap: 15 },
  fact: { flexDirection: 'row', alignItems: 'flex-start', gap: 20 },
  value: {
    flex: 1,
    textAlign: 'right',
    fontSize: 15,
    lineHeight: 23,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_SEMIBOLD,
  },
  button: {
    minHeight: 50,
    borderRadius: 18,
    backgroundColor: DARK_GREEN_COLOR,
    paddingHorizontal: 20,
    paddingVertical: 15,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 9,
  },
  buttonText: {
    color: SURFACE_COLOR,
    fontSize: 14,
    lineHeight: 22,
    fontFamily: TAB_LABEL_FONT_BOLD,
  },
  inquiry: {
    minHeight: 50,
    borderRadius: 18,
    backgroundColor: SOFT_GREEN_COLOR,
    paddingHorizontal: 20,
    paddingVertical: 15,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 9,
  },
  inquiryText: {
    fontSize: 14,
    lineHeight: 22,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_BOLD,
  },
  pressed: { opacity: 0.7 },
  disabled: { opacity: 0.42 },
  feedback: { fontSize: 13, lineHeight: 22, color: DARK_GREEN_COLOR },
  unavailable: { paddingVertical: 90, gap: 18, alignItems: 'center' },
  scrim: { flex: 1, backgroundColor: MODAL_SCRIM_COLOR, justifyContent: 'center', padding: 24 },
  dialog: {
    backgroundColor: SURFACE_COLOR,
    borderRadius: 26,
    padding: 24,
    gap: 16,
    maxWidth: 420,
    width: '100%',
    alignSelf: 'center',
  },
  dialogTitle: {
    fontSize: 19,
    lineHeight: 28,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_BOLD,
  },
  domain: {
    fontSize: 15,
    lineHeight: 24,
    color: DARK_GREEN_COLOR,
    fontFamily: TAB_LABEL_FONT_SEMIBOLD,
  },
  actions: { flexDirection: 'row', gap: 10, marginTop: 8 },
  cancel: {
    flex: 1,
    minHeight: 50,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 18,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
  },
  cancelText: { fontSize: 14, color: DARK_GREEN_COLOR },
  confirm: { flex: 1, paddingHorizontal: 12 },
});
