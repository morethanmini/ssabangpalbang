import Ionicons from '@expo/vector-icons/Ionicons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Image, type ImageLoadEventData } from 'expo-image';
import { StatusBar } from 'expo-status-bar';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useMemo, useState } from 'react';
import {
  ActivityIndicator,
  type LayoutChangeEvent,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { Gesture, GestureDetector } from 'react-native-gesture-handler';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { appAlert } from '@/components/AppDialog';
import {
  BORDER_COLOR,
  ERROR_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SCREEN_BACKGROUND_COLOR,
  SOFT_BACKGROUND_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import {
  getPhotoReview,
  photoReviewQueryKey,
  publicationPreviewQueryKey,
  redactPhoto,
  releasePhotoBoxes,
  ReportPublicationFlowError,
} from '@/features/report/api/reportPublicationFlow';
import {
  boxKey,
  type BoxRef,
  canAddBox,
  canConfirmNoMasking,
  dragToImageBox,
  type ImageBox,
  type ImageFrame,
  imageBoxToView,
  MAX_REDACTION_BOXES,
  type Point,
  redactionResultMessage,
  releasableBoxes,
  releaseResultMessage,
  reviewStatusMessage,
  toImageBox,
} from '@/features/report/photoRedaction';
import { reportDetailQueryKey } from '@/features/report/api/reportDetail';
import { publicationFlowErrorMessage } from '@/features/report/publicationFlow';

type ViewMode = 'copy' | 'original';

function firstParam(value: string | string[] | undefined): string | undefined {
  return Array.isArray(value) ? value[0] : value;
}

/**
 * 공개 전 마스킹 수동 보완(FE-004). 공개 설정 화면에서 내 사진을 눌러 들어온다.
 * 원본과 공개용 사본을 번갈아 보고, 사본 위에 손가락으로 네모를 그어 놓친 얼굴·번호판을 고른다.
 * 실제로 칠하는 건 서버이며, 새 사본은 공개 설정 화면에서 다시 승인해야 공개된다.
 */
export default function ReportPhotoRedactionScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const queryClient = useQueryClient();
  const params = useLocalSearchParams<{
    reportId?: string | string[];
    fieldRecordId?: string | string[];
    category?: string | string[];
  }>();
  const reportId = Number(firstParam(params.reportId));
  const fieldRecordId = Number(firstParam(params.fieldRecordId));
  const category = firstParam(params.category) ?? '내 사진';
  const isValid =
    Number.isSafeInteger(reportId) &&
    reportId > 0 &&
    Number.isSafeInteger(fieldRecordId) &&
    fieldRecordId > 0;

  const [mode, setMode] = useState<ViewMode>('copy');
  const [boxes, setBoxes] = useState<ImageBox[]>([]);
  const [frameSize, setFrameSize] = useState({ width: 0, height: 0 });
  const [natural, setNatural] = useState({ width: 0, height: 0 });
  const [dragStart, setDragStart] = useState<Point | null>(null);
  const [dragEnd, setDragEnd] = useState<Point | null>(null);
  // 가리기 취소: 자동으로 가린 상자를 눌러 고른다. 켜 있으면 네모 그리기는 쉰다.
  const [releaseMode, setReleaseMode] = useState(false);
  const [releasePicks, setReleasePicks] = useState<BoxRef[]>([]);

  const reviewQuery = useQuery({
    queryKey: photoReviewQueryKey(reportId, fieldRecordId),
    enabled: isValid,
    queryFn: () => getPhotoReview(reportId, fieldRecordId),
    // 가리는 중(가리기 취소 포함)이면 끝날 때까지 몇 초마다 다시 본다.
    refetchInterval: (query) => (query.state.data?.derivativeStatus === 'PENDING' ? 3000 : false),
  });
  const review = reviewQuery.data;
  const drawable =
    mode === 'copy' && review?.redactable === true && review.copyUrl !== null && !releaseMode;
  const releaseCandidates = review ? releasableBoxes(review) : [];
  const releaseMessage = releaseResultMessage(review?.release);

  const frame: ImageFrame = {
    frameWidth: frameSize.width,
    frameHeight: frameSize.height,
    naturalWidth: natural.width,
    naturalHeight: natural.height,
  };
  const allowDraw = drawable && canAddBox(boxes);

  // 시작점은 이벤트의 현재 위치에서 이동량을 빼서 구한다(따로 저장하지 않음). JS 스레드에서 상태만 바꾼다.
  const drawGesture = useMemo(() => {
    const fit: ImageFrame = {
      frameWidth: frameSize.width,
      frameHeight: frameSize.height,
      naturalWidth: natural.width,
      naturalHeight: natural.height,
    };
    return Gesture.Pan()
      .runOnJS(true)
      .enabled(allowDraw)
      .minDistance(0)
      .onBegin((event) => {
        setDragStart({ x: event.x, y: event.y });
        setDragEnd({ x: event.x, y: event.y });
      })
      .onUpdate((event) => {
        setDragEnd({ x: event.x, y: event.y });
      })
      .onEnd((event) => {
        const box = dragToImageBox(
          { x: event.x - event.translationX, y: event.y - event.translationY },
          { x: event.x, y: event.y },
          fit,
        );
        if (box) setBoxes((current) => (canAddBox(current) ? [...current, box] : current));
      })
      .onFinalize(() => {
        setDragStart(null);
        setDragEnd(null);
      });
  }, [allowDraw, frameSize.width, frameSize.height, natural.width, natural.height]);

  const mutation = useMutation({
    mutationFn: (selected: ImageBox[]) =>
      redactPhoto(reportId, fieldRecordId, review?.derivativeId as number, selected),
    onSuccess: async (result, selected) => {
      setBoxes([]);
      await queryClient.invalidateQueries({ queryKey: publicationPreviewQueryKey(reportId) });
      await queryClient.invalidateQueries({
        queryKey: photoReviewQueryKey(reportId, fieldRecordId),
      });
      if (result.publicationWithdrawn) {
        await queryClient.invalidateQueries({ queryKey: ['report-publication'] });
        // 재처리로 공개본이 내려가면 리포트 상세의 공개 사진도 빠진다.
        await queryClient.invalidateQueries({ queryKey: reportDetailQueryKey(reportId) });
      }
      appAlert(
        selected.length === 0 ? '확인했어요' : '더 가렸어요',
        redactionResultMessage(result, selected.length === 0),
        [{ text: '공개 설정으로', onPress: goBack }],
      );
    },
    onError: (error) => {
      const code = error instanceof ReportPublicationFlowError ? error.code : undefined;
      appAlert('처리하지 못했어요', publicationFlowErrorMessage(code));
      if (code === 'MEDIA_DERIVATIVE_STATE_CONFLICT') {
        setBoxes([]);
        void queryClient.invalidateQueries({
          queryKey: photoReviewQueryKey(reportId, fieldRecordId),
        });
      }
    },
  });

  const releaseMutation = useMutation({
    mutationFn: (picks: BoxRef[]) =>
      releasePhotoBoxes(reportId, fieldRecordId, review?.derivativeId as number, picks),
    onSuccess: async () => {
      setReleasePicks([]);
      setReleaseMode(false);
      await queryClient.invalidateQueries({ queryKey: publicationPreviewQueryKey(reportId) });
      await queryClient.invalidateQueries({
        queryKey: photoReviewQueryKey(reportId, fieldRecordId),
      });
    },
    onError: (error) => {
      const code = error instanceof ReportPublicationFlowError ? error.code : undefined;
      appAlert('처리하지 못했어요', publicationFlowErrorMessage(code));
      setReleasePicks([]);
      void queryClient.invalidateQueries({
        queryKey: photoReviewQueryKey(reportId, fieldRecordId),
      });
    },
  });

  const togglePick = (pick: BoxRef) => {
    setReleasePicks((current) =>
      current.some((item) => boxKey(item) === boxKey(pick))
        ? current.filter((item) => boxKey(item) !== boxKey(pick))
        : [...current, { kind: pick.kind, index: pick.index }],
    );
  };

  const submitRelease = () => {
    appAlert(
      '선택한 부분을 다시 보이게 할까요?',
      `선택한 ${releasePicks.length}곳을 원본에서 다시 확인해 그 부분만 보이게 할게요. 얼굴이나 번호판일 수 있으면 그대로 가려 둬요. 새 사본은 공개 설정에서 다시 승인해야 공개돼요.`,
      [
        { text: '취소', style: 'cancel' },
        { text: '보이게 하기', onPress: () => releaseMutation.mutate(releasePicks) },
      ],
    );
  };

  function goBack() {
    if (router.canGoBack()) {
      router.back();
      return;
    }
    router.replace('/(app)/(tabs)/my');
  }

  const onFrameLayout = (event: LayoutChangeEvent) => {
    const { width, height } = event.nativeEvent.layout;
    setFrameSize({ width, height });
  };

  const onCopyLoad = (event: ImageLoadEventData) => {
    setNatural({ width: event.source.width, height: event.source.height });
  };

  const submit = () => {
    appAlert(
      '고른 곳을 가린 사본을 만들까요?',
      `${boxes.length}곳을 검은색으로 가려요. 새 사본은 공개 설정에서 다시 승인해야 공개돼요.`,
      [
        { text: '취소', style: 'cancel' },
        { text: '가리기', onPress: () => mutation.mutate(boxes) },
      ],
    );
  };

  const confirmNoMasking = () => {
    appAlert('가릴 곳이 없나요?', '자동으로 가린 결과를 그대로 공개 가능한 사본으로 확인해요.', [
      { text: '취소', style: 'cancel' },
      { text: '확인', onPress: () => mutation.mutate([]) },
    ]);
  };

  const errorCode =
    reviewQuery.error instanceof ReportPublicationFlowError ? reviewQuery.error.code : undefined;
  const busy = mutation.isPending || releaseMutation.isPending;
  const liveBox = dragStart && dragEnd ? dragToImageBox(dragStart, dragEnd, frame) : null;
  const imageUrl = mode === 'copy' ? review?.copyUrl : review?.originalUrl;

  return (
    <View style={styles.screen}>
      <StatusBar style="dark" />
      <View style={[styles.header, { paddingTop: insets.top + 10 }]}>
        <Pressable
          accessibilityLabel="뒤로 가기"
          accessibilityRole="button"
          onPress={goBack}
          style={({ pressed }) => [styles.headerButton, pressed && styles.pressed]}
        >
          <Ionicons color={TEXT_COLOR} name="chevron-back" size={25} />
        </Pressable>
        <Text style={styles.headerTitle}>사진 가림 확인</Text>
        <View style={styles.headerButton} />
      </View>

      {!isValid ? (
        <View style={styles.state}>
          <Text style={styles.stateTitle}>사진을 찾을 수 없어요</Text>
        </View>
      ) : reviewQuery.isPending ? (
        <View style={styles.state}>
          <ActivityIndicator color={PRIMARY_COLOR} />
        </View>
      ) : reviewQuery.isError || !review ? (
        <View style={styles.state}>
          <Ionicons color={ERROR_COLOR} name="alert-circle-outline" size={30} />
          <Text style={styles.stateTitle}>{publicationFlowErrorMessage(errorCode)}</Text>
          {errorCode === 'REPORT_PUBLICATION_FORBIDDEN' ? null : (
            <Pressable
              accessibilityRole="button"
              onPress={() => void reviewQuery.refetch()}
              style={({ pressed }) => [styles.secondaryButton, pressed && styles.pressed]}
            >
              <Text style={styles.secondaryButtonText}>다시 시도</Text>
            </Pressable>
          )}
        </View>
      ) : (
        <ScrollView
          contentContainerStyle={[
            styles.content,
            { paddingBottom: Math.max(insets.bottom, 20) + 24 },
          ]}
          scrollEnabled={dragStart === null}
          showsVerticalScrollIndicator={false}
        >
          <View style={styles.card}>
            <Text style={styles.cardTitle}>{category}</Text>
            <Text style={styles.bodyText}>{reviewStatusMessage(review)}</Text>
            {releaseMessage ? <Text style={styles.mutedText}>{releaseMessage}</Text> : null}
          </View>

          <View style={styles.segment} accessibilityRole="tablist">
            {(['copy', 'original'] as const).map((value) => (
              <Pressable
                key={value}
                accessibilityRole="tab"
                accessibilityState={{ selected: mode === value }}
                onPress={() => setMode(value)}
                style={[styles.segmentItem, mode === value && styles.segmentItemActive]}
              >
                <Text style={[styles.segmentText, mode === value && styles.segmentTextActive]}>
                  {value === 'copy' ? '공개용 사본' : '원본(나만 보기)'}
                </Text>
              </Pressable>
            ))}
          </View>

          <View onLayout={onFrameLayout} style={styles.frame}>
            {imageUrl ? (
              <Image
                accessibilityLabel={
                  mode === 'copy' ? `${category} 공개용 사본` : `${category} 원본`
                }
                // 줄여서 불러오면 onLoad 크기가 줄어든 비트맵 크기라 고른 영역이 사본 픽셀과 어긋난다.
                allowDownscaling={false}
                contentFit="contain"
                onLoad={mode === 'copy' ? onCopyLoad : undefined}
                source={{ uri: imageUrl }}
                style={StyleSheet.absoluteFill}
              />
            ) : (
              <View style={styles.frameEmpty}>
                <Ionicons color={MUTED_TEXT_COLOR} name="image-outline" size={28} />
                <Text style={styles.mutedText}>볼 수 있는 사본이 없어요.</Text>
              </View>
            )}
            {mode === 'copy' ? (
              <GestureDetector gesture={drawGesture}>
                <View
                  accessibilityHint={
                    drawable ? '손가락으로 끌어 가릴 곳을 네모로 고릅니다.' : undefined
                  }
                  style={StyleSheet.absoluteFill}
                >
                  {boxes.map((box, index) => {
                    const rect = imageBoxToView(box, frame);
                    return rect ? (
                      <View
                        key={`${box.x}-${box.y}-${index}`}
                        pointerEvents="none"
                        style={[
                          styles.box,
                          { left: rect.x, top: rect.y, width: rect.width, height: rect.height },
                        ]}
                      />
                    ) : null;
                  })}
                  {releaseMode
                    ? releaseCandidates.map((candidate) => {
                        const imageBox = toImageBox(candidate.box);
                        const rect = imageBox ? imageBoxToView(imageBox, frame) : null;
                        const picked = releasePicks.some(
                          (item) => boxKey(item) === boxKey(candidate),
                        );
                        return rect ? (
                          <Pressable
                            key={boxKey(candidate)}
                            accessibilityLabel={`${candidate.kind === 'PLATE' ? '번호판' : '얼굴'}으로 가린 곳 ${candidate.index + 1}`}
                            accessibilityRole="checkbox"
                            accessibilityState={{ checked: picked }}
                            hitSlop={8}
                            onPress={() => togglePick(candidate)}
                            style={[
                              styles.releaseBox,
                              picked && styles.releaseBoxPicked,
                              { left: rect.x, top: rect.y, width: rect.width, height: rect.height },
                            ]}
                          />
                        ) : null;
                      })
                    : null}
                  {liveBox
                    ? (() => {
                        const rect = imageBoxToView(liveBox, frame);
                        return rect ? (
                          <View
                            pointerEvents="none"
                            style={[
                              styles.box,
                              styles.liveBox,
                              { left: rect.x, top: rect.y, width: rect.width, height: rect.height },
                            ]}
                          />
                        ) : null;
                      })()
                    : null}
                </View>
              </GestureDetector>
            ) : null}
          </View>

          {mode === 'original' ? (
            <Text style={styles.mutedText}>
              원본은 나에게만 보이고 공개 리포트에는 절대 쓰이지 않아요.
            </Text>
          ) : drawable ? (
            <View style={styles.card}>
              <Text style={styles.mutedText}>
                {`놓친 얼굴·번호판을 손가락으로 끌어 네모로 고르세요. 고른 곳은 검은색으로 가려져요. (${boxes.length}/${MAX_REDACTION_BOXES})`}
              </Text>
              <View style={styles.row}>
                <Pressable
                  accessibilityRole="button"
                  accessibilityState={{ disabled: boxes.length === 0 || busy }}
                  disabled={boxes.length === 0 || busy}
                  onPress={() => setBoxes((current) => current.slice(0, -1))}
                  style={({ pressed }) => [
                    styles.smallButton,
                    boxes.length === 0 && styles.disabledButton,
                    pressed && styles.pressed,
                  ]}
                >
                  <Text style={styles.secondaryButtonText}>되돌리기</Text>
                </Pressable>
                <Pressable
                  accessibilityRole="button"
                  accessibilityState={{ disabled: boxes.length === 0 || busy }}
                  disabled={boxes.length === 0 || busy}
                  onPress={() => setBoxes([])}
                  style={({ pressed }) => [
                    styles.smallButton,
                    boxes.length === 0 && styles.disabledButton,
                    pressed && styles.pressed,
                  ]}
                >
                  <Text style={styles.secondaryButtonText}>모두 지우기</Text>
                </Pressable>
              </View>
              <Pressable
                accessibilityRole="button"
                accessibilityState={{ disabled: boxes.length === 0 || busy }}
                disabled={boxes.length === 0 || busy}
                onPress={submit}
                style={({ pressed }) => [
                  styles.primaryButton,
                  boxes.length === 0 && styles.disabledButton,
                  pressed && styles.pressed,
                ]}
              >
                <Text style={styles.primaryButtonText}>고른 곳 가린 사본 만들기</Text>
              </Pressable>
              {canConfirmNoMasking(review) ? (
                <Pressable
                  accessibilityRole="button"
                  accessibilityState={{ disabled: boxes.length > 0 || busy }}
                  disabled={boxes.length > 0 || busy}
                  onPress={confirmNoMasking}
                  style={({ pressed }) => [
                    styles.secondaryButton,
                    boxes.length > 0 && styles.disabledButton,
                    pressed && styles.pressed,
                  ]}
                >
                  <Text style={styles.secondaryButtonText}>가릴 곳 없음, 이대로 확인</Text>
                </Pressable>
              ) : null}
            </View>
          ) : null}

          {mode === 'copy' && releaseCandidates.length > 0 ? (
            <View style={styles.card}>
              <Text style={styles.cardTitle}>가림 조정</Text>
              <Text style={styles.mutedText}>
                {releaseMode
                  ? `얼굴이나 번호판이 아닌데 가려진 부분을 눌러 선택해 주세요. (${releasePicks.length}곳 선택)`
                  : '얼굴이나 번호판이 아닌데 가려진 부분이 있으면 다시 보이게 할 수 있어요. 리포트를 공개하기 전에만 할 수 있어요.'}
              </Text>
              {releaseMode ? (
                <>
                  <Pressable
                    accessibilityRole="button"
                    accessibilityState={{ disabled: releasePicks.length === 0 || busy }}
                    disabled={releasePicks.length === 0 || busy}
                    onPress={submitRelease}
                    style={({ pressed }) => [
                      styles.primaryButton,
                      releasePicks.length === 0 && styles.disabledButton,
                      pressed && styles.pressed,
                    ]}
                  >
                    <Text style={styles.primaryButtonText}>선택한 곳 보이게 하기</Text>
                  </Pressable>
                  <Pressable
                    accessibilityRole="button"
                    disabled={busy}
                    onPress={() => {
                      setReleaseMode(false);
                      setReleasePicks([]);
                    }}
                    style={({ pressed }) => [styles.secondaryButton, pressed && styles.pressed]}
                  >
                    <Text style={styles.secondaryButtonText}>그만두기</Text>
                  </Pressable>
                </>
              ) : (
                <Pressable
                  accessibilityRole="button"
                  accessibilityState={{ disabled: boxes.length > 0 || busy }}
                  disabled={boxes.length > 0 || busy}
                  onPress={() => setReleaseMode(true)}
                  style={({ pressed }) => [
                    styles.secondaryButton,
                    boxes.length > 0 && styles.disabledButton,
                    pressed && styles.pressed,
                  ]}
                >
                  <Text style={styles.secondaryButtonText}>가림 조정</Text>
                </Pressable>
              )}
            </View>
          ) : null}

          {busy ? <ActivityIndicator color={PRIMARY_COLOR} /> : null}
        </ScrollView>
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: SCREEN_BACKGROUND_COLOR },
  header: {
    minHeight: 66,
    paddingHorizontal: 12,
    backgroundColor: SCREEN_BACKGROUND_COLOR,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  headerButton: {
    width: 44,
    height: 44,
    borderRadius: 22,
    alignItems: 'center',
    justifyContent: 'center',
  },
  headerTitle: { color: TEXT_COLOR, fontSize: 19, fontWeight: '900', letterSpacing: -0.5 },
  content: { paddingHorizontal: 20, paddingTop: 8, gap: 12 },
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
  segment: {
    flexDirection: 'row',
    padding: 4,
    borderRadius: 22,
    backgroundColor: SOFT_BACKGROUND_COLOR,
  },
  segmentItem: {
    flex: 1,
    minHeight: 36,
    borderRadius: 18,
    alignItems: 'center',
    justifyContent: 'center',
  },
  segmentItemActive: { backgroundColor: SURFACE_COLOR },
  segmentText: { color: MUTED_TEXT_COLOR, fontSize: 13, fontWeight: '800' },
  segmentTextActive: { color: TEXT_COLOR },
  frame: {
    width: '100%',
    aspectRatio: 1,
    borderRadius: 16,
    overflow: 'hidden',
    backgroundColor: '#111',
  },
  frameEmpty: { flex: 1, alignItems: 'center', justifyContent: 'center', gap: 6 },
  box: {
    position: 'absolute',
    backgroundColor: 'rgba(0, 0, 0, 0.85)',
    borderWidth: 2,
    borderColor: SOFT_GREEN_COLOR,
  },
  liveBox: { backgroundColor: 'rgba(0, 0, 0, 0.45)', borderStyle: 'dashed' },
  releaseBox: {
    position: 'absolute',
    borderWidth: 2,
    borderStyle: 'dashed',
    borderColor: '#FFFFFF',
  },
  releaseBoxPicked: {
    borderStyle: 'solid',
    borderColor: SOFT_GREEN_COLOR,
    backgroundColor: 'rgba(255, 255, 255, 0.25)',
  },
  row: { flexDirection: 'row', gap: 8 },
  primaryButton: {
    minHeight: 46,
    borderRadius: 23,
    backgroundColor: PRIMARY_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  primaryButtonText: { color: SURFACE_COLOR, fontSize: 14, fontWeight: '800' },
  secondaryButton: {
    minHeight: 42,
    paddingHorizontal: 16,
    borderRadius: 21,
    backgroundColor: SOFT_GREEN_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  secondaryButtonText: { color: PRIMARY_COLOR, fontSize: 14, fontWeight: '800' },
  smallButton: {
    minHeight: 34,
    paddingHorizontal: 12,
    borderRadius: 17,
    backgroundColor: SOFT_BACKGROUND_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  disabledButton: { opacity: 0.4 },
  state: {
    flex: 1,
    minHeight: 280,
    alignItems: 'center',
    justifyContent: 'center',
    gap: 10,
    padding: 24,
  },
  stateTitle: { color: TEXT_COLOR, fontSize: 15, fontWeight: '800', textAlign: 'center' },
  pressed: { opacity: 0.65 },
});
