import { useState, useSyncExternalStore } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, Text, View } from 'react-native';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  MUTED_TEXT_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import { telemetry } from './telemetry';

export function MetricsConsentSetting() {
  const state = useSyncExternalStore(
    telemetry.subscribe,
    telemetry.getSnapshot,
    telemetry.getSnapshot,
  );
  const [pending, setPending] = useState(false),
    [message, setMessage] = useState<string | null>(null);
  if (!state.available && !state.hasStoredConsent) return null;
  const change = async (granted: boolean) => {
    if (pending) return;
    setPending(true);
    setMessage(null);
    try {
      await telemetry.current()?.setConsent(granted);
    } catch {
      setMessage(
        granted
          ? '동의를 저장하지 못했어요. 다시 시도해 주세요.'
          : '전송은 중지했어요. 철회를 서버에 다시 요청해 주세요.',
      );
    } finally {
      setPending(false);
    }
  };
  return (
    <View style={styles.card}>
      <Text style={styles.title}>서비스 이용 통계 · 선택</Text>
      {state.notice ? <Text style={styles.description}>{state.notice}</Text> : null}
      {state.available ? (
        <Text style={styles.description}>
          보관 기간 {state.retentionDays}일 · 동의하지 않아도 서비스를 이용할 수 있어요.
        </Text>
      ) : null}
      <View style={styles.actions}>
        {state.available && !state.consented ? (
          <Pressable
            accessibilityRole="button"
            disabled={pending}
            onPress={() => void change(true)}
            style={styles.button}
          >
            <Text style={styles.buttonText}>동의하기</Text>
          </Pressable>
        ) : null}
        {state.consented ? <Text style={styles.buttonText}>동의했어요</Text> : null}
        {state.hasStoredConsent ? (
          <Pressable
            accessibilityRole="button"
            disabled={pending}
            onPress={() => void change(false)}
            style={styles.button}
          >
            <Text style={styles.buttonText}>동의 철회</Text>
          </Pressable>
        ) : null}
        {pending ? <ActivityIndicator color={DARK_GREEN_COLOR} /> : null}
      </View>
      {message ? (
        <Text accessibilityRole="alert" style={styles.description}>
          {message}
        </Text>
      ) : null}
    </View>
  );
}
const styles = StyleSheet.create({
  card: {
    backgroundColor: SURFACE_COLOR,
    borderRadius: 20,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    padding: 18,
    gap: 10,
    marginBottom: 16,
  },
  title: { fontSize: 15, fontWeight: '700', color: DARK_GREEN_COLOR },
  description: { fontSize: 13, lineHeight: 20, color: MUTED_TEXT_COLOR },
  actions: { flexDirection: 'row', alignItems: 'center', gap: 12 },
  button: {
    backgroundColor: SOFT_GREEN_COLOR,
    borderRadius: 12,
    paddingHorizontal: 16,
    paddingVertical: 12,
    minHeight: 44,
  },
  buttonText: { fontSize: 13, fontWeight: '600', color: DARK_GREEN_COLOR },
});
