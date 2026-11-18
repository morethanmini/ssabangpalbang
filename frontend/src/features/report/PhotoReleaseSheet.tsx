import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Image, type ImageLoadEventData } from 'expo-image';
import { useState } from 'react';
import {
  ActivityIndicator,
  type LayoutChangeEvent,
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import {
  ERROR_COLOR,
  MODAL_SCRIM_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SOFT_BACKGROUND_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';

import { ReportPublicationFlowError } from './api/reportPublicationFlow';
import {
  boxKey,
  type BoxRef,
  type ImageFrame,
  type PhotoReview,
  releasableBoxes,
  releaseSheetAction,
  releaseResultMessage,
} from './photoRedaction';
import { RedactionBoxChips, RedactionBoxMarkers } from './RedactionBoxPicker';
import { publicationFlowErrorMessage } from './publicationFlow';

/**
 * S15P31F104-289 자동으로 가린 곳 중 잘못 가린 상자를 눌러 골라 가리기를 풀어 달라고 하는 시트.
 * 리포트 생성 전(사진 공개 정하기)처럼 화면을 옮길 수 없는 곳에서 쓴다. 판단·다시 가리기는 서버와 GPU가 한다.
 */
export function PhotoReleaseSheet({
  category,
  load,
  onApprove,
  onClose,
  onReleased,
  queryKey,
  release,
  visible,
}: {
  category: string;
  load: () => Promise<PhotoReview>;
  /** 있으면, 고른 곳 없이 잘 가려졌다고 서버에 확인할 수 있다(확인 필요 사본은 READY가 된다). */
  onApprove?: (derivativeId: number) => Promise<unknown>;
  onClose: () => void;
  onReleased: () => void;
  queryKey: readonly unknown[];
  release: (baseDerivativeId: number, picks: BoxRef[]) => Promise<unknown>;
  visible: boolean;
}) {
  const insets = useSafeAreaInsets();
  const queryClient = useQueryClient();
  const [picks, setPicks] = useState<BoxRef[]>([]);
  const [frameSize, setFrameSize] = useState({ width: 0, height: 0 });
  const [natural, setNatural] = useState({ width: 0, height: 0 });
  // 확인·오류는 시트 안에 보여 준다. 시트(Modal) 위에 앱 공통 팝업을 띄우면 시트 뒤에 가려질 수 있다.
  const [confirming, setConfirming] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const query = useQuery({
    queryKey,
    queryFn: load,
    enabled: visible,
    refetchOnMount: 'always',
    // 다시 가리는 중이면 끝날 때까지 몇 초마다 다시 본다.
    refetchInterval: (current) =>
      visible && current.state.data?.derivativeStatus === 'PENDING' ? 3000 : false,
  });
  const review = query.data;
  const candidates = review ? releasableBoxes(review) : [];
  const message = releaseResultMessage(review?.release);
  const frame: ImageFrame = {
    frameWidth: frameSize.width,
    frameHeight: frameSize.height,
    naturalWidth: natural.width,
    naturalHeight: natural.height,
  };

  const mutation = useMutation({
    mutationFn: (selected: BoxRef[]) => release(review?.derivativeId as number, selected),
    onSuccess: async () => {
      setPicks([]);
      setConfirming(false);
      onReleased();
      await queryClient.invalidateQueries({ queryKey });
    },
    onError: (failure) => {
      setError(errorMessage(failure));
      setPicks([]);
      setConfirming(false);
      void queryClient.invalidateQueries({ queryKey });
    },
  });
  const approveMutation = useMutation({
    mutationFn: (derivativeId: number) => (onApprove ? onApprove(derivativeId) : Promise.resolve()),
    onError: (failure) => {
      setError(errorMessage(failure));
      void queryClient.invalidateQueries({ queryKey });
    },
  });

  const action = releaseSheetAction({
    picks: picks.length,
    review,
    // 사본을 다 불러와 본 뒤에만 승인한다(목록의 승인 규칙과 같음).
    copyLoaded: natural.width > 0,
    canApprove: onApprove !== undefined,
  });
  const busy = mutation.isPending || approveMutation.isPending;
  const toggle = (pick: BoxRef) => {
    setError(null);
    setConfirming(false);
    setPicks((current) =>
      current.some((item) => boxKey(item) === boxKey(pick))
        ? current.filter((item) => boxKey(item) !== boxKey(pick))
        : [...current, { kind: pick.kind, index: pick.index }],
    );
  };

  const close = () => {
    if (busy) return;
    setPicks([]);
    setConfirming(false);
    setError(null);
    onClose();
  };

  return (
    <Modal
      animationType="slide"
      onRequestClose={close}
      statusBarTranslucent
      transparent
      visible={visible}
    >
      <View style={styles.scrim}>
        <View style={[styles.sheet, { paddingBottom: insets.bottom + 16 }]}>
          <Text style={styles.title}>{category} · 가림 조정</Text>
          <ScrollView contentContainerStyle={styles.content}>
            {query.isPending ? (
              <ActivityIndicator color={PRIMARY_COLOR} style={styles.loading} />
            ) : query.isError || !review ? (
              <Text style={styles.body}>
                {publicationFlowErrorMessage(
                  query.error instanceof ReportPublicationFlowError ? query.error.code : undefined,
                )}
              </Text>
            ) : (
              <>
                <Text style={styles.body}>
                  {review.derivativeStatus === 'PENDING'
                    ? '다시 가리는 중이에요. 잠시만 기다려 주세요.'
                    : candidates.length > 0
                      ? '얼굴이나 번호판이 아닌데 가려진 부분을 눌러 선택해 주세요. 선택한 부분만 다시 보이게 할게요.'
                      : '조정할 수 있는 부분이 없어요.'}
                </Text>
                {message ? <Text style={styles.result}>{message}</Text> : null}
                {error ? (
                  <Text accessibilityLiveRegion="polite" style={styles.error}>
                    {error}
                  </Text>
                ) : null}
                <View
                  onLayout={(event: LayoutChangeEvent) => {
                    const { width, height } = event.nativeEvent.layout;
                    setFrameSize({ width, height });
                  }}
                  style={styles.frame}
                >
                  {review.copyUrl ? (
                    <Image
                      accessibilityLabel={`${category} 가린 사본`}
                      // 줄여서 불러오면 onLoad 크기가 줄어든 비트맵 크기라 점선 상자가 사본 픽셀과 어긋난다.
                      allowDownscaling={false}
                      contentFit="contain"
                      onLoad={(event: ImageLoadEventData) =>
                        setNatural({ width: event.source.width, height: event.source.height })
                      }
                      source={{ uri: review.copyUrl }}
                      style={StyleSheet.absoluteFill}
                    />
                  ) : null}
                  <RedactionBoxMarkers
                    candidates={candidates}
                    frame={frame}
                    onToggle={toggle}
                    picks={picks}
                  />
                </View>
                <RedactionBoxChips candidates={candidates} onToggle={toggle} picks={picks} />
              </>
            )}
          </ScrollView>
          {confirming ? (
            <View accessibilityLiveRegion="polite" style={styles.confirm}>
              <Text style={styles.confirmTitle}>선택한 {picks.length}곳을 다시 보이게 할까요?</Text>
              <Text style={styles.body}>
                원본에서 다시 확인해 그 부분만 보이게 할게요. 얼굴이나 번호판일 수 있으면 그대로
                가려 둬요.
              </Text>
            </View>
          ) : null}
          <View style={styles.actions}>
            <Pressable
              accessibilityRole="button"
              disabled={busy}
              onPress={() => (confirming ? setConfirming(false) : close())}
              style={({ pressed }) => [styles.button, styles.cancel, pressed && styles.pressed]}
            >
              <Text style={styles.cancelText}>{confirming ? '취소' : '닫기'}</Text>
            </Pressable>
            <Pressable
              accessibilityRole="button"
              accessibilityState={{ disabled: action === 'none' || busy }}
              disabled={action === 'none' || busy}
              onPress={() => {
                setError(null);
                if (action === 'release') {
                  if (confirming) mutation.mutate(picks);
                  else setConfirming(true);
                } else if (action === 'approve' && review?.derivativeId != null) {
                  approveMutation.mutate(review.derivativeId);
                }
              }}
              style={({ pressed }) => [
                styles.button,
                styles.primary,
                (action === 'none' || busy) && styles.disabled,
                pressed && styles.pressed,
              ]}
            >
              <Text style={styles.primaryText}>
                {busy
                  ? '요청 중…'
                  : action === 'release'
                    ? confirming
                      ? '보이게 하기'
                      : `선택한 ${picks.length}곳 보이게 하기`
                    : onApprove
                      ? '잘 가려졌어요'
                      : '보이게 할 곳을 선택해 주세요'}
              </Text>
            </Pressable>
          </View>
        </View>
      </View>
    </Modal>
  );
}

function errorMessage(failure: unknown): string {
  const code = failure instanceof ReportPublicationFlowError ? failure.code : undefined;
  return `처리하지 못했어요. ${publicationFlowErrorMessage(code)}`;
}

const styles = StyleSheet.create({
  scrim: { flex: 1, justifyContent: 'flex-end', backgroundColor: MODAL_SCRIM_COLOR },
  sheet: {
    maxHeight: '92%',
    paddingHorizontal: 20,
    paddingTop: 22,
    borderTopLeftRadius: 24,
    borderTopRightRadius: 24,
    backgroundColor: SURFACE_COLOR,
  },
  title: { color: TEXT_COLOR, fontSize: 18, fontWeight: '800' },
  content: { gap: 10, paddingTop: 10 },
  loading: { marginVertical: 32 },
  body: { color: MUTED_TEXT_COLOR, fontSize: 13, lineHeight: 20 },
  result: { color: TEXT_COLOR, fontSize: 13, fontWeight: '700', lineHeight: 20 },
  error: { color: ERROR_COLOR, fontSize: 13, fontWeight: '700', lineHeight: 20 },
  confirm: {
    gap: 4,
    marginTop: 12,
    padding: 12,
    borderRadius: 14,
    backgroundColor: SOFT_BACKGROUND_COLOR,
  },
  confirmTitle: { color: TEXT_COLOR, fontSize: 15, fontWeight: '800' },
  frame: {
    width: '100%',
    aspectRatio: 1,
    borderRadius: 16,
    overflow: 'hidden',
    backgroundColor: '#111',
  },
  actions: { flexDirection: 'row', gap: 10, marginTop: 14 },
  button: { flex: 1, alignItems: 'center', paddingVertical: 14, borderRadius: 14 },
  cancel: { backgroundColor: SOFT_BACKGROUND_COLOR },
  cancelText: { color: TEXT_COLOR, fontSize: 15, fontWeight: '800' },
  primary: { backgroundColor: PRIMARY_COLOR },
  primaryText: { color: SURFACE_COLOR, fontSize: 15, fontWeight: '800' },
  disabled: { opacity: 0.45 },
  pressed: { opacity: 0.7 },
});
