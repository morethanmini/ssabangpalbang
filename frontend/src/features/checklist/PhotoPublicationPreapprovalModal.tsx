import Ionicons from '@expo/vector-icons/Ionicons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Image } from 'expo-image';
import { useState } from 'react';
import {
  ActivityIndicator,
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { appAlert } from '@/components/AppDialog';
import {
  BORDER_COLOR,
  MODAL_SCRIM_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SOFT_BACKGROUND_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import { FullscreenImageViewer } from '@/features/community/PostImageGallery';
import {
  confirmPreapprovalPhoto,
  getPhotoPreapproval,
  getPreapprovalPhotoReview,
  photoPreapprovalQueryKey,
  preapprovalPhotoReviewQueryKey,
  releasePreapprovalPhoto,
  ReportPublicationFlowError,
  setPreapprovalPhotosPublic,
  setPreapprovalPublicationConsent,
} from '@/features/report/api/reportPublicationFlow';
import { PhotoPrivacyNotice } from '@/features/report/PhotoPrivacyNotice';
import { PhotoReleaseSheet } from '@/features/report/PhotoReleaseSheet';
import { PhotosPublicSwitch } from '@/features/report/PhotosPublicSwitch';
import {
  photoPublicationSummary,
  photoRefreshInterval,
  photoPreviewKey,
  photoStatusLabel,
  publicationFlowErrorMessage,
  type PublicationMyPhoto,
} from '@/features/report/publicationFlow';
import { useLoadedPhotoPreviews } from '@/features/report/useLoadedPhotoPreviews';

/**
 * 임장을 끝내기 직전(리포트 생성 전)에 정한다(S15P31F104-289).
 * - 참여자 모두: 내 기록 공개 동의. 리포트가 만들어질 때 작성자 전원이 동의했으면 바로 공개된다.
 * - 스터디장: 사진 공개 예/아니오(서버가 스터디원에게는 사진 목록을 주지 않는다).
 */
export function PhotoPublicationPreapprovalModal({
  onCancel,
  onContinue,
  studyId,
  visible,
}: {
  onCancel: () => void;
  onContinue: () => void;
  studyId: number;
  visible: boolean;
}) {
  const insets = useSafeAreaInsets();
  const queryClient = useQueryClient();
  const [viewerStartIndex, setViewerStartIndex] = useState<number | null>(null);
  const [releaseTarget, setReleaseTarget] = useState<PublicationMyPhoto | null>(null);
  // 가림 조정 화면에서 '잘 가려졌어요'로 확인한 사진은 이 화면에서 조정 버튼을 숨긴다.
  const [confirmedIds, setConfirmedIds] = useState<ReadonlySet<number>>(new Set());
  const previews = useLoadedPhotoPreviews();
  const query = useQuery({
    queryKey: photoPreapprovalQueryKey(studyId),
    queryFn: () => getPhotoPreapproval(studyId),
    enabled: visible,
    retry: false,
    refetchOnMount: 'always',
    refetchInterval: (current) =>
      visible
        ? photoRefreshInterval(
            current.state.data?.photos ?? [],
            current.state.dataUpdateCount,
            current.state.status === 'error',
          )
        : false,
  });
  const mutation = useMutation({
    mutationFn: (photosPublic: boolean) => setPreapprovalPhotosPublic(studyId, photosPublic),
    onSettled: () => queryClient.invalidateQueries({ queryKey: photoPreapprovalQueryKey(studyId) }),
    onError: (error) =>
      appAlert(
        '사진 공개',
        error instanceof ReportPublicationFlowError
          ? error.message
          : publicationFlowErrorMessage(undefined),
      ),
  });

  const consentMutation = useMutation({
    mutationFn: (consented: boolean) => setPreapprovalPublicationConsent(studyId, consented),
    onSettled: () => queryClient.invalidateQueries({ queryKey: photoPreapprovalQueryKey(studyId) }),
    onError: (error) =>
      appAlert(
        '기록 공개 동의',
        error instanceof ReportPublicationFlowError
          ? error.message
          : publicationFlowErrorMessage(undefined),
      ),
  });

  const photos = query.data?.photos ?? [];
  const consented = query.data?.publicationConsented === true;
  const viewablePhotos = photos.filter((photo) => photo.previewUrl);
  const viewableUrls = viewablePhotos.map((photo) => photo.previewUrl as string);
  const busy = mutation.isPending || consentMutation.isPending;
  const photosPublic = query.data?.photosPublic === true;
  const canContinue = !query.isPending && !query.isFetching && !busy;

  return (
    <Modal
      animationType="slide"
      onRequestClose={() => {
        if (!busy) onCancel();
      }}
      statusBarTranslucent
      transparent
      visible={visible}
    >
      <View style={styles.scrim}>
        <View style={[styles.sheet, { paddingBottom: insets.bottom + 16 }]}>
          {/* 설명·안내는 시트 안에서 스크롤하고, 취소/계속 버튼은 아래에 고정한다. */}
          <ScrollView nestedScrollEnabled style={styles.content}>
            <Text style={styles.title}>임장을 끝내기 전에{`\n`}공개를 정해 주세요</Text>
            <Text style={styles.body}>
              임장을 끝내면 리포트가 만들어져요. 참여자가 모두 기록 공개에 동의했으면 리포트가 바로
              공개되고, 사진 공개가 켜져 있으면 얼굴·차량 번호판을 가린 사진도 함께 공개돼요.
            </Text>
            {photos.length > 0 ? <PhotoPrivacyNotice style={styles.privacyNotice} /> : null}

            {query.isPending ? (
              <ActivityIndicator color={PRIMARY_COLOR} style={styles.loading} />
            ) : query.isError ? (
              <View>
                <Text style={styles.errorText}>
                  {query.error instanceof ReportPublicationFlowError
                    ? query.error.message
                    : publicationFlowErrorMessage(undefined)}
                </Text>
                <Text style={styles.hint}>
                  사진 공개 설정은 바꾸지 않아요. 리포트가 만들어진 뒤 공개 설정에서 다시 확인할 수
                  있어요.
                </Text>
              </View>
            ) : (
              <>
                <PhotosPublicSwitch
                  caption="켜면 리포트가 만들어질 때 내 기록 공개에 동의한 것으로 봐요. 모두 동의하면 바로 공개돼요."
                  disabled={busy}
                  onChange={(next) => consentMutation.mutate(next)}
                  title="내 기록 공개 동의"
                  value={consented}
                />
                {photos.length > 0 ? (
                  <PhotosPublicSwitch
                    disabled={busy}
                    onChange={(next) => mutation.mutate(next)}
                    value={photosPublic}
                  />
                ) : null}
                <ScrollView
                  contentContainerStyle={styles.list}
                  nestedScrollEnabled
                  style={styles.listScroll}
                >
                  {photos.map((photo) => {
                    return (
                      <View key={photo.fieldRecordId} style={styles.row}>
                        {photo.previewUrl ? (
                          <Pressable
                            accessibilityLabel={`${photo.category} 사진 가린 사본, 눌러서 크게 보기`}
                            accessibilityRole="imagebutton"
                            onPress={() =>
                              setViewerStartIndex(
                                viewablePhotos.findIndex(
                                  (item) => item.fieldRecordId === photo.fieldRecordId,
                                ),
                              )
                            }
                          >
                            <Image
                              key={photoPreviewKey(photo)}
                              contentFit="cover"
                              source={{ uri: photo.previewUrl, cacheKey: photoPreviewKey(photo) }}
                              onLoad={() => previews.onLoad(photo)}
                              onError={() => previews.onError(photo)}
                              style={styles.thumb}
                            />
                          </Pressable>
                        ) : photo.originalUrl ? (
                          // 가린 사본이 아직 없으면 본인 원본을 보여 준다. 승인은 사본이 준비된 뒤에만 된다.
                          <Image
                            accessibilityLabel={`${photo.category} 사진 원본, 공개되지 않음`}
                            contentFit="cover"
                            source={{
                              uri: photo.originalUrl,
                              cacheKey: `original:${photo.fieldRecordId}`,
                            }}
                            style={styles.thumb}
                          />
                        ) : (
                          <View style={[styles.thumb, styles.thumbMissing]}>
                            <Ionicons color={MUTED_TEXT_COLOR} name="image-outline" size={20} />
                          </View>
                        )}
                        <View style={styles.rowBody}>
                          <Text numberOfLines={1} style={styles.rowTitle}>
                            {photo.category}
                          </Text>
                          <Text style={styles.rowStatus}>{photoStatusLabel(photo)}</Text>
                          {!photo.previewUrl && photo.originalUrl ? (
                            <Text style={styles.rowStatus}>
                              지금은 원본이 보여요. 공개되는 건 가린 사본이에요.
                            </Text>
                          ) : null}
                          {photo.adjustable && !confirmedIds.has(photo.fieldRecordId) ? (
                            <Pressable
                              accessibilityLabel={`${photo.category} 사진 가림 조정`}
                              accessibilityRole="button"
                              disabled={busy}
                              hitSlop={6}
                              onPress={() => setReleaseTarget(photo)}
                            >
                              <Text style={styles.linkText}>가림 조정</Text>
                            </Pressable>
                          ) : null}
                        </View>
                      </View>
                    );
                  })}
                </ScrollView>
              </>
            )}

            {photos.length > 0 ? (
              <Text style={styles.summary}>{photoPublicationSummary(photosPublic, photos)}</Text>
            ) : null}
            <Text style={styles.hint}>
              기록 공개 동의는 참여자마다 따로 해요. 리포트가 만들어진 뒤에도 공개 설정에서 바꿀 수
              있어요.
            </Text>
            {photos.length > 0 ? (
              <>
                <Text style={styles.hint}>
                  사진 상태는 잠시 자동 갱신해요. 이후에는 사진 상태 다시 확인을 눌러 주세요.
                </Text>
                <Pressable
                  accessibilityRole="button"
                  disabled={busy || query.isFetching}
                  onPress={() => {
                    void query.refetch();
                  }}
                  style={styles.retryButton}
                >
                  <Text style={styles.secondaryButtonText}>
                    {query.isFetching ? '확인 중…' : '사진 상태 다시 확인'}
                  </Text>
                </Pressable>
              </>
            ) : null}
          </ScrollView>

          <View style={styles.actions}>
            <Pressable
              accessibilityRole="button"
              disabled={busy}
              onPress={onCancel}
              style={({ pressed }) => [
                styles.footerButton,
                styles.cancelButton,
                pressed && styles.pressed,
              ]}
            >
              <Text style={styles.cancelButtonText}>취소</Text>
            </Pressable>
            <Pressable
              accessibilityHint="임장 종료 확인으로 넘어가요"
              accessibilityRole="button"
              accessibilityState={{ disabled: !canContinue }}
              disabled={!canContinue}
              onPress={() => {
                if (!canContinue) return;
                if (query.isError) {
                  appAlert(
                    '사진 확인 없이 계속할까요?',
                    '사진 공개 설정은 바꾸지 않아요. 리포트가 만들어진 뒤 공개 설정에서 확인해 주세요.',
                    [
                      { text: '취소', style: 'cancel' },
                      { text: '기존 설정으로 계속', onPress: onContinue },
                    ],
                  );
                } else onContinue();
              }}
              style={({ pressed }) => [
                styles.footerButton,
                styles.nextButton,
                !canContinue && styles.disabled,
                pressed && styles.pressed,
              ]}
            >
              <Text style={styles.nextButtonText}>
                {query.isError ? '기존 설정으로 계속' : '계속'}
              </Text>
            </Pressable>
          </View>
        </View>
      </View>
      {releaseTarget ? (
        <PhotoReleaseSheet
          category={releaseTarget.category}
          load={() => getPreapprovalPhotoReview(studyId, releaseTarget.fieldRecordId)}
          onApprove={async (derivativeId) => {
            await confirmPreapprovalPhoto(studyId, releaseTarget.fieldRecordId, derivativeId);
            setConfirmedIds((current) => new Set(current).add(releaseTarget.fieldRecordId));
            setReleaseTarget(null);
            void queryClient.invalidateQueries({ queryKey: photoPreapprovalQueryKey(studyId) });
          }}
          onClose={() => {
            setReleaseTarget(null);
            void queryClient.invalidateQueries({ queryKey: photoPreapprovalQueryKey(studyId) });
          }}
          onReleased={() =>
            void queryClient.invalidateQueries({ queryKey: photoPreapprovalQueryKey(studyId) })
          }
          queryKey={preapprovalPhotoReviewQueryKey(studyId, releaseTarget.fieldRecordId)}
          release={(base, picks) =>
            releasePreapprovalPhoto(studyId, releaseTarget.fieldRecordId, base, picks)
          }
          visible
        />
      ) : null}
      <FullscreenImageViewer
        images={viewableUrls}
        key={viewerStartIndex ?? 'closed'}
        labelPrefix="가린 사진"
        onClose={() => setViewerStartIndex(null)}
        startIndex={viewerStartIndex}
      />
    </Modal>
  );
}

const styles = StyleSheet.create({
  scrim: { flex: 1, justifyContent: 'flex-end', backgroundColor: MODAL_SCRIM_COLOR },
  sheet: {
    maxHeight: '86%',
    paddingHorizontal: 22,
    paddingTop: 24,
    borderTopLeftRadius: 24,
    borderTopRightRadius: 24,
    backgroundColor: SURFACE_COLOR,
  },
  title: { color: TEXT_COLOR, fontSize: 20, fontWeight: '800', lineHeight: 28 },
  body: { marginTop: 10, color: MUTED_TEXT_COLOR, fontSize: 13, lineHeight: 20 },
  privacyNotice: { marginTop: 10 },
  loading: { marginVertical: 32 },
  errorText: { marginVertical: 24, color: TEXT_COLOR, fontSize: 14, lineHeight: 20 },
  // 사진이 많으면 2장 반(사진 줄 86px + 간격 10px 기준)까지 보여 아래에 더 있다는 걸 알 수 있게 한다.
  listScroll: { marginTop: 16, maxHeight: 240 },
  content: { flexShrink: 1 },
  list: { gap: 10 },
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
    padding: 10,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 14,
  },
  thumb: { width: 64, height: 64, borderRadius: 10, backgroundColor: SOFT_BACKGROUND_COLOR },
  thumbMissing: { alignItems: 'center', justifyContent: 'center' },
  rowBody: { flex: 1, minWidth: 0, gap: 4 },
  rowTitle: { color: TEXT_COLOR, fontSize: 14, fontWeight: '700' },
  rowStatus: { color: MUTED_TEXT_COLOR, fontSize: 12 },
  primaryButton: {
    paddingHorizontal: 12,
    paddingVertical: 8,
    borderRadius: 10,
    backgroundColor: PRIMARY_COLOR,
  },
  primaryButtonText: { color: SURFACE_COLOR, fontSize: 13, fontWeight: '800' },
  secondaryButton: {
    paddingHorizontal: 12,
    paddingVertical: 8,
    borderRadius: 10,
    backgroundColor: SOFT_GREEN_COLOR,
  },
  secondaryButtonText: { color: PRIMARY_COLOR, fontSize: 13, fontWeight: '800' },
  summary: { marginTop: 14, color: TEXT_COLOR, fontSize: 13, fontWeight: '700' },
  hint: { marginTop: 6, color: MUTED_TEXT_COLOR, fontSize: 12, lineHeight: 18 },
  actions: { flexDirection: 'row', gap: 10, marginTop: 18 },
  footerButton: { flex: 1, alignItems: 'center', paddingVertical: 14, borderRadius: 14 },
  cancelButton: { backgroundColor: SOFT_BACKGROUND_COLOR },
  cancelButtonText: { color: TEXT_COLOR, fontSize: 15, fontWeight: '800' },
  nextButton: { backgroundColor: PRIMARY_COLOR },
  nextButtonText: { color: SURFACE_COLOR, fontSize: 15, fontWeight: '800' },
  pressed: { opacity: 0.7 },
  disabled: { opacity: 0.45 },
  retryButton: { alignSelf: 'flex-start', paddingVertical: 10 },
  linkText: { color: PRIMARY_COLOR, fontSize: 12, fontWeight: '800' },
  bulkButton: {
    marginTop: 14,
    alignItems: 'center',
    paddingVertical: 12,
    borderRadius: 12,
    backgroundColor: PRIMARY_COLOR,
  },
});
