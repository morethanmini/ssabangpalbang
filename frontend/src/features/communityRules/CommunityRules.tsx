import { useEffect, useRef, useState } from 'react';
import { Modal, Pressable, ScrollView, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { authenticatedFetch } from '@/lib/authenticatedFetch';
import { useAuthStore } from '@/store/authStore';
import { COMMUNITY_RULES_BODY, COMMUNITY_RULES_VERSION } from './content';
import { registerRulesConsentPrompt } from './consentPrompt';
import { saveRulesAgreement } from './agreement';

export function RulesBody() {
  return (
    <ScrollView contentContainerStyle={{ padding: 24 }}>
      <Text style={{ fontSize: 22, fontWeight: '700', marginBottom: 12 }}>커뮤니티 이용 규칙</Text>
      <Text style={{ marginBottom: 16 }}>버전 {COMMUNITY_RULES_VERSION}</Text>
      {COMMUNITY_RULES_BODY.split('\n\n').map(paragraph => (
          <Text key={paragraph} style={{ fontSize: 16, lineHeight: 26, marginBottom: 12 }}>{paragraph}</Text>
        ))}
    </ScrollView>
  );
}

export function CommunityRulesConsentModal() {
  const [visible, setVisible] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const pending = useRef<{ session: number; resolve: ((ok: boolean) => void)[] } | null>(null);
  const session = useAuthStore((s) => s.sessionVersion);
  const finish = (ok: boolean) => {
    const current = pending.current;
    pending.current = null;
    setVisible(false);
    current?.resolve.forEach((resolve) => resolve(ok));
  };
  useEffect(() => {
    const unregister = registerRulesConsentPrompt(
      (version) =>
        new Promise<boolean>((resolve) => {
          if (pending.current && pending.current.session !== version) {
            pending.current.resolve.forEach((done) => done(false));
            pending.current = null;
          }
          if (pending.current) pending.current.resolve.push(resolve);
          else pending.current = { session: version, resolve: [resolve] };
          setError('');
          setVisible(true);
        }),
    );
    return () => {
      unregister();
      pending.current?.resolve.forEach((resolve) => resolve(false));
      pending.current = null;
    };
  }, []);
  useEffect(() => {
    if (pending.current && pending.current.session !== session) finish(false);
  }, [session]);
  const accept = async () => {
    const current = pending.current;
    if (!current || busy) return;
    setBusy(true);
    try {
      await saveRulesAgreement(
        (path, init) => authenticatedFetch(path, init, { expectedSessionVersion: current.session }),
        COMMUNITY_RULES_VERSION,
      );
      if (pending.current === current) finish(true);
    } catch (e) {
      if (pending.current === current)
        setError(e instanceof Error ? e.message : '다시 시도해 주세요.');
    } finally {
      setBusy(false);
    }
  };
  return (
    <Modal visible={visible} animationType="slide" onRequestClose={() => finish(false)}>
      <SafeAreaView style={{ flex: 1, backgroundColor: '#fff' }}>
        <RulesBody />
        {!!error && (
          <Text accessibilityRole="alert" style={{ padding: 16, color: '#b42318' }}>
            {error}
          </Text>
        )}
        <View style={{ padding: 20, gap: 16 }}>
          <Pressable
            accessibilityRole="button"
            disabled={busy}
            onPress={() => void accept()}
            style={{ padding: 16, backgroundColor: '#165c45', borderRadius: 12 }}
          >
            <Text style={{ color: '#fff', textAlign: 'center' }}>
              {busy ? '저장 중…' : '규칙에 동의하고 작성 계속하기'}
            </Text>
          </Pressable>
          <Pressable accessibilityRole="button" disabled={busy} onPress={() => finish(false)}>
            <Text style={{ textAlign: 'center' }}>나중에</Text>
          </Pressable>
        </View>
      </SafeAreaView>
    </Modal>
  );
}
