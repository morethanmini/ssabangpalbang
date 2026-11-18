import Ionicons from '@expo/vector-icons/Ionicons';
import { Image } from 'expo-image';
import { useMemo, useState } from 'react';
import { type LayoutChangeEvent, Modal, Pressable, StyleSheet, Text, View } from 'react-native';
import { Gesture, GestureDetector, GestureHandlerRootView } from 'react-native-gesture-handler';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import {
  dragToImageBox,
  type ImageBox,
  type ImageFrame,
  imageBoxToView,
  type Point,
} from '@/features/report/photoRedaction';
import type { EvidenceDraft } from '@/features/residenceVerification/evidenceImage';
import { MAX_EVIDENCE_MASKS } from '@/features/residenceVerification/evidenceMasking';
import {
  evidenceGuide,
  type ResidenceDocumentType,
} from '@/features/residenceVerification/residenceVerification';

interface EvidenceMaskEditorProps {
  draft: EvidenceDraft | null;
  documentType: ResidenceDocumentType;
  onCancel: () => void;
  onSave: (masks: ImageBox[]) => void;
}

/**
 * 증빙 사진 위에 손가락으로 네모를 그어 가릴 곳을 고른다(FE-038).
 * 고른 네모는 내기 직전에 사진 픽셀에 검게 구워져, 가려진 사진만 서버로 간다.
 */
