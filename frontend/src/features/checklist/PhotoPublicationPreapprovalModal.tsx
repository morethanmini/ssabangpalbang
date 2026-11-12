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
  getPhotoPreapproval,
  getPreapprovalPhotoReview,
  photoPreapprovalQueryKey,
  preapprovalPhotoReviewQueryKey,
  preapprovePhoto,
  releasePreapprovalPhoto,
  ReportPublicationFlowError,
  revokePhotoPreapproval,
} from '@/features/report/api/reportPublicationFlow';
import { PhotoPrivacyNotice } from '@/features/report/PhotoPrivacyNotice';
import { PhotoReleaseSheet } from '@/features/report/PhotoReleaseSheet';
import {
  bulkApprovablePhotos,
  canApprovePhoto,
  photoRefreshInterval,
  photoPreviewKey,
  photoStatusLabel,
  preapprovalSummary,
  publicationFlowErrorMessage,
  type PublicationMyPhoto,
} from '@/features/report/publicationFlow';
import { useLoadedPhotoPreviews } from '@/features/report/useLoadedPhotoPreviews';

type Action =
  | { kind: 'approve' | 'revoke'; photo: PublicationMyPhoto }
  | { kind: 'approveAll'; photos: PublicationMyPhoto[] };

/**
 * 임장을 끝내기 직전(리포트 생성 전)에 내 사진의 공개 여부를 미리 정한다.
 * 여기서 승인한 사진은 리포트가 만들어진 뒤 공개 화면에서 이미 승인된 상태로 보인다.
 * 공개 자체는 지금처럼 기록 작성자 전원 동의와 스터디장 공개가 따로 필요하다.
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
    mutationFn: async (action: Action) => {
      if (action.kind === 'approveAll') {
        // 서버는 사진마다 승인하므로 차례로 보낸다(한 장 실패하면 거기서 멈추고 알림).
        for (const photo of action.photos) {
          await preapprovePhoto(studyId, photo.fieldRecordId, photo.derivativeId as number);
        }
        return;
      }
      const { photo } = action;
      return action.kind === 'approve'
        ? preapprovePhoto(studyId, photo.fieldRecordId, photo.derivativeId as number)
        : revokePhotoPreapproval(studyId, photo.fieldRecordId);
    },
    onSettled: () => queryClient.invalidateQueries({ queryKey: photoPreapprovalQueryKey(studyId) }),
    onError: (error) =>
      appAlert(
        '사진 공개',
        error instanceof ReportPublicationFlowError
          ? error.message
          : publicationFlowErrorMessage(undefined),
      ),
  });

  const photos = query.data?.photos ?? [];
  const viewablePhotos = photos.filter((photo) => photo.previewUrl);
  const viewableUrls = viewablePhotos.map((photo) => photo.previewUrl as string);
  const busy = mutation.isPending;
  const bulkPhotos = bulkApprovablePhotos(photos, previews.isLoaded);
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
            <Text style={styles.title}>임장을 끝내기 전에{`\n`}사진 공개를 정해 주세요</Text>
            <Text style={styles.body}>
              임장을 끝내면 리포트가 만들어져요. 여기서 공개해도 된다고 한 사진만, 리포트를 다른
              회원에게 공개할 때 함께 보여요. 얼굴·차량 번호판을 가린 사본이 보여요.
            </Text>
            <PhotoPrivacyNotice style={styles.privacyNotice} />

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
                  새로운 사진 승인은 하지 않아요. 이전에 저장된 공개 선택은 유지되며, 리포트 생성 후
                  다시 확인할 수 있어요.
                </Text>
              </View>
            ) : (
              <ScrollView
                contentContainerStyle={styles.list}
                nestedScrollEnabled
                style={styles.listScroll}
              >
                {photos.map((photo) => {
                  const approvable = canApprovePhoto(photo, previews.isLoaded(photo));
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
                        {photo.adjustable && !photo.approved ? (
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
                        {!photo.approved && photo.derivativeStatus === 'READY' && !approvable ? (
                          <Text style={styles.rowStatus}>
                            사진을 불러와 확인한 뒤 승인할 수 있어요.
                          </Text>
                        ) : null}
                      </View>
                      {photo.approved ? (
                        <Pressable
                          accessibilityLabel={`${photo.category} 사진 공개 승인 취소`}
                          accessibilityRole="button"
                          disabled={busy}
                          onPress={() => mutation.mutate({ kind: 'revoke', photo })}
                          style={({ pressed }) => [
                            styles.secondaryButton,
                            pressed && styles.pressed,
                          ]}
                        >
                          <Text style={styles.secondaryButtonText}>승인 취소</Text>
                        </Pressable>
                      ) : photo.derivativeStatus === 'READY' ? (
                        <Pressable
                          accessibilityLabel={`${photo.category} 사진 공개 승인`}
                          accessibilityRole="button"
                          accessibilityState={{ disabled: busy || !approvable }}
                          disabled={busy || !approvable}
                          onPress={() => mutation.mutate({ kind: 'approve', photo })}
                          style={({ pressed }) => [
                            styles.primaryButton,
                            (busy || !approvable) && styles.disabled,
                            pressed && styles.pressed,
                          ]}
                        >
                          <Text style={styles.primaryButtonText}>공개 승인</Text>
                        </Pressable>
                      ) : null}
                    </View>
                  );
                })}
              </ScrollView>
            )}

            {bulkPhotos.length > 0 ? (
              <Pressable
                accessibilityLabel={`사진 ${bulkPhotos.length}장 한 번에 공개 승인`}
                accessibilityRole="button"
                disabled={busy}
                onPress={() => mutation.mutate({ kind: 'approveAll', photos: bulkPhotos })}
                style={({ pressed }) => [
                  styles.bulkButton,
                  busy && styles.disabled,
                  pressed && styles.pressed,
                ]}
              >
                <Text
                  style={styles.primaryButtonText}
                >{`보이는 사진 모두 승인 (${bulkPhotos.length}장)`}</Text>
              </Pressable>
            ) : null}
            {photos.length > 0 ? (
              <Text style={styles.summary}>{preapprovalSummary(photos)}</Text>
            ) : null}
            <Text style={styles.hint}>
              승인하지 않은 사진은 비공개로 유지해요. 기록 공개 동의와 스터디장 공개도 필요해요.
            </Text>
            <Text style={styles.hint}>
              사진 상태는 잠시 자동 갱신해요. 이후에는 사진 상태 다시 확인을 눌러 주세요. 리포트
              생성 뒤에도 승인할 수 있어요.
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
                    '새로운 사진 승인은 하지 않아요. 이전에 승인한 사진은 승인 상태가 유지돼요. 리포트 생성 후 공개 설정에서 확인해 주세요.',
                    [
                      { text: '취소', style: 'cancel' },
                      { text: '기존 선택으로 계속', onPress: onContinue },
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
                {query.isError
                  ? '기존 선택으로 계속'
                  : photos.some((photo) => photo.approved)
                    ? '선택 완료'
                    : '사진 비공개로 계속'}
              </Text>
            </Pressable>
          </View>
        </View>
      </View>
      {releaseTarget ? (
        <PhotoReleaseSheet
          category={releaseTarget.category}
          approving={busy}
          load={() => getPreapprovalPhotoReview(studyId, releaseTarget.fieldRecordId)}
          // 잘 가려졌다고 확인하면 보고 있던 사본을 그대로 승인하고 닫는다.
          onApprove={(derivativeId) =>
            mutation.mutate(
              { kind: 'approve', photo: { ...releaseTarget, derivativeId } },
              { onSuccess: () => setReleaseTarget(null) },
            )
          }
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
