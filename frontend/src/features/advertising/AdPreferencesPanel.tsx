import Ionicons from '@expo/vector-icons/Ionicons';
import { useState } from 'react';
import {
  ActivityIndicator,
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Switch,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  ERROR_COLOR,
  LABEL_COLOR,
  MODAL_SCRIM_COLOR,
  PRIMARY_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
} from '@/constants/colors';
import type { AdPreferences, AdRegion } from './adModel';

export function AdPreferencesPanel({
  preferences,
  regions,
  ready,
  saving,
  error,
  onRetry,
  onChange,
}: {
  preferences: AdPreferences;
  regions: AdRegion[];
  ready: boolean;
  saving: boolean;
  error: string | null;
  onRetry: () => void;
  onChange: (change: Partial<Pick<AdPreferences, 'personalization' | 'region'>>) => Promise<void>;
}) {
  const insets = useSafeAreaInsets();
  const [sheet, setSheet] = useState<'consent' | 'region' | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [localError, setLocalError] = useState<string | null>(null);
  const [failedChange, setFailedChange] = useState<Partial<
    Pick<AdPreferences, 'personalization' | 'region'>
  > | null>(null);
  const disabled = !ready || saving;
  const update = async (change: Partial<Pick<AdPreferences, 'personalization' | 'region'>>) => {
    setNotice(null);
    setLocalError(null);
    setFailedChange(null);
    try {
      await onChange(change);
      setSheet(null);
      setNotice('광고 선택을 이 기기에 저장했어요.');
    } catch {
      setFailedChange(change);
      setLocalError('설정을 저장하지 못했어요. 다시 시도해 주세요.');
    }
  };
  const errorMessage = error ?? localError;

  return (
    <View>
      <View style={styles.heading}>
        <Text style={styles.sectionTitle}>광고 선택</Text>
        <Text style={styles.deviceLabel}>이 기기 설정</Text>
      </View>
      <View style={styles.card}>
        <View style={styles.row}>
          <View style={styles.icon}>
            <Ionicons name="sparkles-outline" size={21} color={DARK_GREEN_COLOR} />
          </View>
          <View style={styles.copy}>
            <Text style={styles.title}>관심 단지로 광고 맞춤</Text>
            <Text style={styles.description}>관심 단지 기반 광고를 받을지 선택해요.</Text>
          </View>
          <Switch
            accessibilityLabel="관심 단지로 광고 맞춤"
            disabled={disabled}
            value={preferences.personalization}
            thumbColor={SURFACE_COLOR}
            trackColor={{ false: BORDER_COLOR, true: PRIMARY_COLOR }}
            ios_backgroundColor={BORDER_COLOR}
            onValueChange={(value) => {
              if (value) {
                setLocalError(null);
                setSheet('consent');
              } else void update({ personalization: false });
            }}
          />
        </View>
        <View style={styles.divider} />
        <Pressable
          accessibilityRole="button"
          accessibilityLabel={`광고 표시 지역, ${preferences.region?.name ?? '서울 전체'}`}
          disabled={disabled}
          onPress={() => {
            setLocalError(null);
            setSheet('region');
          }}
          style={({ pressed }) => [styles.row, pressed && styles.pressed]}
        >
          <View style={styles.icon}>
            <Ionicons name="map-outline" size={21} color={DARK_GREEN_COLOR} />
          </View>
          <View style={styles.copy}>
            <Text style={styles.title}>광고 표시 지역</Text>
            <Text style={styles.description}>현재 위치 권한 없이 직접 선택해요.</Text>
          </View>
          <Text style={styles.regionValue}>{preferences.region?.name ?? '서울 전체'}</Text>
          <Ionicons name="chevron-forward" size={17} color={LABEL_COLOR} />
        </Pressable>
        <View style={styles.footnote}>
          <Ionicons name="information-circle-outline" size={16} color={LABEL_COLOR} />
          <Text style={styles.footnoteText}>
            현재는 선택을 이 기기에 저장해요. 광고 반영은 서버 연동 후 제공돼요. 혜택·광고성 알림
            동의와는 별개예요.
          </Text>
        </View>
      </View>
      {saving && <ActivityIndicator style={styles.feedback} color={PRIMARY_COLOR} />}
      {!ready && !error && <Text style={styles.feedback}>광고 설정을 불러오고 있어요.</Text>}
      {errorMessage ? (
        <Pressable
          accessibilityRole="button"
          disabled={saving}
          onPress={() => {
            if (failedChange) void update(failedChange);
            else onRetry();
          }}
          style={styles.feedbackRow}
        >
          <Text accessibilityLiveRegion="polite" style={styles.error}>
            {errorMessage}
          </Text>
          <Text style={styles.retry}>다시 시도</Text>
        </Pressable>
      ) : notice ? (
        <Text accessibilityLiveRegion="polite" style={styles.feedback}>
          {notice}
        </Text>
      ) : null}
      <Modal
        visible={sheet !== null}
        animationType="fade"
        transparent
        statusBarTranslucent
        onRequestClose={() => {
          if (!saving) setSheet(null);
        }}
      >
        <View style={styles.modalRoot}>
          <Pressable
            accessibilityLabel="광고 선택 창 닫기"
            disabled={saving}
            style={styles.scrim}
            onPress={() => setSheet(null)}
          />
          <View
            accessibilityViewIsModal
            style={[styles.sheet, { paddingBottom: Math.max(24, insets.bottom + 12) }]}
          >
            <View style={styles.handle} />
            <View style={styles.sheetHeading}>
              <Text style={styles.sheetTitle}>
                {sheet === 'consent'
                  ? '내 관심에 맞는 광고를 볼까요?'
                  : '어느 지역의 광고를 볼까요?'}
              </Text>
              <Pressable
                accessibilityRole="button"
                accessibilityLabel="광고 선택 창 닫기"
                disabled={saving}
                onPress={() => setSheet(null)}
                style={styles.close}
              >
                <Ionicons name="close" size={22} color={DARK_GREEN_COLOR} />
              </Pressable>
            </View>
            <ScrollView style={styles.sheetScroll} contentContainerStyle={styles.sheetContent}>
              {sheet === 'consent' ? (
                <>
                  <View style={styles.consentIcon}>
                    <Ionicons name="sparkles-outline" size={29} color={PRIMARY_COLOR} />
                  </View>
                  <Text style={styles.consentText}>
                    서버 연동 후 이 계정에서 찜한 단지와 직접 선택한 지역을 광고 맞춤에 사용할 수
                    있도록 선택을 저장해요. 설정에서 언제든 끌 수 있어요.
                  </Text>
                  <Text style={styles.secondaryText}>
                    금융 조건이나 비공개 임장 기록, 기기의 현재 위치는 사용하지 않아요. 동의하지
                    않아도 앱의 다른 기능은 그대로 이용할 수 있어요.
                  </Text>
                  <View style={styles.actions}>
                    <Pressable
                      disabled={saving}
                      accessibilityRole="button"
                      onPress={() => setSheet(null)}
                      style={styles.secondaryButton}
                    >
                      <Text style={styles.secondaryButtonText}>지금은 안 할게요</Text>
                    </Pressable>
                    <Pressable
                      disabled={saving}
                      accessibilityRole="button"
                      onPress={() => void update({ personalization: true })}
                      style={styles.primaryButton}
                    >
                      {saving ? (
                        <ActivityIndicator color={SURFACE_COLOR} />
                      ) : (
                        <Text style={styles.primaryButtonText}>동의하고 저장</Text>
                      )}
                    </Pressable>
                  </View>
                </>
              ) : (
                <>
                  <Text style={styles.secondaryText}>서울 지역을 직접 선택해 주세요.</Text>
                  <View style={styles.regions}>
                    {[null, ...regions].map((region) => {
                      const selected =
                        (region?.code ?? null) === (preferences.region?.code ?? null);
                      return (
                        <Pressable
                          key={region?.code ?? 'all'}
                          accessibilityRole="radio"
                          accessibilityState={{ checked: selected, disabled: saving }}
                          disabled={saving}
                          onPress={() => void update({ region })}
                          style={[styles.chip, selected && styles.chipSelected]}
                        >
                          <Text style={[styles.chipText, selected && styles.chipTextSelected]}>
                            {region?.name ?? '서울 전체'}
                          </Text>
                          {selected && (
                            <Ionicons name="checkmark" size={15} color={DARK_GREEN_COLOR} />
                          )}
                        </Pressable>
                      );
                    })}
                  </View>
                  {regions.length === 0 && (
                    <Pressable accessibilityRole="button" onPress={onRetry}>
                      <Text style={styles.retry}>지역 목록 다시 불러오기</Text>
                    </Pressable>
                  )}
                </>
              )}
              {errorMessage && (
                <Text accessibilityLiveRegion="polite" style={styles.error}>
                  {errorMessage}
                </Text>
              )}
            </ScrollView>
          </View>
        </View>
      </Modal>
    </View>
  );
}

