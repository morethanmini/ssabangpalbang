import Ionicons from '@expo/vector-icons/Ionicons';
import { StyleSheet, Text, View, type StyleProp, type ViewStyle } from 'react-native';

import { SOFT_BACKGROUND_COLOR, TEXT_COLOR } from '@/constants/colors';

import { PHOTO_PRIVACY_NOTICE } from './publicationFlow';

/**
 * 사진 공개 승인 화면에 항상 보이는 개인정보 안내(FE-048).
 * 리포트 생성 전 미리 정하기·공개 전 점검 두 곳이 같이 쓴다. 승인을 막지 않고 알리기만 한다.
 */
export function PhotoPrivacyNotice({ style }: { style?: StyleProp<ViewStyle> }) {
  return (
    <View accessibilityRole="text" style={[styles.box, style]}>
      <Ionicons color={TEXT_COLOR} name="alert-circle-outline" size={16} style={styles.icon} />
      <Text style={styles.text}>{PHOTO_PRIVACY_NOTICE}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  box: {
    flexDirection: 'row',
    alignItems: 'flex-start',
    gap: 6,
    paddingHorizontal: 12,
    paddingVertical: 10,
    borderRadius: 12,
    backgroundColor: SOFT_BACKGROUND_COLOR,
  },
  icon: { marginTop: 1 },
  text: { flex: 1, color: TEXT_COLOR, fontSize: 12, fontWeight: '600', lineHeight: 18 },
});
