// 아이폰 팀 테스트 업데이트의 다운로드 상태와 재시작 버튼을 표시합니다.
import Ionicons from '@expo/vector-icons/Ionicons';
import { getFloatingTabBarOverlayBottom } from './floatingTabBarMetrics';
import { reloadAsync, useUpdates } from 'expo-updates';
import { useState } from 'react';
import { Alert, Pressable, StyleSheet, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

export function TeamUpdateBanner() {
  const { isChecking, isDownloading, downloadProgress, isUpdatePending } = useUpdates();
  const [restarting, setRestarting] = useState(false);
  const { bottom } = useSafeAreaInsets();

  if (!isChecking && !isDownloading && !isUpdatePending) return null;

  let message = '업데이트 확인 중…';
  if (isDownloading) {
    message = '업데이트 다운로드 중';
    if (downloadProgress !== undefined) {
      const percent = Math.round(downloadProgress * 100);
      message = percent >= 100 ? '업데이트 마무리 중…' : `업데이트 다운로드 중 · ${percent}%`;
    }
  }
  if (isUpdatePending) message = '업데이트 준비 완료';

  async function restart() {
    if (restarting) return;
    setRestarting(true);
    try {
      await reloadAsync();
    } catch {
      setRestarting(false);
      Alert.alert('재시작할 수 없어요', '앱을 완전히 닫았다가 다시 열어 주세요.');
    }
  }

  return (
    <View style={[styles.card, { bottom: getFloatingTabBarOverlayBottom(bottom) }]}>
      <View style={styles.icon}>
        <Ionicons name={isUpdatePending ? 'checkmark' : 'cloud-download-outline'} size={20} color="#76F5C4" />
      </View>
      <Text style={styles.message}>{message}</Text>
      {isUpdatePending && (
        <Pressable accessibilityRole="button" disabled={restarting} onPress={restart} style={styles.button}>
          <Text style={styles.buttonText}>{restarting ? '재시작 중…' : '재시작'}</Text>
        </Pressable>
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    position: 'absolute', left: 16, right: 16, zIndex: 100,
    flexDirection: 'row', alignItems: 'center', gap: 10,
    paddingHorizontal: 12, paddingVertical: 8, minHeight: 54,
    borderRadius: 22, backgroundColor: '#182D25',
    shadowColor: '#11271C', shadowOpacity: 0.2, shadowRadius: 8, shadowOffset: { width: 0, height: 3 },
  },
  icon: {
    width: 34, height: 34, borderRadius: 17, backgroundColor: '#284539',
    alignItems: 'center', justifyContent: 'center',
  },
  message: { flex: 1, color: '#FFFFFF', fontWeight: '700', fontSize: 15 },
  button: {
    minHeight: 44, justifyContent: 'center', paddingHorizontal: 16,
    borderRadius: 22, backgroundColor: '#76F5C4',
  },
  buttonText: { color: '#10291F', fontWeight: '700' },
});