const styles = StyleSheet.create({
  heading: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    marginTop: 26,
    marginBottom: 12,
  },
  sectionTitle: { color: DARK_GREEN_COLOR, fontSize: 15, fontWeight: '800', letterSpacing: -0.3 },
  deviceLabel: { color: LABEL_COLOR, fontSize: 11 },
  card: {
    borderColor: BORDER_COLOR,
    borderWidth: 1,
    borderRadius: 22,
    backgroundColor: SURFACE_COLOR,
    overflow: 'hidden',
  },
  row: { padding: 16, gap: 11, minHeight: 90, flexDirection: 'row', alignItems: 'center' },
  icon: {
    width: 40,
    height: 40,
    backgroundColor: SOFT_GREEN_COLOR,
    borderRadius: 14,
    alignItems: 'center',
    justifyContent: 'center',
  },
  copy: { flex: 1, minWidth: 0 },
  title: {
    color: DARK_GREEN_COLOR,
    fontSize: 14,
    lineHeight: 20,
    fontWeight: '700',
    letterSpacing: -0.3,
  },
  description: { color: LABEL_COLOR, fontSize: 11, lineHeight: 17, marginTop: 4 },
  divider: { height: 1, backgroundColor: BORDER_COLOR, marginHorizontal: 16 },
  regionValue: { maxWidth: 72, color: PRIMARY_COLOR, fontSize: 12, fontWeight: '700' },
  pressed: { opacity: 0.7 },
  footnote: { padding: 16, paddingTop: 0, flexDirection: 'row', alignItems: 'flex-start', gap: 6 },
  footnoteText: { flex: 1, color: LABEL_COLOR, fontSize: 11, lineHeight: 18 },
  feedback: { fontSize: 12, color: PRIMARY_COLOR, marginTop: 10, lineHeight: 19 },
  feedbackRow: { flexDirection: 'row', alignItems: 'center', gap: 8, marginTop: 10 },
  error: { flexShrink: 1, color: ERROR_COLOR, fontSize: 12, lineHeight: 19, marginTop: 8 },
  retry: { color: PRIMARY_COLOR, fontSize: 12, fontWeight: '700', paddingVertical: 8 },
  modalRoot: { flex: 1, justifyContent: 'flex-end' },
  scrim: {
    position: 'absolute',
    top: 0,
    right: 0,
    bottom: 0,
    left: 0,
    backgroundColor: MODAL_SCRIM_COLOR,
  },
  sheet: {
    backgroundColor: SURFACE_COLOR,
    maxHeight: '85%',
    paddingHorizontal: 22,
    paddingTop: 10,
    borderTopLeftRadius: 28,
    borderTopRightRadius: 28,
  },
  handle: {
    width: 38,
    height: 4,
    borderRadius: 2,
    backgroundColor: BORDER_COLOR,
    alignSelf: 'center',
    marginBottom: 12,
  },
  sheetHeading: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  sheetTitle: {
    flex: 1,
    color: DARK_GREEN_COLOR,
    fontSize: 20,
    lineHeight: 29,
    fontWeight: '800',
    letterSpacing: -0.5,
  },
  close: { width: 44, height: 44, alignItems: 'center', justifyContent: 'center' },
  sheetScroll: { flexShrink: 1 },
  sheetContent: { paddingBottom: 4 },
  consentIcon: {
    width: 62,
    height: 62,
    borderRadius: 22,
    backgroundColor: SOFT_GREEN_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
    marginTop: 12,
    marginBottom: 18,
  },
  consentText: {
    color: DARK_GREEN_COLOR,
    fontSize: 15,
    lineHeight: 25,
    fontWeight: '600',
    marginBottom: 12,
  },
  secondaryText: { color: LABEL_COLOR, fontSize: 13, lineHeight: 22, marginTop: 8 },
  actions: { gap: 10, marginTop: 26 },
  primaryButton: {
    minHeight: 52,
    borderRadius: 16,
    backgroundColor: DARK_GREEN_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  primaryButtonText: { color: SURFACE_COLOR, fontSize: 15, fontWeight: '700' },
  secondaryButton: {
    minHeight: 48,
    borderRadius: 16,
    backgroundColor: SOFT_GREEN_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  secondaryButtonText: { color: DARK_GREEN_COLOR, fontSize: 14, fontWeight: '600' },
  regions: { flexDirection: 'row', flexWrap: 'wrap', gap: 8, marginTop: 20, marginBottom: 14 },
  chip: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 5,
    paddingHorizontal: 15,
    minHeight: 44,
    borderRadius: 22,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
  },
  chipSelected: { backgroundColor: SOFT_GREEN_COLOR, borderColor: PRIMARY_COLOR },
  chipText: { color: LABEL_COLOR, fontSize: 13 },
  chipTextSelected: { color: DARK_GREEN_COLOR, fontWeight: '700' },
});
