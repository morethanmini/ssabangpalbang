import Ionicons from '@expo/vector-icons/Ionicons';
import { useRef, useState, type RefObject } from 'react';
import {
  Image,
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
  type AccessibilityActionEvent,
  type NativeScrollEvent,
  type NativeSyntheticEvent,
  type ImageURISource,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  LABEL_COLOR,
  SOFT_BACKGROUND_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import { galleryIndexForOffset, galleryStep, galleryView, type AdPhoto } from './adPhotos';
import { useAdPhotos } from './useAdPhotos';

export type AdImageSource = (photo: AdPhoto) => ImageURISource | null;

export interface AdPhotoGalleryProps {
  photos: unknown;
  representativeId?: string | null;
  accessibilityLabel: string;
  /** Presale UI review only; other existing detail screens retain their current controls. */
  swipe?: boolean;
  imageSource?: AdImageSource;
}
export function AdPhotoGallery({
  photos: input,
  representativeId,
  accessibilityLabel,
  swipe = false,
  imageSource,
}: AdPhotoGalleryProps) {
  const photos = useAdPhotos(input);
  // New target, order, representative or signed URL resets image failures and selection, not a stale index.
  const signature = JSON.stringify([photos, representativeId]);
  if (!photos.length) return null;
  if (swipe)
    return (
      <SwipeGallery
        key={signature}
        photos={photos}
        representativeId={representativeId}
        accessibilityLabel={accessibilityLabel}
        imageSource={imageSource}
      />
    );
  return (
    <Gallery
      key={signature}
      photos={photos}
      representativeId={representativeId}
      accessibilityLabel={accessibilityLabel}
      imageSource={imageSource}
    />
  );
}
function SwipeGallery({
  photos,
  representativeId,
  accessibilityLabel,
  imageSource,
}: {
  photos: readonly AdPhoto[];
  representativeId?: string | null;
  accessibilityLabel: string;
  imageSource?: AdImageSource;
}) {
  const [activeId, setActiveId] = useState<string | null>(null),
    [failed, setFailed] = useState<string[]>([]),
    [width, setWidth] = useState(0),
    [fullscreen, setFullscreen] = useState(false);
  const pager = useRef<ScrollView>(null);
  const view = galleryView(photos, representativeId, activeId, failed),
    available = photos.filter((photo) => !failed.includes(photo.url));
  const selectPage = (event: NativeSyntheticEvent<NativeScrollEvent>) => {
    if (fullscreen) return;
    const index = galleryIndexForOffset(event.nativeEvent.contentOffset.x, width, available.length);
    if (index !== null) setActiveId(available[index]!.id);
  };
  const openPhoto = (photoId: string) => {
    if (!available.some((photo) => photo.id === photoId)) return;
    setActiveId(photoId);
    setFullscreen(true);
  };
  const closeViewer = () => {
    setFullscreen(false);
  };
  const adjustPage = (event: AccessibilityActionEvent) => {
    const action = event.nativeEvent.actionName;
    if ((action !== 'increment' && action !== 'decrement') || !Number.isFinite(width) || width <= 0)
      return;
    const index = galleryStep(view.index, action === 'increment' ? 1 : -1, view.count),
      photo = available[index];
    if (!photo) return;
    pager.current?.scrollTo({ x: index * width, y: 0, animated: true });
    setActiveId(photo.id);
  };
  const accessibilityAction = (event: AccessibilityActionEvent) => {
    if (event.nativeEvent.actionName === 'activate' && view.photo) openPhoto(view.photo.id);
    else adjustPage(event);
  };
  // Retry only on an explicit action, with the current imageSource. Keep selection/revision stable.
  const retryControl =
    failed.length > 0 ? (
      <Pressable
        accessibilityRole="button"
        accessibilityLabel="광고 사진 다시 불러오기"
        onPress={() => setFailed([])}
        style={styles.retry}
      >
        <Text style={styles.label}>사진 다시 불러오기</Text>
      </Pressable>
    ) : null;
  if (!view.photo)
    return (
      <View style={styles.fallback}>
        <Ionicons name="image-outline" size={20} color={LABEL_COLOR} />
        <Text style={styles.label}>사진을 불러올 수 없어요</Text>
        {retryControl}
      </View>
    );
  return (
    <View style={styles.root}>
      <View
        style={styles.imageBox}
        accessible
        accessibilityRole={available.length > 1 ? 'adjustable' : 'button'}
        accessibilityLabel={`${accessibilityLabel}, 사진 ${view.index + 1}/${view.count}`}
        accessibilityValue={{
          min: 1,
          max: view.count,
          now: view.index + 1,
          text: `${view.index + 1}/${view.count}`,
        }}
        accessibilityHint="사진을 누르면 전체화면으로 볼 수 있어요. 좌우로 밀어서 사진을 넘길 수 있어요"
        accessibilityActions={[
          { name: 'activate', label: '사진 전체화면으로 보기' },
          ...(available.length > 1
            ? [
                { name: 'increment', label: '다음 사진' },
                { name: 'decrement', label: '이전 사진' },
              ]
            : []),
        ]}
        onAccessibilityAction={accessibilityAction}
        onAccessibilityTap={() => {
          if (view.photo) openPhoto(view.photo.id);
        }}
        onLayout={({ nativeEvent }) => {
          const next = nativeEvent.layout.width;
          if (Number.isFinite(next) && next > 0) setWidth(next);
        }}
      >
        {width > 0 ? (
          <PhotoPager
            // Recreate after closing so modal focus restoration cannot scroll an old thumbnail back.
            key={JSON.stringify([available.map((photo) => photo.url), width, fullscreen])}
            pagerRef={pager}
            photos={available}
            width={width}
            height={190}
            fit="cover"
            initialIndex={view.index}
            accessibilityLabel={accessibilityLabel}
            onScroll={selectPage}
            onPhotoPress={openPhoto}
            imageSource={imageSource}
            onError={(url) => setFailed((old) => (old.includes(url) ? old : [...old, url]))}
          />
        ) : null}
        <View pointerEvents="none" style={styles.counter}>
          <Text accessibilityLiveRegion="polite" style={styles.counterText}>
            {view.index + 1}/{view.count}
          </Text>
        </View>
      </View>
      {retryControl}
      {fullscreen ? (
        <FullscreenGallery
          visible={fullscreen}
          photos={available}
          activeId={view.photo.id}
          accessibilityLabel={accessibilityLabel}
          onSelect={setActiveId}
          onClose={closeViewer}
          imageSource={imageSource}
          onError={(url) => setFailed((old) => (old.includes(url) ? old : [...old, url]))}
        />
      ) : null}
    </View>
  );
}
function FullscreenGallery({
  visible,
  photos,
  activeId,
  accessibilityLabel,
  onSelect,
  onClose,
  onError,
  imageSource,
}: {
  visible: boolean;
  photos: readonly AdPhoto[];
  activeId: string;
  accessibilityLabel: string;
  onSelect: (id: string) => void;
  onClose: () => void;
  onError: (url: string) => void;
  imageSource?: AdImageSource;
}) {
  const insets = useSafeAreaInsets(),
    pager = useRef<ScrollView>(null);
  const [viewport, setViewport] = useState({ width: 0, height: 0 });
  const view = galleryView(photos, null, activeId, []);
  const selectPage = (event: NativeSyntheticEvent<NativeScrollEvent>) => {
    const index = galleryIndexForOffset(
      event.nativeEvent.contentOffset.x,
      viewport.width,
      photos.length,
    );
    if (visible && index !== null) onSelect(photos[index]!.id);
  };
  const adjustPage = (event: AccessibilityActionEvent) => {
    const action = event.nativeEvent.actionName;
    if (!visible || (action !== 'increment' && action !== 'decrement') || viewport.width <= 0)
      return;
    const index = galleryStep(view.index, action === 'increment' ? 1 : -1, view.count),
      photo = photos[index];
    if (!photo) return;
    onSelect(photo.id);
    pager.current?.scrollTo({ x: index * viewport.width, y: 0, animated: true });
  };
  return (
    <Modal
      visible={visible}
      onRequestClose={onClose}
      animationType="fade"
      presentationStyle="fullScreen"
      statusBarTranslucent
      navigationBarTranslucent
    >
      <View
        accessibilityViewIsModal
        style={[styles.fullscreen, { paddingTop: insets.top, paddingBottom: insets.bottom }]}
      >
        <View style={styles.fullscreenHeader}>
          <Text style={styles.fullscreenTitle}>사진 보기</Text>
          <Pressable
            accessibilityRole="button"
            accessibilityLabel="사진 전체화면 닫기"
            onPress={onClose}
            style={styles.close}
            hitSlop={4}
          >
            <Ionicons name="close" size={26} color={SURFACE_COLOR} />
          </Pressable>
        </View>
        <View
          style={styles.fullscreenViewport}
          accessible={photos.length > 1}
          accessibilityRole={photos.length > 1 ? 'adjustable' : undefined}
          accessibilityLabel={`${accessibilityLabel}, 전체화면 사진 ${view.index + 1}/${view.count}`}
          accessibilityValue={{
            min: 1,
            max: view.count,
            now: view.index + 1,
            text: `${view.index + 1}/${view.count}`,
          }}
          accessibilityActions={
            photos.length > 1
              ? [
                  { name: 'increment', label: '다음 사진' },
                  { name: 'decrement', label: '이전 사진' },
                ]
              : undefined
          }
          onAccessibilityAction={adjustPage}
          onLayout={({ nativeEvent }) => {
            const { width, height } = nativeEvent.layout;
            if (width > 0 && height > 0) setViewport({ width, height });
          }}
        >
          {viewport.width > 0 && viewport.height > 0 ? (
            <PhotoPager
              key={JSON.stringify([photos.map((photo) => photo.url), viewport])}
              pagerRef={pager}
              photos={photos}
              width={viewport.width}
              height={viewport.height}
              fit="contain"
              initialIndex={view.index}
              accessibilityLabel={`${accessibilityLabel} 전체화면`}
              onScroll={selectPage}
              onError={onError}
              imageSource={imageSource}
            />
          ) : null}
          {view.photo ? (
            <View pointerEvents="none" style={styles.fullscreenCounter}>
              <Text accessibilityLiveRegion="polite" style={styles.counterText}>
                {view.index + 1}/{view.count}
              </Text>
            </View>
          ) : null}
        </View>
      </View>
    </Modal>
  );
}
function PhotoPager({
  photos,
  width,
  initialIndex,
  pagerRef,
  accessibilityLabel,
  onScroll,
  onError,
  height = 190,
  fit = 'cover',
  onPhotoPress,
  imageSource,
}: {
  photos: readonly AdPhoto[];
  width: number;
  initialIndex: number;
  pagerRef: RefObject<ScrollView | null>;
  accessibilityLabel: string;
  onScroll: (event: NativeSyntheticEvent<NativeScrollEvent>) => void;
  onError: (url: string) => void;
  height?: number;
  fit?: 'cover' | 'contain';
  onPhotoPress?: (photoId: string) => void;
  imageSource?: AdImageSource;
}) {
  // Only initialize position on mount/resize/photo-set change. A counter update during a drag
  // must not rewrite native contentOffset and pull the finger to a page boundary mid-gesture.
  const [initialOffset] = useState(() => ({ x: initialIndex * width, y: 0 }));
  const initialized = useRef(false);
  const initialize = () => {
    if (initialized.current || !pagerRef.current) return;
    initialized.current = true;
    pagerRef.current.scrollTo({ ...initialOffset, animated: false });
  };
  return (
    <ScrollView
      ref={pagerRef}
      horizontal
      pagingEnabled
      showsHorizontalScrollIndicator={false}
      scrollEnabled={photos.length > 1}
      contentOffset={initialOffset}
      onContentSizeChange={initialize}
      onScroll={onScroll}
      onMomentumScrollEnd={onScroll}
      scrollEventThrottle={16}
      style={styles.swipeStrip}
    >
      {photos.map((photo, index) => {
        const image = (
          <Image
            key={photo.url}
            source={(imageSource ? imageSource(photo) : { uri: photo.url }) ?? undefined}
            resizeMode={fit}
            style={{ width, height }}
            accessibilityLabel={`${accessibilityLabel}, 사진 ${index + 1}/${photos.length}`}
            accessibilityIgnoresInvertColors
            onError={() => onError(photo.url)}
          />
        );
        return onPhotoPress ? (
          <Pressable
            key={photo.url}
            onPress={() => onPhotoPress(photo.id)}
            accessibilityRole="button"
            accessibilityLabel={`${accessibilityLabel}, 사진 ${index + 1} 전체화면으로 보기`}
            style={{ width, height }}
          >
            {image}
          </Pressable>
        ) : (
          image
        );
      })}
    </ScrollView>
  );
}
function Gallery({
  photos,
  representativeId,
  accessibilityLabel,
  imageSource,
}: {
  photos: readonly AdPhoto[];
  representativeId?: string | null;
  accessibilityLabel: string;
  imageSource?: AdImageSource;
}) {
  const [activeId, setActiveId] = useState<string | null>(null),
    [failed, setFailed] = useState<string[]>([]);
  const view = galleryView(photos, representativeId, activeId, failed),
    available = photos.filter((photo) => !failed.includes(photo.url));
  if (!view.photo)
    return (
      <View style={styles.fallback}>
        <Ionicons name="image-outline" size={20} color={LABEL_COLOR} />
        <Text style={styles.label}>사진을 불러올 수 없어요</Text>
      </View>
    );
  return (
    <View style={styles.root}>
      <View style={styles.imageBox}>
        <Image
          key={view.photo.url}
          source={(imageSource ? imageSource(view.photo) : { uri: view.photo.url }) ?? undefined}
          style={StyleSheet.absoluteFill}
          resizeMode="cover"
          accessibilityLabel={`${accessibilityLabel}, 사진 ${view.index + 1}/${view.count}`}
          accessibilityIgnoresInvertColors
          onError={() =>
            setFailed((old) => (old.includes(view.photo!.url) ? old : [...old, view.photo!.url]))
          }
        />
      </View>
      <View style={styles.controls}>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="이전 광고 사진"
          accessibilityState={{ disabled: view.index === 0 }}
          disabled={view.index === 0}
          hitSlop={4}
          style={[styles.button, view.index === 0 && styles.disabled]}
          onPress={() => setActiveId(available[galleryStep(view.index, -1, view.count)]!.id)}
        >
          <Ionicons name="chevron-back" size={20} color={DARK_GREEN_COLOR} />
        </Pressable>
        <Text accessibilityLiveRegion="polite" style={styles.label}>
          {view.index + 1} / {view.count}
        </Text>
        <Pressable
          accessibilityRole="button"
          accessibilityLabel="다음 광고 사진"
          accessibilityState={{ disabled: view.index === view.count - 1 }}
          disabled={view.index === view.count - 1}
          hitSlop={4}
          style={[styles.button, view.index === view.count - 1 && styles.disabled]}
          onPress={() => setActiveId(available[galleryStep(view.index, 1, view.count)]!.id)}
        >
          <Ionicons name="chevron-forward" size={20} color={DARK_GREEN_COLOR} />
        </Pressable>
      </View>
    </View>
  );
}
const styles = StyleSheet.create({
  retry: { minHeight: 44, justifyContent: 'center', alignItems: 'center', paddingHorizontal: 12 },
  fullscreen: { flex: 1, backgroundColor: '#000' },
  fullscreenHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 12,
    paddingVertical: 6,
  },
  fullscreenTitle: { color: SURFACE_COLOR, fontSize: 14, paddingLeft: 8 },
  close: { width: 44, height: 44, alignItems: 'center', justifyContent: 'center' },
  fullscreenViewport: { flex: 1 },
  fullscreenCounter: {
    position: 'absolute',
    right: 12,
    bottom: 12,
    borderRadius: 10,
    paddingHorizontal: 8,
    paddingVertical: 4,
    backgroundColor: 'rgba(255,255,255,0.16)',
  },
  root: {
    borderRadius: 16,
    overflow: 'hidden',
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SURFACE_COLOR,
  },
  imageBox: { height: 190, backgroundColor: SOFT_BACKGROUND_COLOR },
  swipeStrip: { flex: 1 },
  counter: {
    position: 'absolute',
    right: 8,
    bottom: 8,
    borderRadius: 10,
    paddingHorizontal: 7,
    paddingVertical: 3,
    backgroundColor: 'rgba(16, 39, 30, 0.72)',
  },
  counterText: { color: SURFACE_COLOR, fontSize: 10, lineHeight: 14 },
  controls: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 12,
    paddingHorizontal: 10,
    minHeight: 48,
    paddingVertical: 4,
  },
  button: { width: 44, height: 44, alignItems: 'center', justifyContent: 'center' },
  disabled: { opacity: 0.3 },
  label: { color: LABEL_COLOR, fontSize: 13, lineHeight: 20, flexShrink: 1 },
  fallback: {
    flexDirection: 'row',
    gap: 8,
    alignItems: 'center',
    padding: 12,
    borderRadius: 12,
    backgroundColor: SOFT_BACKGROUND_COLOR,
  },
});
