import Ionicons from '@expo/vector-icons/Ionicons';
import { useState } from 'react';
import { Image, Pressable, StyleSheet, Text, View } from 'react-native';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  LABEL_COLOR,
  SOFT_BACKGROUND_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import { galleryStep, galleryView, type AdPhoto } from './adPhotos';
import { useAdPhotos } from './useAdPhotos';

export interface AdPhotoGalleryProps {
  photos: unknown;
  representativeId?: string | null;
  accessibilityLabel: string;
}
export function AdPhotoGallery({
  photos: input,
  representativeId,
  accessibilityLabel,
}: AdPhotoGalleryProps) {
  const photos = useAdPhotos(input);
  // New target, order, representative or signed URL resets image failures and selection, not a stale index.
  const signature = JSON.stringify([photos, representativeId]);
  if (!photos.length) return null;
  return (
    <Gallery
      key={signature}
      photos={photos}
      representativeId={representativeId}
      accessibilityLabel={accessibilityLabel}
    />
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