export function EvidenceMaskEditor({
  draft,
  documentType,
  onCancel,
  onSave,
}: EvidenceMaskEditorProps) {
  const insets = useSafeAreaInsets();
  const [masks, setMasks] = useState<ImageBox[]>([]);
  const [frameSize, setFrameSize] = useState({ width: 0, height: 0 });
  const [dragStart, setDragStart] = useState<Point | null>(null);
  const [dragEnd, setDragEnd] = useState<Point | null>(null);

  // 다른 사진으로 열면 그 사진의 네모로 다시 시작한다(렌더 중 한 번만 맞춘다).
  const [loadedKey, setLoadedKey] = useState<string | null>(null);
  const draftKey = draft?.key ?? null;
  if (draftKey !== loadedKey) {
    setLoadedKey(draftKey);
    setMasks(draft?.masks ?? []);
  }

  const naturalWidth = draft?.width ?? 0;
  const naturalHeight = draft?.height ?? 0;
  const frame: ImageFrame = {
    frameWidth: frameSize.width,
    frameHeight: frameSize.height,
    naturalWidth,
    naturalHeight,
  };
  const canDraw = masks.length < MAX_EVIDENCE_MASKS;

  const drawGesture = useMemo(() => {
    const fit: ImageFrame = {
      frameWidth: frameSize.width,
      frameHeight: frameSize.height,
      naturalWidth,
      naturalHeight,
    };
    return Gesture.Pan()
      .runOnJS(true)
      .enabled(canDraw)
      .minDistance(0)
      .onBegin((event) => {
        setDragStart({ x: event.x, y: event.y });
        setDragEnd({ x: event.x, y: event.y });
      })
      .onUpdate((event) => setDragEnd({ x: event.x, y: event.y }))
      .onEnd((event) => {
        const box = dragToImageBox(
          { x: event.x - event.translationX, y: event.y - event.translationY },
          { x: event.x, y: event.y },
          fit,
        );
        if (box) {
          setMasks((current) =>
            current.length < MAX_EVIDENCE_MASKS ? [...current, box] : current,
          );
        }
      })
      .onFinalize(() => {
        setDragStart(null);
        setDragEnd(null);
      });
  }, [canDraw, frameSize.height, frameSize.width, naturalHeight, naturalWidth]);

  const onLayout = (event: LayoutChangeEvent) => {
    const { width, height } = event.nativeEvent.layout;
    setFrameSize({ width, height });
  };

  const guide = evidenceGuide(documentType);
  const dragRect =
    dragStart && dragEnd
      ? {
          left: Math.min(dragStart.x, dragEnd.x),
          top: Math.min(dragStart.y, dragEnd.y),
          width: Math.abs(dragEnd.x - dragStart.x),
          height: Math.abs(dragEnd.y - dragStart.y),
        }
      : null;

  return (
    <Modal animationType="slide" onRequestClose={onCancel} visible={draft !== null}>
      <GestureHandlerRootView style={styles.root}>
        <View style={[styles.header, { paddingTop: insets.top + 8 }]}>
          <Pressable
            accessibilityLabel="가리기 취소"
            accessibilityRole="button"
            onPress={onCancel}
            style={styles.headerButton}
          >
            <Ionicons color={TEXT_COLOR} name="close" size={24} />
          </Pressable>
          <Text style={styles.headerTitle}>가릴 곳 고르기</Text>
          <Pressable
            accessibilityLabel="가리기 저장"
            accessibilityRole="button"
            onPress={() => onSave(masks)}
            style={styles.headerButton}
          >
            <Text style={styles.saveText}>완료</Text>
          </Pressable>
        </View>

        <Text style={styles.help}>
          손가락으로 끌어 네모를 그리면 그 부분이 검게 가려져요. 가릴 것: {guide.hide.join(', ')}.
          이름·단지 주소·발행일·기관은 보이게 두세요.
        </Text>

        <GestureDetector gesture={drawGesture}>
          <View collapsable={false} onLayout={onLayout} style={styles.canvas}>
            {draft ? (
              <Image
                accessibilityLabel="가릴 증빙 사진"
                contentFit="contain"
                source={{ uri: draft.uri }}
                style={StyleSheet.absoluteFill}
              />
            ) : null}
            {masks.map((box, index) => {
              const view = imageBoxToView(box, frame);
              if (!view) return null;
              return (
                <View
                  key={`${box.x}-${box.y}-${index}`}
                  pointerEvents="none"
                  style={[
                    styles.mask,
                    { left: view.x, top: view.y, width: view.width, height: view.height },
                  ]}
                />
              );
            })}
            {dragRect ? <View pointerEvents="none" style={[styles.dragRect, dragRect]} /> : null}
          </View>
        </GestureDetector>

        <View style={[styles.footer, { paddingBottom: Math.max(insets.bottom, 12) + 8 }]}>
          <Text style={styles.count}>
            {masks.length === 0
              ? '아직 가린 곳이 없어요'
              : `${masks.length}곳 가림${canDraw ? '' : ` (최대 ${MAX_EVIDENCE_MASKS}곳)`}`}
          </Text>
          <View style={styles.footerActions}>
            <Pressable
              accessibilityRole="button"
              accessibilityState={{ disabled: masks.length === 0 }}
              disabled={masks.length === 0}
              onPress={() => setMasks((current) => current.slice(0, -1))}
              style={[styles.footerButton, masks.length === 0 && styles.disabled]}
            >
              <Ionicons color={DARK_GREEN_COLOR} name="arrow-undo-outline" size={16} />
              <Text style={styles.footerButtonText}>되돌리기</Text>
            </Pressable>
            <Pressable
              accessibilityRole="button"
              accessibilityState={{ disabled: masks.length === 0 }}
              disabled={masks.length === 0}
              onPress={() => setMasks([])}
              style={[styles.footerButton, masks.length === 0 && styles.disabled]}
            >
              <Ionicons color={DARK_GREEN_COLOR} name="trash-outline" size={16} />
              <Text style={styles.footerButtonText}>모두 지우기</Text>
            </Pressable>
          </View>
        </View>
      </GestureHandlerRootView>
    </Modal>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1, backgroundColor: '#111' },
  header: {
    paddingHorizontal: 8,
    paddingBottom: 8,
    backgroundColor: SURFACE_COLOR,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  headerButton: {
    minWidth: 52,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
  },
  headerTitle: { color: TEXT_COLOR, fontSize: 17, fontWeight: '900' },
  saveText: { color: PRIMARY_COLOR, fontSize: 16, fontWeight: '900' },
  help: {
    paddingHorizontal: 18,
    paddingVertical: 10,
    backgroundColor: SURFACE_COLOR,
    borderBottomWidth: 1,
    borderBottomColor: BORDER_COLOR,
    color: MUTED_TEXT_COLOR,
    fontSize: 12,
    fontWeight: '600',
    lineHeight: 18,
  },
  canvas: { flex: 1, margin: 12 },
  mask: { position: 'absolute', backgroundColor: '#000' },
  dragRect: {
    position: 'absolute',
    borderWidth: 2,
    borderColor: PRIMARY_COLOR,
    backgroundColor: 'rgba(0,0,0,0.45)',
  },
  footer: {
    paddingTop: 12,
    paddingHorizontal: 18,
    backgroundColor: SURFACE_COLOR,
    gap: 10,
  },
  count: { color: TEXT_COLOR, fontSize: 13, fontWeight: '800' },
  footerActions: { flexDirection: 'row', gap: 10 },
  footerButton: {
    height: 40,
    paddingHorizontal: 14,
    borderRadius: 20,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
  },
  footerButtonText: { color: DARK_GREEN_COLOR, fontSize: 13, fontWeight: '800' },
  disabled: { opacity: 0.4 },
});
