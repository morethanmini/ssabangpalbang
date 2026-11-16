import { Pressable, StyleSheet, Switch, Text, View } from 'react-native';

import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';

/**
 * S15P31F104-289 스터디장이 사진 공개를 예/아니오 하나로 정하는 스위치. 리포트 생성 전 사진 공개 정하기와
 * 리포트 공개 설정에서 같이 쓴다. 켜면 리포트를 공개할 때 가리기가 끝난 사진이 모두 함께 공개된다.
 */
export function PhotosPublicSwitch({
  caption = '켜면 리포트를 공개할 때 얼굴·번호판을 가린 사진이 모두 함께 공개돼요.',
  disabled,
  onChange,
  title = '사진 공개',
  value,
}: {
  caption?: string;
  disabled: boolean;
  onChange: (next: boolean) => void;
  title?: string;
  value: boolean;
}) {
  return (
    <Pressable
      accessibilityLabel={`${title} ${value ? '켜짐' : '꺼짐'}`}
      accessibilityRole="switch"
      accessibilityState={{ checked: value, disabled }}
      disabled={disabled}
      onPress={() => onChange(!value)}
      style={({ pressed }) => [styles.row, disabled && styles.disabled, pressed && styles.pressed]}
    >
      <View style={styles.text}>
        <Text style={styles.title}>{title}</Text>
        <Text style={styles.caption}>{caption}</Text>
      </View>
      <View pointerEvents="none">
        <Switch
          ios_backgroundColor={BORDER_COLOR}
          thumbColor={SURFACE_COLOR}
          trackColor={{ false: BORDER_COLOR, true: PRIMARY_COLOR }}
          value={value}
        />
      </View>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    paddingVertical: 12,
    paddingHorizontal: 14,
    borderRadius: 14,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SURFACE_COLOR,
  },
  text: { flex: 1, gap: 4 },
  title: { color: DARK_GREEN_COLOR, fontSize: 15, fontWeight: '800' },
  caption: { color: MUTED_TEXT_COLOR, fontSize: 12, lineHeight: 18 },
  disabled: { opacity: 0.5 },
  pressed: { opacity: 0.7 },
});
