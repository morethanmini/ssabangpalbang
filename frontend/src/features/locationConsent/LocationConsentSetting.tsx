import { useEffect, useState } from 'react';
import { ActivityIndicator, Linking, Pressable, StyleSheet, Text, View } from 'react-native';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  MUTED_TEXT_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import { PRIVACY_POLICY_URL } from '@/constants/legal';
import { locationConsent, LOCATION_SERVICE_NOTICE } from './service';
import { LOCATION_NOTICE_VERSION } from './controller';
import { useLocationConsent } from './useLocationConsent';

export function LocationConsentSetting() {
  const consent = useLocationConsent();
  const [pending, setPending] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  useEffect(() => {
    void locationConsent
      .load(true)
      .catch(() => setMessage('동의 상태를 불러오지 못했어요. 다시 조회해 주세요.'));
  }, []);
  const change = async (action: 'load' | 'agree' | 'withdraw') => {
    if (pending) return;
    setPending(true);
    setMessage(null);
    try {
      if (action === 'load') await locationConsent.load(true);
      else if (action === 'withdraw') await locationConsent.withdraw();
      else await locationConsent.ensure();
    } catch {
      setMessage(
        action === 'withdraw'
          ? '기기의 위치 처리는 중지했어요. 서버 철회 기록은 다시 요청해 주세요.'
          : '동의 상태를 저장·조회하지 못했어요. 다시 시도해 주세요.',
      );
    } finally {
      setPending(false);
    }
  };
  return (
    <View style={styles.card}>
      <Text style={styles.title}>위치정보 이용 · 선택</Text>
      <Text style={styles.description}>{LOCATION_SERVICE_NOTICE}</Text>
      <Text style={styles.description}>
        {consent.pendingWithdrawal
          ? '서버 철회 기록 대기 · 위치 이용 중지'
          : !consent.loaded
            ? '동의 상태 확인 필요'
            : consent.state === 'AGREED'
              ? '동의함'
              : consent.state === 'WITHDRAWN'
                ? '철회함'
                : '동의 이력 없음'}
        {'\n'}현재 고지 버전: {LOCATION_NOTICE_VERSION}
        {consent.noticeVersion ? `\n최근 결정 고지: ${consent.noticeVersion}` : ''}
        {consent.decidedAt
          ? `\n최근 결정: ${new Date(consent.decidedAt).toLocaleString('ko-KR')}`
          : ''}
      </Text>
      <View style={styles.actions}>
        {!consent.loaded ? (
          <Pressable
            accessibilityRole="button"
            disabled={pending}
            onPress={() => void change('load')}
            style={styles.button}
          >
            <Text>다시 조회</Text>
          </Pressable>
        ) : null}
        {consent.loaded && !consent.allowed && !consent.pendingWithdrawal ? (
          <Pressable
            accessibilityRole="button"
            disabled={pending}
            onPress={() => void change('agree')}
            style={styles.button}
          >
            <Text>위치 이용 동의</Text>
          </Pressable>
        ) : null}
        {consent.state === 'AGREED' || consent.pendingWithdrawal ? (
          <Pressable
            accessibilityRole="button"
            disabled={pending}
            onPress={() => void change('withdraw')}
            style={styles.button}
          >
            <Text>{consent.pendingWithdrawal ? '철회 다시 요청' : '위치 동의 철회'}</Text>
          </Pressable>
        ) : null}
        {pending ? <ActivityIndicator color={DARK_GREEN_COLOR} /> : null}
      </View>
      <Pressable accessibilityRole="link" onPress={() => void Linking.openURL(PRIVACY_POLICY_URL)}>
        <Text style={styles.title}>개인정보 처리방침 보기</Text>
      </Pressable>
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
    gap: 12,
    marginBottom: 16,
  },
  title: { fontSize: 15, fontWeight: '700', color: DARK_GREEN_COLOR },
  description: { fontSize: 13, lineHeight: 20, color: MUTED_TEXT_COLOR },
  actions: { flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', gap: 12 },
  button: {
    backgroundColor: SOFT_GREEN_COLOR,
    borderRadius: 12,
    paddingHorizontal: 16,
    paddingVertical: 12,
    minHeight: 44,
  },
});
