import Ionicons from '@expo/vector-icons/Ionicons';
import { useEffect, useState } from 'react';
import { AccessibilityInfo, Pressable, StyleSheet, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { SURFACE_COLOR, TEXT_COLOR } from '@/constants/colors';

/**
 * 음성 안내용 짧은 알림(안드로이드·iOS 공통). 화면 아래에 잠깐 떴다가 사라지고, 화면 낭독기에도 읽힌다.
 * 오른쪽 위 X로 바로 닫을 수 있다. X 말고는 터치를 통과시켜 뒤 화면을 그대로 누를 수 있다.
 * 루트 레이아웃에 한 번만 둔다.
 */
const SHOW_MS = 3_500;
let show: ((message: string) => void) | null = null;

export function showPalbangiNotice(message: string) {
  show?.(message);
  AccessibilityInfo.announceForAccessibility(message);
}

export function PalbangiNoticeHost() {
  const insets = useSafeAreaInsets();
  const [message, setMessage] = useState<string | null>(null);

  useEffect(() => {
    show = setMessage;
    return () => {
      show = null;
    };
  }, []);

  useEffect(() => {
    if (message === null) return;
    const timer = setTimeout(() => setMessage(null), SHOW_MS);
    return () => clearTimeout(timer);
  }, [message]);

  if (message === null) return null;
  return (
    <View pointerEvents="box-none" style={[styles.wrap, { bottom: insets.bottom + 72 }]}>
      <View pointerEvents="box-none" style={styles.pill}>
        <View pointerEvents="none">
          <Text style={styles.text}>{message}</Text>
        </View>
        <Pressable
          accessibilityLabel="안내 닫기"
          accessibilityRole="button"
          hitSlop={12}
          onPress={() => setMessage(null)}
          style={styles.close}
        >
          <Ionicons color={TEXT_COLOR} name="close" size={12} />
        </Pressable>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  wrap: { position: 'absolute', left: 16, right: 16, alignItems: 'center' },
  pill: {
    maxWidth: 420,
    paddingLeft: 16,
    // 오른쪽 위 X 자리. 안드로이드는 부모 밖으로 나간 버튼의 터치를 받지 않아 안쪽에 둔다.
    paddingRight: 36,
    paddingVertical: 10,
    borderRadius: 20,
    backgroundColor: TEXT_COLOR,
    opacity: 0.92,
  },
  close: {
    position: 'absolute',
    top: 6,
    right: 8,
    width: 22,
    height: 22,
    borderRadius: 11,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: SURFACE_COLOR,
    borderWidth: 1,
    borderColor: TEXT_COLOR,
  },
  text: { color: SURFACE_COLOR, fontSize: 13, lineHeight: 18, textAlign: 'center' },
});
