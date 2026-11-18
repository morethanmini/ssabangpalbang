// iOS 여러 줄 입력칸 위에 붙는 "완료" 바입니다.
// iOS 키보드에는 내리는 키가 없고 여러 줄 입력에서 리턴은 줄바꿈이라, 이 바가 없으면 키보드가 아래 버튼을 계속 가립니다.
// 입력칸의 inputAccessoryViewID 에 같은 nativeID 를 넘겨 연결합니다. Android 는 뒤로가기로 키보드를 내리므로 그리지 않습니다.
import { InputAccessoryView, Keyboard, Platform, Pressable, StyleSheet, Text, View } from 'react-native';

import { BORDER_COLOR, PRIMARY_COLOR } from '@/constants/colors';

export function KeyboardDoneBar({ nativeID }: { nativeID: string }) {
  if (Platform.OS !== 'ios') return null;
  return (
    <InputAccessoryView nativeID={nativeID}>
      <View style={styles.bar}>
        <Pressable accessibilityLabel="키보드 닫기" accessibilityRole="button" hitSlop={8} onPress={Keyboard.dismiss}>
          <Text style={styles.done}>완료</Text>
        </Pressable>
      </View>
    </InputAccessoryView>
  );
}

const styles = StyleSheet.create({
  bar: {
    alignItems: 'flex-end',
    backgroundColor: '#F7F8F7',
    borderTopColor: BORDER_COLOR,
    borderTopWidth: StyleSheet.hairlineWidth,
    paddingHorizontal: 16,
    paddingVertical: 10,
  },
  done: {
    color: PRIMARY_COLOR,
    fontSize: 16,
    fontWeight: '700',
  },
});
