import Ionicons from '@expo/vector-icons/Ionicons';
import { useRef, useState, type RefObject } from 'react';
import {
  Image,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
  type AccessibilityActionEvent,
  type NativeScrollEvent,
  type NativeSyntheticEvent,
} from 'react-native';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  LABEL_COLOR,
  SOFT_BACKGROUND_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import { galleryIndexForOffset, galleryStep, galleryView, type AdPhoto } from './adPhotos';
import { useAdPhotos } from './useAdPhotos';

export interface AdPhotoGalleryProps {
  photos: unknown;
  representativeId?: string | null;
  accessibilityLabel: string;
  /** Presale UI review only; other existing detail screens retain their current controls. */
  swipe?: boolean;
}
export function AdPhotoGallery({
  photos: input,
  representativeId,
  accessibilityLabel,
  swipe = false,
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
      />
    );
  return (
    <Gallery
      key={signature}
      photos={photos}
      representativeId={representativeId}
      accessibilityLabel={accessibilityLabel}
    />
  );
}
function SwipeGallery({
  photos,
  representativeId,
  accessibilityLabel,
}: {
  photos: readonly AdPhoto[];
  representativeId?: string | null;
  accessibilityLabel: string;
}) {
  const [activeId, setActiveId] = useState<string | null>(null),
    [failed, setFailed] = useState<string[]>([]),
    [width, setWidth] = useState(0);
  const pager = useRef<ScrollView>(null);
  const view = galleryView(photos, representativeId, activeId, failed),
    available = photos.filter((photo) => !failed.includes(photo.url));
  const selectPage = (event: NativeSyntheticEvent<NativeScrollEvent>) => {
    const index = galleryIndexForOffset(event.nativeEvent.contentOffset.x, width, available.length);
    if (index !== null) setActiveId(available[index]!.id);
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
  if (!view.photo)
    return (
      <View style={styles.fallback}>
        <Ionicons name="image-outline" size={20} color={LABEL_COLOR} />
        <Text style={styles.label}>사진을 불러올 수 없어요</Text>
      </View>
    );
  return (
    <View style={styles.root}>
      <View
        style={styles.imageBox}
        accessible={available.length > 1}
        accessibilityRole={available.length > 1 ? 'adjustable' : undefined}
        accessibilityLabel={`${accessibilityLabel}, 사진 ${view.index + 1}/${view.count}`}
        accessibilityValue={{
          min: 1,
          max: view.count,
          now: view.index + 1,
          text: `${view.index + 1}/${view.count}`,
        }}
        accessibilityHint="좌우로 밀어서 사진을 넘길 수 있어요"
        accessibilityActions={
          available.length > 1
            ? [
                { name: 'increment', label: '다음 사진' },
                { name: 'decrement', label: '이전 사진' },
              ]
            : undefined
        }
        onAccessibilityAction={adjustPage}
        onLayout={({ nativeEvent }) => {
          const next = nativeEvent.layout.width;
          if (Number.isFinite(next) && next > 0) setWidth(next);
        }}
      >
        {width > 0 ? (
          <PhotoPager
            key={JSON.stringify([available.map((photo) => photo.url), width])}
            pagerRef={pager}
            photos={available}
            width={width}
            initialIndex={view.index}
            accessibilityLabel={accessibilityLabel}
            onScroll={selectPage}
            onError={(url) => setFailed((old) => (old.includes(url) ? old : [...old, url]))}
          />
        ) : null}
        <View pointerEvents="none" style={styles.counter}>
          <Text accessibilityLiveRegion="polite" style={styles.counterText}>
            {view.index + 1}/{view.count}
          </Text>
        </View>
      </View>
    </View>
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
}: {
  photos: readonly AdPhoto[];
  width: number;
  initialIndex: number;
  pagerRef: RefObject<ScrollView | null>;
  accessibilityLabel: string;
  onScroll: (event: NativeSyntheticEvent<NativeScrollEvent>) => void;
  onError: (url: string) => void;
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
      {photos.map((photo, index) => (
        <Image
          key={photo.url}
          source={{ uri: photo.url }}
          resizeMode="cover"
          style={{ width, height: 190 }}
          accessibilityLabel={`${accessibilityLabel}, 사진 ${index + 1}/${photos.length}`}
          accessibilityIgnoresInvertColors
          onError={() => onError(photo.url)}
        />
      ))}
    </ScrollView>
  );
}
function Gallery({
  photos,
  representativeId,
  accessibilityLabel,
}: {
  photos: readonly AdPhoto[];
  representativeId?: string | null;
  accessibilityLabel: string;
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
          source={{ uri: view.photo.url }}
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
