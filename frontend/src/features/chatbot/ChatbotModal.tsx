import { Feather } from '@expo/vector-icons';
import { LinearGradient } from 'expo-linear-gradient';
import { useCallback, useEffect, useRef, useState } from 'react';
import {
  ActivityIndicator,
  BackHandler,
  Image,
  Linking,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import Animated, {
  cancelAnimation,
  Easing,
  interpolate,
  runOnJS,
  useAnimatedKeyboard,
  useAnimatedStyle,
  useSharedValue,
  withRepeat,
  withTiming,
} from 'react-native-reanimated';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import Svg, { Path } from 'react-native-svg';

import { GlassSurface } from '@/components/GlassSurface';
import { DARK_GREEN_COLOR } from '@/constants/colors';
import {
  CONTENT_REPORT_ENABLED,
  isReportableChatbotAnswer,
  type ContentReportTarget,
} from '@/features/contentReport/contentReport';
import { AI_CAPTION_COLOR } from '@/features/aiGeneration/aiGeneration';
import { FullscreenImageViewer } from '@/features/community/PostImageGallery';
import { ContentReportSheet } from '@/features/contentReport/ContentReportSheet';
import { openAppSettings } from '@/lib/permissions';
import { isCoreTrack } from '@/lib/releaseTrack';

import { SpriteSheetView } from './SpriteSheetView';
import { locationBasisLabel } from './chatbotLocation';
import { selectDisplayPhotos } from './chatbotPhotos';
import { buildPlaceSearchDisplay, MAX_VISIBLE_PLACES, shortCategory } from './chatbotPlaces';
import { findTransactionLink, type TransactionLinkFilter } from './chatbotTransactionLink';
import { useChatbotConversation } from './useChatbotConversation';
import { type ChatbotLocationStatus, useChatbotLocation } from './useChatbotLocation';
import type { ChatbotMessage } from './api/types';

const MASCOT_SPRITE = require('../../../assets/chatbot-sprite.png');

const AnimatedLinearGradient = Animated.createAnimatedComponent(LinearGradient);

// 디자인(참고1.png) 톤 — 화이트 카드 + 민트 봇 말풍선 + 그린 유저 말풍선.
const INK_COLOR = '#17211C';
const BOT_BUBBLE_BG = '#E4F4EA';
const BOT_TEXT_COLOR = '#25352C';
const USER_BUBBLE_BG = '#13B26E';
const INPUT_BG = '#F1F3F1';
const MUTED = '#8A968F';
const BADGE_BG = '#D7EFDD';
const DIM_COLOR = 'rgba(10, 20, 15, 0.42)';

// 아이콘 위치(우측 하단)에서 통통 튀며 커지는 진입 이징.
const POP_EASING = Easing.bezier(0.34, 1.56, 0.64, 1);

interface ChatbotModalProps {
  open: boolean;
  onClose: () => void;
  apartmentId: number;
  /**
   * 예전 인사말에 넣던 아파트 이름. 지금 인사말은 이름을 쓰지 않는다. 호출부 호환을 위해 받기만 한다.
   * @deprecated
   */
  apartmentName?: string;
  /** 넘기면 실거래 답변에 '실거래 보기'를 보인다(AI-001). 상세 화면만 넘긴다. */
  onOpenTransactions?: (filter: TransactionLinkFilter) => void;
}

export function ChatbotModal({
  open,
  onClose,
  apartmentId,
  onOpenTransactions,
}: ChatbotModalProps) {
  const insets = useSafeAreaInsets();
  const { messages, isSending, isResponding, error, send, locationBasisByMessageId, dismissError } =
    useChatbotConversation(apartmentId);
  // 질문 기준점(FE-001). 기본은 단지 중심이고, 위치 버튼을 눌렀을 때만 현재 위치를 한 번 잰다.
  // core 빌드는 위치 권한이 없어 기준점 UI를 숨긴다(챗봇 자체도 core에서는 열리지 않는다).
  const chatLocation = useChatbotLocation();
  const isLocating = chatLocation.status === 'locating';
  const hasCurrentLocation = chatLocation.location !== null;
  // 답변 신고(FE-014). CONTENT_REPORT_ENABLED 가 false 면 버튼이 안 보인다.
  const [reportTarget, setReportTarget] = useState<ContentReportTarget | null>(null);
  const [reportedMessageIds, setReportedMessageIds] = useState<ReadonlySet<number>>(new Set());
  const [reportNotice, setReportNotice] = useState<string | null>(null);

  const [input, setInput] = useState('');
  const [rendered, setRendered] = useState(open);
  const scrollRef = useRef<ScrollView>(null);

  const progress = useSharedValue(open ? 1 : 0);
  const float = useSharedValue(0);
  const keyboard = useAnimatedKeyboard();
  // 키보드 높이는 '입력창이 실제로 포커스일 때'만 반영한다. 안드로이드에서 액티비티·모달
  // 전환 중 close inset 애니메이션 콜백이 유실되면 keyboard.state/height가 OPEN·CLOSING에
  // stuck될 수 있는데, 포커스는 JS에서 직접 제어하므로 게이트가 내려가 있으면 stuck된
  // 값이 카드를 밀어 올리지 못한다(글 작성 post/create.tsx와 동일 패턴).
  const [isInputFocused, setIsInputFocused] = useState(false);

  // open→true면 즉시 렌더(prop 변화에 따른 상태 조정 — 렌더 단계 setState 패턴).
  if (open && !rendered) {
    setRendered(true);
    // 모달이 닫혀도 useAnimatedKeyboard 구독은 유지된다. 다시 열리는 이 시점에 포커스
    // 게이트를 내려 두어, 이전에 stuck된 키보드 값이 카드를 밀어 올린 채 뜨지 않게 한다.
    // (닫힐 때가 아니라 열릴 때 초기화 — effect 안에서의 setState는 연쇄 렌더를 유발한다.)
    setIsInputFocused(false);
  }

  // 진입/퇴장 애니메이션. open이 false가 되면 축소 후 완료 콜백에서 언마운트한다.
  useEffect(() => {
    if (open) {
      progress.value = 0;
      progress.value = withTiming(1, { duration: 340, easing: POP_EASING });
    } else if (rendered) {
      progress.value = withTiming(
        0,
        { duration: 190, easing: Easing.in(Easing.quad) },
        (finished) => {
          if (finished) runOnJS(setRendered)(false);
        },
      );
    }
  }, [open, rendered, progress]);

  // 배경 민트 원이 천천히 떠다니게 하는 반복 드라이버.
  useEffect(() => {
    float.value = withRepeat(
      withTiming(1, { duration: 2600, easing: Easing.inOut(Easing.sin) }),
      -1,
      true,
    );
    return () => cancelAnimation(float);
  }, [float]);

  // Android 뒤로가기로 닫기(RN Modal이 아니라 화면 내부 오버레이라 직접 처리).
  useEffect(() => {
    if (!open) return;
    const subscription = BackHandler.addEventListener('hardwareBackPress', () => {
      onClose();
      return true;
    });
    return () => subscription.remove();
  }, [open, onClose]);

  const dimStyle = useAnimatedStyle(() => ({ opacity: progress.value }));
  const cardEntranceStyle = useAnimatedStyle(() => ({
    opacity: progress.value,
    transform: [{ scale: interpolate(progress.value, [0, 1], [0.15, 1]) }],
  }));
  // 키보드 닫힘: 네비게이션 바를 피하는 하단 여백. 키보드 열림: 키보드 높이만큼 밀어
  // 입력창이 키보드 위에 오게 한다. 둘 중 큰 값을 써 시스템 바에 가리지 않게 한다.
  const bottomSafeArea = insets.bottom + 12;
  const keyboardStyle = useAnimatedStyle(() => ({
    paddingBottom: Math.max(bottomSafeArea, isInputFocused ? keyboard.height.value : 0),
  }));
  // 흰색-민트 그라데이션이 카드 안에서 천천히 대각선으로 드리프트하며 계속 움직인다.
  const gradientStyle = useAnimatedStyle(() => ({
    transform: [
      { translateX: interpolate(float.value, [0, 1], [-18, 18]) },
      { translateY: interpolate(float.value, [0, 1], [115, -115]) },
    ],
  }));

  const canSend = input.trim().length > 0 && !isResponding && !isSending && !isLocating;
  const { resolveForSend } = chatLocation;
  const handleSend = useCallback(async () => {
    if (!canSend) return;
    // 내 위치 기준인데 위치가 만료됐으면 보내기 전에 다시 잰다. 다시 재지 못하면 안내만 띄우고
    // 입력한 질문은 그대로 둔다(사용자가 단지 기준으로 보내거나 다시 시도할 수 있게).
    const location = await resolveForSend();
    if (location === undefined) return;
    send(input, location);
    setInput('');
  }, [canSend, input, resolveForSend, send]);

  if (!rendered) return null;

  return (
    <Animated.View style={styles.overlay}>
      <Animated.View style={[styles.dim, dimStyle]}>
        <Pressable
          accessibilityLabel="챗봇 닫기"
          onPress={onClose}
          style={StyleSheet.absoluteFill}
        />
      </Animated.View>

      <Animated.View
        pointerEvents="box-none"
        style={[
          styles.keyboardWrap,
          { paddingTop: insets.top + 8 },
          keyboardStyle,
        ]}
      >
        <Animated.View style={[styles.card, cardEntranceStyle]}>
          {/* 배경 — 흰색→민트 그라데이션이 천천히 움직인다. 카드 모서리에서 잘리도록
              clip(overflow hidden) 안에 두고, 이동해도 모서리가 드러나지 않게 넉넉히
              키운다. */}
          <View style={styles.clip} pointerEvents="none">
            <AnimatedLinearGradient
              colors={['#FFFFFF', '#FFFFFF', '#CDEEDD', '#EAF7F1']}
              locations={[0, 0.4, 0.75, 1]}
              end={{ x: 1, y: 1 }}
              start={{ x: 0, y: 0 }}
              style={[styles.gradient, gradientStyle]}
            />
            <View style={styles.dogWrap}>
              {/* 정렬된 시트라 36프레임 핑퐁 순환이 매끄럽다. edgeInset은 블리딩 방지. */}
              <SpriteSheetView
                columns={6}
                edgeInset={0.05}
                fps={9}
                pingPong
                rows={6}
                size={210}
                source={MASCOT_SPRITE}
              />
            </View>
          </View>

          {/* 헤더 */}
          <View style={styles.header}>
            <View style={styles.avatar}>
              <SpriteSheetView
                columns={6}
                edgeInset={0.08}
                fps={9}
                pingPong
                rows={6}
                size={38}
                source={MASCOT_SPRITE}
              />
            </View>
            <Text style={styles.headerTitle}>임장 도우미</Text>
            <Pressable
              accessibilityLabel="챗봇 닫기"
              accessibilityRole="button"
              hitSlop={8}
              onPress={onClose}
              style={({ pressed }) => [styles.closeButton, pressed && styles.pressed]}
            >
              <Feather color={INK_COLOR} name="x" size={20} />
            </Pressable>
          </View>

          {/* 메시지 리스트 (배경 강아지가 비치도록 투명) */}
          <ScrollView
            ref={scrollRef}
            contentContainerStyle={styles.messages}
            keyboardShouldPersistTaps="handled"
            onContentSizeChange={() =>
              scrollRef.current?.scrollToEnd({ animated: true })
            }
            showsVerticalScrollIndicator={false}
            style={styles.messageScroll}
          >
            <GreetingBubble />
            {messages.map((message) => (
              <MessageBubble
                key={message.messageId}
                locationBasis={locationBasisByMessageId[message.messageId]}
                message={message}
                onReport={
                  CONTENT_REPORT_ENABLED && isReportableChatbotAnswer(message)
                    ? () => {
                        setReportNotice(null);
                        setReportTarget({
                          targetType: 'CHATBOT_ANSWER',
                          targetId: message.messageId,
                          targetPart: null,
                        });
                      }
                    : undefined
                }
                onOpenTransactions={onOpenTransactions}
                reported={reportedMessageIds.has(message.messageId)}
              />
            ))}
          </ScrollView>

          {error !== null && (
            <Pressable onPress={dismissError} style={styles.errorBanner}>
              <Text style={styles.errorText}>{error}</Text>
            </Pressable>
          )}

          {reportNotice !== null && (
            <Pressable
              accessibilityLiveRegion="polite"
              onPress={() => setReportNotice(null)}
              style={styles.noticeBanner}
            >
              <Text style={styles.noticeText}>{reportNotice}</Text>
            </Pressable>
          )}

          {!isCoreTrack && (
            <LocationNotice
              onClose={chatLocation.switchToApartmentCenter}
              onOpenSettings={() => void openAppSettings()}
              onRetry={() => void chatLocation.requestCurrentLocation()}
              status={chatLocation.status}
            />
          )}

          {/* 질문 기준점 — 단지 중심을 현재 위치처럼 보이게 하지 않도록 항상 표시한다. */}
          {!isCoreTrack && (
            <View style={styles.basisRow}>
              <Pressable
                accessibilityHint={hasCurrentLocation ? '누르면 단지 중심 기준으로 바뀌어요' : undefined}
                accessibilityLabel={`질문 기준: ${locationBasisLabel(chatLocation.location)}`}
                accessibilityRole="button"
                disabled={!hasCurrentLocation}
                onPress={chatLocation.switchToApartmentCenter}
                style={[styles.basisChip, hasCurrentLocation && styles.basisChipActive]}
              >
                <Feather
                  color={hasCurrentLocation ? DARK_GREEN_COLOR : MUTED}
                  name={hasCurrentLocation ? 'navigation' : 'home'}
                  size={12}
                />
                <Text style={[styles.basisChipText, hasCurrentLocation && styles.basisChipTextActive]}>
                  {isLocating ? '현재 위치 확인 중…' : locationBasisLabel(chatLocation.location)}
                </Text>
                {hasCurrentLocation && <Feather color={DARK_GREEN_COLOR} name="x" size={12} />}
              </Pressable>
            </View>
          )}

          {/* 입력창 — 스터디 채팅방과 동일한 톤(그라데이션 입력 + 글래스 보내기 버튼). */}
          <View style={styles.inputRow}>
            {!isCoreTrack && (
              <Pressable
                accessibilityLabel={hasCurrentLocation ? '단지 중심 기준으로 바꾸기' : '내 위치 기준으로 묻기'}
                accessibilityRole="button"
                accessibilityState={{ busy: isLocating, selected: hasCurrentLocation }}
                disabled={isLocating || isResponding}
                onPress={() =>
                  hasCurrentLocation
                    ? chatLocation.switchToApartmentCenter()
                    : void chatLocation.requestCurrentLocation()
                }
                style={({ pressed }) => [
                  styles.sendButton,
                  hasCurrentLocation && styles.locationButtonActive,
                  pressed && styles.pressed,
                ]}
              >
                <GlassSurface tint="#DDF1E4" tintOpacity={0.28} radius={20} intensity={32} />
                {isLocating ? (
                  <ActivityIndicator color={DARK_GREEN_COLOR} size="small" />
                ) : (
                  <Feather
                    color={hasCurrentLocation ? DARK_GREEN_COLOR : MUTED}
                    name="crosshair"
                    size={18}
                  />
                )}
              </Pressable>
            )}
            <View style={styles.textInputWrap}>
              <LinearGradient
                colors={['rgba(255, 255, 255, 0.9)', 'rgba(244, 248, 235, 0.9)']}
                start={{ x: 0, y: 0 }}
                end={{ x: 0, y: 1 }}
                style={StyleSheet.absoluteFill}
              />
              <TextInput
                accessibilityLabel="메시지 입력"
                editable={!isResponding}
                maxLength={1000}
                onBlur={() => setIsInputFocused(false)}
                onChangeText={setInput}
                onFocus={() => setIsInputFocused(true)}
                onSubmitEditing={() => void handleSend()}
                placeholder={isResponding ? '답변을 기다리는 중...' : '메시지 입력...'}
                placeholderTextColor={MUTED}
                returnKeyType="send"
                style={styles.input}
                value={input}
              />
            </View>
            <Pressable
              accessibilityLabel="전송"
              accessibilityRole="button"
              accessibilityState={{ disabled: !canSend }}
              disabled={!canSend}
              onPress={() => void handleSend()}
              style={[styles.sendButton, !canSend && styles.sendButtonDisabled]}
            >
              <GlassSurface tint="#DDF1E4" tintOpacity={0.28} radius={20} intensity={32} />
              <SendIcon />
            </Pressable>
          </View>
        </Animated.View>
      </Animated.View>

      {CONTENT_REPORT_ENABLED && (
        <ContentReportSheet
          onClose={() => setReportTarget(null)}
          onReported={(target, { duplicate }) => {
            setReportTarget(null);
            setReportedMessageIds((previous) => new Set(previous).add(target.targetId));
            setReportNotice(
              duplicate
                ? '이미 신고한 답변이에요. 운영자가 확인할게요.'
                : '신고를 보냈어요. 운영자가 확인할게요.',
            );
          }}
          target={reportTarget}
        />
      )}
    </Animated.View>
  );
}

// 스터디 채팅방(chat/[roomId].tsx)의 보내기 아이콘과 동일한 화살표.
function SendIcon() {
  return (
    <Svg
      fill="none"
      height={18}
      stroke={MUTED}
      strokeWidth={2}
      viewBox="0 0 24 24"
      width={18}
    >
      <Path
        d="M5 12h14M13 6l6 6-6 6"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </Svg>
  );
}

function GreetingBubble() {
  return (
    <View>
      <View style={[styles.bubbleRow, styles.rowLeft]}>
        <View style={[styles.bubble, styles.bubbleBot]}>
          <Text style={styles.botText}>
            안녕하세요! 임장 도우미예요.{'\n'}궁금한 아파트나 임장 정보가 있다면 편하게
            물어보세요.
          </Text>
        </View>
      </View>
      {/* AI 사용 안내는 첫 인사말 말풍선 바로 아래 한 번만 둔다(답변마다 붙이지 않음, 2026-11-11 사용자 결정). */}
      <Text style={styles.greetingNote}>
        답변은 AI가 작성해요. 중요한 정보는 한 번 더 확인해 주세요.
      </Text>
    </View>
  );
}

const LOCATION_NOTICE_COPY: Partial<
  Record<ChatbotLocationStatus, { text: string; action: 'settings' | 'retry' | null }>
> = {
  denied: { text: '위치 권한을 허용하지 않아 단지 중심 기준으로 답할게요.', action: null },
  blocked: {
    text: '위치 권한이 꺼져 있어요. 기기 설정에서 켤 수 있고, 지금은 단지 중심 기준으로 답할게요.',
    action: 'settings',
  },
  'services-off': {
    text: '휴대폰 위치(GPS)가 꺼져 있어요. 켜고 다시 시도하거나 단지 중심 기준으로 물어보세요.',
    action: 'retry',
  },
  inaccurate: {
    text: '위치가 정확하지 않아요(오차 100m 초과). 다시 재거나 단지 중심 기준으로 물어보세요.',
    action: 'retry',
  },
  failed: {
    text: '현재 위치를 확인하지 못했어요. 다시 시도하거나 단지 중심 기준으로 물어보세요.',
    action: 'retry',
  },
};

/** 위치를 쓰지 못한 이유와 다음 행동. 이때 기준점은 이미 단지 중심으로 돌아가 있다. */
function LocationNotice({
  status,
  onOpenSettings,
  onRetry,
  onClose,
}: {
  status: ChatbotLocationStatus;
  onOpenSettings: () => void;
  onRetry: () => void;
  onClose: () => void;
}) {
  const copy = LOCATION_NOTICE_COPY[status];
  if (!copy) return null;

  return (
    <View accessibilityLiveRegion="polite" style={styles.errorBanner}>
      <Text style={styles.errorText}>{copy.text}</Text>
      <View style={styles.noticeActions}>
        {copy.action === 'settings' && (
          <Pressable accessibilityRole="button" hitSlop={6} onPress={onOpenSettings}>
            <Text style={styles.noticeAction}>기기 설정 열기</Text>
          </Pressable>
        )}
        {copy.action === 'retry' && (
          <Pressable accessibilityRole="button" hitSlop={6} onPress={onRetry}>
            <Text style={styles.noticeAction}>다시 시도</Text>
          </Pressable>
        )}
        <Pressable accessibilityRole="button" hitSlop={6} onPress={onClose}>
          <Text style={styles.noticeAction}>닫기</Text>
        </Pressable>
      </View>
    </View>
  );
}

function PhotoStrip({ message }: { message: ChatbotMessage }) {
  // 만료 판정 기준 시각은 카드를 처음 그릴 때 한 번만 잡습니다(렌더마다 바뀌지 않게).
  const [now] = useState(() => Date.now());
  // 크게 보기(FE-048). null 이면 닫힘. 챗봇 화면 위에 따로 뜨는 모달이라 닫아도 대화·스크롤은 그대로다.
  const [viewerStartIndex, setViewerStartIndex] = useState<number | null>(null);
  const photos = selectDisplayPhotos(message.photos, now);
  if (photos.length === 0) {
    return null;
  }
  return (
    <>
      <ScrollView
        horizontal
        showsHorizontalScrollIndicator={false}
        style={styles.photoStrip}
        contentContainerStyle={styles.photoStripContent}
      >
        {photos.map((photo, index) => (
          <Pressable
            key={photo.photoId}
            accessibilityHint="사진을 크게 봐요"
            accessibilityLabel={photo.caption || '임장 사진'}
            accessibilityRole="imagebutton"
            onPress={() => setViewerStartIndex(index)}
            style={({ pressed }) => [styles.photoItem, pressed && styles.photoItemPressed]}
          >
            <Image resizeMode="cover" source={{ uri: photo.url }} style={styles.photoImage} />
            {photo.caption.length > 0 && (
              <Text numberOfLines={2} style={styles.photoCaption}>
                {photo.caption}
              </Text>
            )}
          </Pressable>
        ))}
      </ScrollView>
      {/* 만료된 사진은 selectDisplayPhotos 가 이미 뺐다. 화면에 보인 사본 주소만 넘긴다. */}
      <FullscreenImageViewer
        images={photos.map((photo) => photo.url)}
        key={viewerStartIndex ?? 'closed'}
        labelPrefix="임장 사진"
        onClose={() => setViewerStartIndex(null)}
        startIndex={viewerStartIndex}
      />
    </>
  );
}

function PlaceCards({ message }: { message: ChatbotMessage }) {
  const [expanded, setExpanded] = useState(false);
  const display = buildPlaceSearchDisplay(message.placeSearch);
  if (display === null) {
    return null;
  }
  const visible = expanded ? display.places : display.places.slice(0, MAX_VISIBLE_PLACES);
  return (
    <View style={styles.placeBox}>
      <Text style={styles.placeTitle}>{display.title}</Text>
      {display.message !== null && <Text style={styles.placeMessage}>{display.message}</Text>}
      {visible.map((place) => {
        const category = shortCategory(place.category);
        const meta = [category, place.distanceLabel].filter((part) => part && part.length > 0).join(' · ');
        const content = (
          <>
            <View style={styles.placeTextColumn}>
              <Text numberOfLines={1} style={styles.placeName}>
                {place.name}
              </Text>
              {meta.length > 0 && <Text style={styles.placeMeta}>{meta}</Text>}
              {place.walkingLabel !== null && <Text style={styles.placeMeta}>{place.walkingLabel}</Text>}
              {place.address !== null && (
                <Text numberOfLines={1} style={styles.placeMeta}>
                  {place.address}
                </Text>
              )}
            </View>
            {place.mapUrl !== null && <Feather color={DARK_GREEN_COLOR} name="map-pin" size={14} />}
          </>
        );
        const mapUrl = place.mapUrl;
        return mapUrl === null ? (
          <View key={place.placeId} style={styles.placeRow}>
            {content}
          </View>
        ) : (
          <Pressable
            key={place.placeId}
            accessibilityLabel={`${place.name} 카카오맵에서 보기`}
            accessibilityRole="link"
            onPress={() => {
              void Linking.openURL(mapUrl).catch(() => undefined);
            }}
            style={({ pressed }) => [styles.placeRow, pressed && styles.pressed]}
          >
            {content}
          </Pressable>
        );
      })}
      {!expanded && display.hiddenCount > 0 && (
        <Pressable accessibilityRole="button" hitSlop={6} onPress={() => setExpanded(true)}>
          <Text style={styles.placeMore}>{`${display.hiddenCount}곳 더 보기`}</Text>
        </Pressable>
      )}
      {display.walkingNote !== null && <Text style={styles.placeNotice}>{display.walkingNote}</Text>}
      {display.notice !== null && <Text style={styles.placeNotice}>{display.notice}</Text>}
    </View>
  );
}

function MessageBubble({
  message,
  locationBasis,
  onReport,
  onOpenTransactions,
  reported = false,
}: {
  message: ChatbotMessage;
  locationBasis?: 'apartment' | 'current';
  /** 신고할 수 있는 답변일 때만 넘긴다(FE-014). */
  onReport?: () => void;
  onOpenTransactions?: (filter: TransactionLinkFilter) => void;
  reported?: boolean;
}) {
  const isUser = message.role === 'USER';
  const isPending =
    message.status === 'PENDING' || message.status === 'PROCESSING';
  const isFailed = message.status === 'FAILED';
  const transactionLink =
    !isFailed && onOpenTransactions ? findTransactionLink(message.sources) : null;

  if (isUser) {
    return (
      <View style={[styles.bubbleRow, styles.rowRight]}>
        <View style={styles.userColumn}>
          <View style={[styles.bubble, styles.bubbleUser, styles.bubbleUserInColumn]}>
            <Text style={styles.userText}>{message.content}</Text>
          </View>
          {locationBasis === 'current' && (
            <Text style={styles.userBasisText}>내 위치 기준으로 물었어요</Text>
          )}
        </View>
      </View>
    );
  }

  return (
    <View style={[styles.bubbleRow, styles.rowLeft]}>
      <View style={[styles.bubble, styles.bubbleBot, isFailed && styles.bubbleFailed]}>
        {isPending ? (
          <ActivityIndicator color={DARK_GREEN_COLOR} size="small" />
        ) : (
          <>
            <Text style={[styles.botText, isFailed && styles.failText]}>
              {isFailed
                ? (message.failReason ?? '답변을 생성하지 못했어요. 다시 질문해 주세요.')
                : message.content}
            </Text>
            {!isFailed && <PhotoStrip message={message} />}
            {!isFailed && <PlaceCards message={message} />}
            {!isFailed && message.basisLabel !== null && (
              <View style={styles.badge}>
                <Text style={styles.badgeText}>{message.basisLabel}</Text>
              </View>
            )}
            {transactionLink !== null && onOpenTransactions && (
              <Pressable
                accessibilityLabel="이 조건의 실거래 목록 보기"
                accessibilityRole="button"
                hitSlop={6}
                onPress={() => onOpenTransactions(transactionLink)}
                style={({ pressed }) => [styles.transactionLink, pressed && styles.pressed]}
              >
                <Feather color={DARK_GREEN_COLOR} name="list" size={13} />
                <Text style={styles.transactionLinkText}>실거래 보기</Text>
              </Pressable>
            )}
            {reported ? (
              <Text style={styles.reportDoneText}>신고했어요</Text>
            ) : (
              onReport && (
                <Pressable
                  accessibilityLabel="이 답변 신고하기"
                  accessibilityRole="button"
                  hitSlop={8}
                  onPress={onReport}
                  style={({ pressed }) => [styles.reportButton, pressed && styles.pressed]}
                >
                  <Feather color={MUTED} name="flag" size={11} />
                  <Text style={styles.reportButtonText}>신고</Text>
                </Pressable>
              )
            )}
          </>
        )}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  overlay: {
    position: 'absolute',
    top: 0,
    left: 0,
    right: 0,
    bottom: 0,
    // 화면 트리 내부 오버레이라 다른 요소(탭바 등) 위에 오도록 최상단으로.
    zIndex: 100,
    elevation: 100,
  },
  dim: {
    position: 'absolute',
    top: 0,
    left: 0,
    right: 0,
    bottom: 0,
    backgroundColor: DIM_COLOR,
  },
  keyboardWrap: {
    flex: 1,
    paddingHorizontal: 14,
    justifyContent: 'flex-end',
  },
  card: {
    flex: 1,
    borderRadius: 26,
    backgroundColor: '#FFFFFF',
    transformOrigin: 'right bottom',
    boxShadow: '0px 18px 40px rgba(16, 39, 30, 0.28)',
  },
  clip: {
    position: 'absolute',
    top: 0,
    left: 0,
    right: 0,
    bottom: 0,
    borderRadius: 26,
    overflow: 'hidden',
  },
  gradient: {
    position: 'absolute',
    top: -130,
    left: -130,
    right: -130,
    bottom: -130,
  },
  dogWrap: {
    position: 'absolute',
    left: 0,
    right: 0,
    bottom: '20%',
    alignItems: 'center',
    opacity: 0.96,
  },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    paddingHorizontal: 18,
    paddingTop: 16,
    paddingBottom: 12,
  },
  avatar: {
    width: 38,
    height: 38,
    borderRadius: 19,
    overflow: 'hidden',
    backgroundColor: BOT_BUBBLE_BG,
  },
  headerTitle: {
    flex: 1,
    color: INK_COLOR,
    fontSize: 17,
    fontFamily: 'IBMPlexSansKR_700Bold',
    letterSpacing: -0.3,
  },
  closeButton: {
    width: 32,
    height: 32,
    borderRadius: 16,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: INPUT_BG,
  },
  messageScroll: { flex: 1 },
  messages: {
    paddingHorizontal: 16,
    paddingTop: 6,
    paddingBottom: 14,
    gap: 10,
  },
  bubbleRow: { flexDirection: 'row' },
  rowLeft: { justifyContent: 'flex-start' },
  rowRight: { justifyContent: 'flex-end' },
  bubble: {
    maxWidth: '82%',
    paddingHorizontal: 14,
    paddingVertical: 11,
    borderRadius: 18,
  },
  bubbleBot: {
    backgroundColor: BOT_BUBBLE_BG,
    borderTopLeftRadius: 6,
  },
  bubbleUser: {
    backgroundColor: USER_BUBBLE_BG,
    borderTopRightRadius: 6,
  },
  bubbleFailed: {
    backgroundColor: '#FDECEC',
  },
  botText: {
    color: BOT_TEXT_COLOR,
    fontSize: 14.5,
    lineHeight: 21,
    fontFamily: 'IBMPlexSansKR_400Regular',
  },
  userText: {
    color: '#FFFFFF',
    fontSize: 14.5,
    lineHeight: 21,
    fontFamily: 'IBMPlexSansKR_400Regular',
  },
  failText: { color: '#C4342B' },
  photoStrip: { marginTop: 8 },
  photoStripContent: { gap: 8 },
  photoItem: { width: 132 },
  photoItemPressed: { opacity: 0.75 },
  photoImage: {
    width: 132,
    height: 99,
    borderRadius: 10,
    backgroundColor: BADGE_BG,
  },
  photoCaption: {
    marginTop: 4,
    color: MUTED,
    fontSize: 11,
    lineHeight: 15,
    fontFamily: 'IBMPlexSansKR_400Regular',
  },
  // 사진 설명과 같은 크기·서체. 색만 민트 말풍선 위에서 읽히도록 체크리스트·리포트 안내와 같은 회색.
  greetingNote: {
    marginTop: 6,
    paddingHorizontal: 4,
    color: AI_CAPTION_COLOR,
    fontSize: 11,
    lineHeight: 15,
    fontFamily: 'IBMPlexSansKR_400Regular',
  },
  badge: {
    alignSelf: 'flex-start',
    marginTop: 8,
    paddingHorizontal: 9,
    paddingVertical: 3,
    borderRadius: 10,
    backgroundColor: BADGE_BG,
  },
  badgeText: {
    color: DARK_GREEN_COLOR,
    fontSize: 11,
    fontFamily: 'IBMPlexSansKR_600SemiBold',
  },
  errorBanner: {
    marginHorizontal: 16,
    marginBottom: 8,
    paddingHorizontal: 12,
    paddingVertical: 9,
    borderRadius: 12,
    backgroundColor: '#FDECEC',
  },
  errorText: {
    color: '#C4342B',
    fontSize: 12.5,
    fontFamily: 'IBMPlexSansKR_400Regular',
  },
  // 답변 신고(FE-014). 근거 배지 아래 작은 회색 글자로 두어 답변 읽기를 방해하지 않는다.
  placeBox: {
    marginTop: 8,
    gap: 6,
  },
  placeTitle: {
    color: MUTED,
    fontSize: 11,
    fontFamily: 'IBMPlexSansKR_600SemiBold',
  },
  placeMessage: {
    color: BOT_TEXT_COLOR,
    fontSize: 12,
    lineHeight: 17,
    fontFamily: 'IBMPlexSansKR_400Regular',
  },
  placeRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    paddingHorizontal: 10,
    paddingVertical: 8,
    borderRadius: 10,
    backgroundColor: '#FFFFFF',
  },
  placeTextColumn: { flex: 1, gap: 1 },
  placeName: {
    color: INK_COLOR,
    fontSize: 13,
    fontFamily: 'IBMPlexSansKR_600SemiBold',
  },
  placeMeta: {
    color: MUTED,
    fontSize: 11,
    lineHeight: 15,
    fontFamily: 'IBMPlexSansKR_400Regular',
  },
  placeMore: {
    color: DARK_GREEN_COLOR,
    fontSize: 12,
    fontFamily: 'IBMPlexSansKR_600SemiBold',
  },
  placeNotice: {
    color: MUTED,
    fontSize: 11,
    lineHeight: 15,
    fontFamily: 'IBMPlexSansKR_400Regular',
  },
  transactionLink: {
    flexDirection: 'row',
    alignItems: 'center',
    alignSelf: 'flex-start',
    gap: 5,
    marginTop: 8,
    paddingHorizontal: 10,
    paddingVertical: 6,
    borderRadius: 10,
    borderWidth: 1,
    borderColor: BADGE_BG,
    backgroundColor: '#FFFFFF',
  },
  transactionLinkText: {
    color: DARK_GREEN_COLOR,
    fontSize: 12,
    fontFamily: 'IBMPlexSansKR_600SemiBold',
  },
  reportButton: {
    flexDirection: 'row',
    alignItems: 'center',
    alignSelf: 'flex-end',
    gap: 3,
    marginTop: 8,
  },
  reportButtonText: {
    color: MUTED,
    fontSize: 11,
    fontFamily: 'IBMPlexSansKR_600SemiBold',
  },
  reportDoneText: {
    alignSelf: 'flex-end',
    marginTop: 8,
    color: MUTED,
    fontSize: 11,
    fontFamily: 'IBMPlexSansKR_600SemiBold',
  },
  noticeBanner: {
    marginHorizontal: 16,
    marginBottom: 8,
    paddingHorizontal: 12,
    paddingVertical: 9,
    borderRadius: 12,
    backgroundColor: BADGE_BG,
  },
  noticeText: {
    color: DARK_GREEN_COLOR,
    fontSize: 12.5,
    fontFamily: 'IBMPlexSansKR_400Regular',
  },
  noticeActions: {
    flexDirection: 'row',
    justifyContent: 'flex-end',
    gap: 14,
    marginTop: 6,
  },
  noticeAction: {
    color: '#C4342B',
    fontSize: 12.5,
    fontFamily: 'IBMPlexSansKR_600SemiBold',
  },
  // 질문 기준점 표시. 기본(단지 중심)은 입력창과 같은 회색 톤, 내 위치 기준은 근거 배지와 같은 민트 톤.
  basisRow: {
    flexDirection: 'row',
    paddingHorizontal: 16,
  },
  basisChip: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 5,
    paddingHorizontal: 10,
    paddingVertical: 4,
    borderRadius: 10,
    backgroundColor: INPUT_BG,
  },
  basisChipActive: {
    backgroundColor: BADGE_BG,
  },
  basisChipText: {
    color: MUTED,
    fontSize: 11,
    fontFamily: 'IBMPlexSansKR_600SemiBold',
  },
  basisChipTextActive: {
    color: DARK_GREEN_COLOR,
  },
  userColumn: {
    maxWidth: '82%',
    alignItems: 'flex-end',
  },
  // 열 안에서는 열 너비(82%)가 이미 제한하므로 말풍선 자체 제한은 푼다.
  bubbleUserInColumn: {
    maxWidth: '100%',
  },
  userBasisText: {
    marginTop: 4,
    color: MUTED,
    fontSize: 11,
    fontFamily: 'IBMPlexSansKR_600SemiBold',
  },
  inputRow: {
    flexDirection: 'row',
    alignItems: 'flex-end',
    gap: 8,
    paddingHorizontal: 14,
    paddingTop: 8,
    paddingBottom: 14,
  },
  // 입력창은 은은한 세로 그라데이션 + 흰 rim (스터디 채팅방과 동일 톤).
  textInputWrap: {
    flex: 1,
    minHeight: 40,
    borderRadius: 18,
    overflow: 'hidden',
    borderWidth: 1,
    borderColor: 'rgba(255, 255, 255, 0.85)',
    justifyContent: 'center',
  },
  input: {
    maxHeight: 120,
    paddingHorizontal: 14,
    paddingVertical: 9,
    color: INK_COLOR,
    fontSize: 14.5,
    fontFamily: 'IBMPlexSansKR_400Regular',
  },
  // 보내기 버튼 — 글래스 원형(스터디 채팅방 iconButton과 동일 톤).
  sendButton: {
    width: 40,
    height: 40,
    borderRadius: 20,
    alignItems: 'center',
    justifyContent: 'center',
    overflow: 'hidden',
    borderWidth: 1,
    borderColor: 'rgba(255, 255, 255, 0.9)',
    backgroundColor: 'rgba(255, 255, 255, 0.22)',
    boxShadow: '0px 6px 16px rgba(31, 95, 85, 0.14)',
  },
  sendButtonDisabled: {
    opacity: 0.5,
  },
  locationButtonActive: {
    backgroundColor: BADGE_BG,
  },
  pressed: { opacity: 0.7 },
});
