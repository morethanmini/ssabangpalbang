import Ionicons from '@expo/vector-icons/Ionicons';
import { useState } from 'react';
import {
  ActivityIndicator,
  KeyboardAvoidingView,
  Modal,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  ERROR_COLOR,
  LABEL_COLOR,
  MODAL_SCRIM_COLOR,
  MUTED_TEXT_COLOR,
  PLACEHOLDER_COLOR,
  PRIMARY_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';

import {
  AI_CONTENT_REPORT_DETAIL_MAX_LENGTH,
  AI_CONTENT_REPORT_REASONS,
  buildAiContentReportRequest,
  type AiContentReportReason,
  type AiContentReportTarget,
} from './aiContentReport';
import { createAiContentReport, type AiContentReportResult } from './api/createAiContentReport';

const REPORT_FAILED_MESSAGE = '신고를 보내지 못했어요. 다시 시도해 주세요.';

interface AiContentReportSheetProps {
  /** null 이면 닫혀 있다. */
  target: AiContentReportTarget | null;
  onClose: () => void;
  /** 서버가 신고를 접수했을 때만 불린다. 같은 대상을 다시 신고했으면 result.duplicate 가 true 다. */
  onReported: (target: AiContentReportTarget, result: AiContentReportResult) => void;
}

/**
 * AI 내용 신고 시트(FE-013·FE-014 공용). 광고 신고 시트(SponsoredCard)와 같은 구조·톤을 쓴다.
 * 서버 성공 응답을 받기 전에는 "보냈어요"라고 하지 않는다.
 */
export function AiContentReportSheet({ target, onClose, onReported }: AiContentReportSheetProps) {
  const insets = useSafeAreaInsets();
  const [reason, setReason] = useState<AiContentReportReason | null>(null);
  const [detail, setDetail] = useState('');
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const close = () => {
    if (pending) return;
    setReason(null);
    setDetail('');
    setError(null);
    onClose();
  };

  const submit = async () => {
    if (!target || !reason || pending) return;
    setPending(true);
    setError(null);
    try {
      const result = await createAiContentReport(
        buildAiContentReportRequest(target, reason, detail),
      );
      setReason(null);
      setDetail('');
      onReported(target, result);
    } catch {
      // 서버 오류 문구(예: "요청한 리소스를 찾을 수 없습니다.")를 그대로 보여 주지 않고 앱 문구로 통일한다.
      setError(REPORT_FAILED_MESSAGE);
    } finally {
      setPending(false);
    }
  };

  return (
    <Modal
      animationType="fade"
      onRequestClose={close}
      statusBarTranslucent
      transparent
      visible={target !== null}
    >
      <KeyboardAvoidingView
        behavior={Platform.OS === 'ios' ? 'padding' : 'height'}
        style={styles.modalRoot}
      >
        <Pressable
          accessibilityLabel="신고 닫기"
          disabled={pending}
          onPress={close}
          style={styles.scrim}
        />
        <View
          accessibilityViewIsModal
          style={[styles.sheet, { paddingBottom: Math.max(24, insets.bottom + 12) }]}
        >
          <View style={styles.handle} />
          <View style={styles.sheetHeading}>
            <Text style={styles.sheetTitle}>AI 내용 신고</Text>
            <Pressable
              accessibilityLabel="신고 닫기"
              accessibilityRole="button"
              disabled={pending}
              onPress={close}
              style={styles.close}
            >
              <Ionicons color={DARK_GREEN_COLOR} name="close" size={22} />
            </Pressable>
          </View>
          <ScrollView
            contentContainerStyle={styles.sheetContent}
            keyboardShouldPersistTaps="handled"
            style={styles.sheetScroll}
          >
            <Text style={styles.sheetDescription}>
              어떤 문제가 있나요? 보내 주신 내용은 운영자만 확인해요.
            </Text>
            {AI_CONTENT_REPORT_REASONS.map((item) => (
              <Pressable
                key={item.value}
                accessibilityRole="radio"
                accessibilityState={{ checked: reason === item.value, disabled: pending }}
                disabled={pending}
                onPress={() => setReason(item.value)}
                style={[styles.reason, reason === item.value && styles.reasonSelected]}
              >
                <Ionicons
                  color={reason === item.value ? PRIMARY_COLOR : MUTED_TEXT_COLOR}
                  name={reason === item.value ? 'radio-button-on' : 'radio-button-off'}
                  size={22}
                />
                <Text style={styles.reasonText}>{item.label}</Text>
              </Pressable>
            ))}
            <TextInput
              accessibilityLabel="신고 내용 설명(선택)"
              editable={!pending}
              maxLength={AI_CONTENT_REPORT_DETAIL_MAX_LENGTH}
              multiline
              onChangeText={setDetail}
              placeholder="자세한 내용을 적어 주세요 (선택)"
              placeholderTextColor={PLACEHOLDER_COLOR}
              style={styles.detail}
              textAlignVertical="top"
              value={detail}
            />
            {error && (
              <Text accessibilityLiveRegion="polite" style={styles.error}>
                {error}
              </Text>
            )}
            <Pressable
              accessibilityRole="button"
              accessibilityState={{ disabled: !reason || pending }}
              disabled={!reason || pending}
              onPress={() => void submit()}
              style={[styles.submit, (!reason || pending) && styles.disabled]}
            >
              {pending ? (
                <ActivityIndicator color={SURFACE_COLOR} />
              ) : (
                <Text style={styles.submitText}>신고 보내기</Text>
              )}
            </Pressable>
          </ScrollView>
        </View>
      </KeyboardAvoidingView>
    </Modal>
  );
}

const styles = StyleSheet.create({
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
    maxHeight: '85%',
    paddingHorizontal: 20,
    paddingTop: 10,
    borderTopLeftRadius: 28,
    borderTopRightRadius: 28,
    backgroundColor: SURFACE_COLOR,
  },
  handle: {
    width: 38,
    height: 4,
    borderRadius: 2,
    backgroundColor: BORDER_COLOR,
    alignSelf: 'center',
    marginBottom: 12,
  },
  sheetHeading: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  sheetTitle: {
    flex: 1,
    color: DARK_GREEN_COLOR,
    fontSize: 20,
    fontWeight: '800',
    letterSpacing: -0.5,
  },
  close: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 22,
  },
  sheetScroll: { flexShrink: 1 },
  sheetContent: { paddingBottom: 4 },
  sheetDescription: { color: LABEL_COLOR, fontSize: 13, lineHeight: 21, marginBottom: 5 },
  reason: {
    flexDirection: 'row',
    gap: 10,
    alignItems: 'center',
    padding: 14,
    borderRadius: 15,
    borderColor: BORDER_COLOR,
    borderWidth: 1,
    marginTop: 8,
  },
  reasonSelected: { borderColor: PRIMARY_COLOR, backgroundColor: SOFT_GREEN_COLOR },
  reasonText: { flex: 1, color: TEXT_COLOR, fontSize: 14, lineHeight: 21 },
  detail: {
    minHeight: 84,
    marginTop: 12,
    padding: 14,
    borderRadius: 15,
    borderColor: BORDER_COLOR,
    borderWidth: 1,
    color: TEXT_COLOR,
    fontSize: 14,
    lineHeight: 21,
  },
  submit: {
    backgroundColor: DARK_GREEN_COLOR,
    minHeight: 50,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 16,
    marginTop: 20,
  },
  disabled: { opacity: 0.42 },
  submitText: { color: SURFACE_COLOR, fontSize: 15, fontWeight: '700' },
  error: { color: ERROR_COLOR, fontSize: 13, lineHeight: 20, marginTop: 12 },
});
