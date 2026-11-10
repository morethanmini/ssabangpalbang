import Ionicons from '@expo/vector-icons/Ionicons';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Pressable, StyleSheet, Text, View } from 'react-native';

import { appAlert } from '@/components/AppDialog';
import {
  BORDER_COLOR,
  ERROR_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SOFT_BACKGROUND_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';

import { hidePublicationText, unhidePublicationText } from './api/reportPublicationText';
import {
  publicationPreviewQueryKey,
  ReportPublicationFlowError,
} from './api/reportPublicationFlow';
import { publicationFlowErrorMessage } from './publicationFlow';
import {
  hiddenTextFieldKeysOf,
  shouldShowTextRiskCard,
  textFieldLabel,
  textOverrideErrorMessage,
  textRiskReasonLine,
  textRisksOf,
} from './publicationText';

type TextAction = { kind: 'hide' | 'unhide'; fieldKey: string };

interface Props {
  reportId: number;
  isLeader: boolean;
  /** 공개 전 점검 응답. textRisks·hiddenTextFieldKeys 만 읽는다. */
  preview: { publicationId: number | null; textRisks?: unknown; hiddenTextFieldKeys?: unknown };
  /** 다른 공개 작업이 진행 중이면 버튼을 막는다. */
  disabled: boolean;
}

/**
 * BE-010 공개 문장 가리기(S15P31F104-32). 스터디장에게만 보인다.
 * 서버는 원문을 주지 않으므로 위치와 사유만 보여 주고, 원문은 리포트 상세에서 확인하게 안내한다.
 */
export function PublicationTextRiskCard({ reportId, isLeader, preview, disabled }: Props) {
  const queryClient = useQueryClient();
  const risks = textRisksOf(preview);
  const hiddenKeys = hiddenTextFieldKeysOf(preview);

  const mutation = useMutation({
    mutationFn: (action: TextAction) =>
      action.kind === 'hide'
        ? hidePublicationText(reportId, action.fieldKey)
        : unhidePublicationText(reportId, action.fieldKey),
    onSettled: () =>
      queryClient.invalidateQueries({ queryKey: publicationPreviewQueryKey(reportId) }),
    onError: (error) => {
      const code = error instanceof ReportPublicationFlowError ? error.code : undefined;
      appAlert(
        '처리하지 못했어요',
        textOverrideErrorMessage(code) ?? publicationFlowErrorMessage(code),
      );
    },
  });

  if (!shouldShowTextRiskCard(isLeader, risks, hiddenKeys)) return null;

  const busy = disabled || mutation.isPending;
  const confirmHide = (fieldKey: string) => {
    appAlert(
      `${textFieldLabel(fieldKey)}을 가릴까요?`,
      '공개본에서 이 문장이 ‘[비공개 처리됨]’으로 바뀌어요. 원본 리포트는 그대로예요.',
      [
        { text: '취소', style: 'cancel' },
        { text: '가리기', onPress: () => mutation.mutate({ kind: 'hide', fieldKey }) },
      ],
    );
  };

  return (
    <View style={styles.card}>
      <Text style={styles.cardTitle}>개인정보 확인이 필요한 문장</Text>
      <Text style={styles.mutedText}>
        전화번호·동호수처럼 보이는 문장은 그대로 공개할 수 없어요. 문장 내용은 리포트 상세에서
        확인하고, 공개본에서 가려 주세요.
      </Text>
      {preview.publicationId !== null ? (
        <Text style={styles.mutedText}>
          지금 공개 중인 리포트는 바뀌지 않아요. 공개를 내린 뒤 다시 공개해야 반영돼요.
        </Text>
      ) : null}

      {risks.map((risk) => (
        <View key={`risk:${risk.fieldKey}`} style={styles.row}>
          <Ionicons color={ERROR_COLOR} name="alert-circle-outline" size={16} />
          <View style={styles.rowBody}>
            <Text style={styles.bodyText}>{textFieldLabel(risk.fieldKey)}</Text>
            <Text style={styles.mutedText}>{textRiskReasonLine(risk.reasons)}</Text>
          </View>
          <Pressable
            accessibilityLabel={`${textFieldLabel(risk.fieldKey)} 공개본에서 가리기`}
            accessibilityRole="button"
            accessibilityState={{ disabled: busy }}
            disabled={busy}
            onPress={() => confirmHide(risk.fieldKey)}
            style={({ pressed }) => [styles.smallPrimaryButton, pressed && styles.pressed]}
          >
            <Text style={styles.primaryButtonText}>가리기</Text>
          </Pressable>
        </View>
      ))}

      {hiddenKeys.map((fieldKey) => (
        <View key={`hidden:${fieldKey}`} style={styles.row}>
          <Ionicons color={MUTED_TEXT_COLOR} name="eye-off-outline" size={16} />
          <View style={styles.rowBody}>
            <Text style={styles.bodyText}>{textFieldLabel(fieldKey)}</Text>
            <Text style={styles.mutedText}>공개본에서 가렸어요</Text>
          </View>
          <Pressable
            accessibilityLabel={`${textFieldLabel(fieldKey)} 가림 되돌리기`}
            accessibilityRole="button"
            accessibilityState={{ disabled: busy }}
            disabled={busy}
            onPress={() => mutation.mutate({ kind: 'unhide', fieldKey })}
            style={({ pressed }) => [styles.smallButton, pressed && styles.pressed]}
          >
            <Text style={styles.secondaryButtonText}>되돌리기</Text>
          </Pressable>
        </View>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  // 공개 설정 화면(publication.tsx)의 카드·작은 버튼 모양과 같게 둔다.
  card: {
    padding: 16,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 20,
    backgroundColor: SURFACE_COLOR,
    gap: 10,
  },
  cardTitle: { color: TEXT_COLOR, fontSize: 16, fontWeight: '900' },
  bodyText: { flexShrink: 1, color: TEXT_COLOR, fontSize: 14, fontWeight: '600', lineHeight: 20 },
  mutedText: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '600', lineHeight: 18 },
  row: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  rowBody: { flex: 1, minWidth: 0, gap: 2 },
  smallButton: {
    minWidth: 60,
    minHeight: 34,
    paddingHorizontal: 12,
    borderRadius: 17,
    backgroundColor: SOFT_BACKGROUND_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  smallPrimaryButton: {
    minWidth: 60,
    minHeight: 34,
    paddingHorizontal: 12,
    borderRadius: 17,
    backgroundColor: PRIMARY_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  primaryButtonText: { color: SURFACE_COLOR, fontSize: 14, fontWeight: '800' },
  secondaryButtonText: { color: PRIMARY_COLOR, fontSize: 14, fontWeight: '800' },
  pressed: { opacity: 0.65 },
});
