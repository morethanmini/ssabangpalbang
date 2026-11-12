import Ionicons from '@expo/vector-icons/Ionicons';
import { Pressable, StyleSheet, Text, View } from 'react-native';

import {
  DARK_GREEN_COLOR,
  PRIMARY_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';

import {
  boxKey,
  boxKindLabel,
  imageBoxToView,
  toImageBox,
  touchTarget,
  type BoxRef,
  type DetectedBox,
  type ImageFrame,
} from './photoRedaction';

/**
 * S15P31F104-289 가림 조정에서 다시 보이게 할 곳을 고르는 표시. 사진 위 상자(번호 배지)와 사진 아래 칩이
 * 같은 선택을 공유한다. 작은 상자는 칩으로도 고를 수 있고, 화면 낭독기는 칩만 읽는다(중복 방지).
 */
interface Props {
  candidates: readonly DetectedBox[];
  picks: readonly BoxRef[];
  onToggle: (box: BoxRef) => void;
}

const isPicked = (picks: readonly BoxRef[], box: BoxRef) =>
  picks.some((item) => boxKey(item) === boxKey(box));

/** 사진 틀 안(absolute)에 그린다. */
export function RedactionBoxMarkers({
  candidates,
  picks,
  onToggle,
  frame,
}: Props & { frame: ImageFrame }) {
  return (
    <>
      {candidates.map((candidate, order) => {
        const imageBox = toImageBox(candidate.box);
        const rect = imageBox ? imageBoxToView(imageBox, frame) : null;
        if (!rect) return null;
        const hit = touchTarget(rect);
        const picked = isPicked(picks, candidate);
        return (
          <Pressable
            key={boxKey(candidate)}
            accessibilityElementsHidden
            importantForAccessibility="no-hide-descendants"
            onPress={() => onToggle(candidate)}
            style={[styles.hit, { left: hit.x, top: hit.y, width: hit.width, height: hit.height }]}
          >
            <View
              pointerEvents="none"
              style={[
                styles.box,
                picked && styles.boxPicked,
                {
                  left: rect.x - hit.x,
                  top: rect.y - hit.y,
                  width: rect.width,
                  height: rect.height,
                },
              ]}
            />
            <View pointerEvents="none" style={[styles.badge, picked && styles.badgePicked]}>
              {picked ? (
                <Ionicons color={SURFACE_COLOR} name="checkmark" size={13} />
              ) : (
                <Text style={styles.badgeText}>{order + 1}</Text>
              )}
            </View>
          </Pressable>
        );
      })}
    </>
  );
}

/** 사진 아래 칩. 번호는 사진 위 배지와 같다. */
export function RedactionBoxChips({ candidates, picks, onToggle }: Props) {
  if (candidates.length === 0) return null;
  return (
    <View style={styles.chips}>
      {candidates.map((candidate, order) => {
        const picked = isPicked(picks, candidate);
        const label = `${order + 1} ${boxKindLabel(candidate.kind)}`;
        return (
          <Pressable
            key={boxKey(candidate)}
            accessibilityLabel={`${candidate.kind === 'PLATE' ? '번호판으로' : '얼굴로'} 가린 곳 ${order + 1}`}
            accessibilityRole="checkbox"
            accessibilityState={{ checked: picked }}
            hitSlop={4}
            onPress={() => onToggle(candidate)}
            style={({ pressed }) => [
              styles.chip,
              picked && styles.chipPicked,
              pressed && styles.pressed,
            ]}
          >
            {picked ? <Ionicons color={SURFACE_COLOR} name="checkmark" size={14} /> : null}
            <Text style={[styles.chipText, picked && styles.chipTextPicked]}>{label}</Text>
          </Pressable>
        );
      })}
    </View>
  );
}

const styles = StyleSheet.create({
  hit: { position: 'absolute' },
  // 밝은 사진에서도 보이게 흰 테두리 바깥에 어두운 그림자를 둔다.
  box: {
    position: 'absolute',
    borderRadius: 6,
    borderWidth: 2,
    borderColor: SURFACE_COLOR,
    backgroundColor: 'rgba(16, 39, 30, 0.18)',
    shadowColor: '#000',
    shadowOpacity: 0.5,
    shadowRadius: 2,
    shadowOffset: { width: 0, height: 0 },
  },
  boxPicked: {
    borderWidth: 3,
    borderColor: PRIMARY_COLOR,
    backgroundColor: 'rgba(19, 178, 110, 0.32)',
  },
  badge: {
    position: 'absolute',
    top: 0,
    left: 0,
    width: 22,
    height: 22,
    borderRadius: 11,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: SURFACE_COLOR,
    borderWidth: 1,
    borderColor: DARK_GREEN_COLOR,
  },
  badgePicked: { backgroundColor: PRIMARY_COLOR, borderColor: PRIMARY_COLOR },
  badgeText: { color: DARK_GREEN_COLOR, fontSize: 12, fontWeight: '800' },
  chips: { flexDirection: 'row', flexWrap: 'wrap', gap: 8, marginTop: 12 },
  chip: {
    minHeight: 36,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
    paddingHorizontal: 12,
    borderRadius: 18,
    borderWidth: 1,
    borderColor: PRIMARY_COLOR,
    backgroundColor: SOFT_GREEN_COLOR,
  },
  chipPicked: { backgroundColor: PRIMARY_COLOR },
  chipText: { color: DARK_GREEN_COLOR, fontSize: 13, fontWeight: '700' },
  chipTextPicked: { color: SURFACE_COLOR },
  pressed: { opacity: 0.7 },
});
