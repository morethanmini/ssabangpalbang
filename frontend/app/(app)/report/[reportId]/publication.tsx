import Ionicons from '@expo/vector-icons/Ionicons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Image } from 'expo-image';
import { StatusBar } from 'expo-status-bar';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { ActivityIndicator, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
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
  approvePublicationPhoto,
  consentToPublication,
  getPublicationPreview,
  publicationPreviewQueryKey,
  publishReport,
  ReportPublicationFlowError,
  revokePublicationConsent,
  revokePublicationPhoto,
  withdrawReportPublication,
} from '@/features/report/api/reportPublicationFlow';
import {
  blockerMessage,
  bulkApprovablePhotos,
  canApprovePhoto,
  canReviewPhoto,
  consentWithPhotosMessage,
  photoPreviewKey,
  photoRefreshInterval,
  photoStatusLabel,
  photosNotReadyCount,
  publicationFlowErrorMessage,
  publicationStatusLine,
  publishPhotoWarning,
  type PublicationMyPhoto,
} from '@/features/report/publicationFlow';
import { PhotoPrivacyNotice } from '@/features/report/PhotoPrivacyNotice';
import { PublicationTextRiskCard } from '@/features/report/PublicationTextRiskCard';
import { useLoadedPhotoPreviews } from '@/features/report/useLoadedPhotoPreviews';
import { useStudyDetail } from '@/features/study/useStudyDetail';
import { reportDetailQueryKey } from '@/features/report/api/reportDetail';

type FlowAction =
  | { kind: 'consent'; photos: PublicationMyPhoto[] }
  | { kind: 'revokeConsent' }
  | { kind: 'approvePhoto'; photo: PublicationMyPhoto }
  | { kind: 'approveAllPhotos'; photos: PublicationMyPhoto[] }
  | { kind: 'revokePhoto'; photo: PublicationMyPhoto }
  | { kind: 'publish' }
  | { kind: 'withdraw' };

async function approveAll(reportId: number, photos: PublicationMyPhoto[]): Promise<void> {
  // 서버는 사진마다 승인하므로 차례로 보낸다(한 장 실패하면 거기서 멈추고 알림).
  for (const photo of photos) {
    await approvePublicationPhoto(reportId, photo.fieldRecordId, photo.derivativeId as number);
  }
}

function runAction(reportId: number, action: FlowAction): Promise<unknown> {
  switch (action.kind) {
    case 'approveAllPhotos':
      return approveAll(reportId, action.photos);
    case 'consent':
      // 내 기록 동의 뒤에 고른 내 사진 사본을 차례로 승인한다(작성자 본인 승인, 서버가 최신 READY인지 다시 확인).
      return consentToPublication(reportId).then(() => approveAll(reportId, action.photos));
    case 'revokeConsent':
      return revokePublicationConsent(reportId);
    case 'approvePhoto':
      return approvePublicationPhoto(
        reportId,
        action.photo.fieldRecordId,
        action.photo.derivativeId as number,
      );
    case 'revokePhoto':
      return revokePublicationPhoto(reportId, action.photo.fieldRecordId);
    case 'publish':
      return publishReport(reportId);
    case 'withdraw':
      return withdrawReportPublication(reportId);
  }
}

function firstParam(value: string | string[] | undefined): string | undefined {
  return Array.isArray(value) ? value[0] : value;
}

/**
 * 리포트 공개 설정(FE-004 공개 전 흐름). 리포트 상세에서 임장 참여자만 들어온다.
 * 기록 작성자는 내 기록 공개에 동의하고, 사진 작성자는 얼굴·번호판을 가린 사본을 승인한다.
 * 작성자 전원이 동의하면 스터디장이 공개하거나 내린다. 판정은 모두 서버가 한다.
 */
export default function ReportPublicationSettingsScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const queryClient = useQueryClient();
  const previews = useLoadedPhotoPreviews();
  const params = useLocalSearchParams<{
    reportId?: string | string[];
    studyId?: string | string[];
    apartmentId?: string | string[];
  }>();
  const reportId = Number(firstParam(params.reportId));
  const studyId = Number(firstParam(params.studyId));
  const apartmentId = Number(firstParam(params.apartmentId));
  const isValidReportId = Number.isSafeInteger(reportId) && reportId > 0;
  const studyQuery = useStudyDetail(Number.isSafeInteger(studyId) && studyId > 0 ? studyId : NaN);
  const isLeader = studyQuery.data?.isLeader === true;

  const previewQuery = useQuery({
    queryKey: publicationPreviewQueryKey(reportId),
    enabled: isValidReportId,
    queryFn: () => getPublicationPreview(reportId),
    refetchInterval: (query) =>
      photoRefreshInterval(
        query.state.data?.myPhotos ?? [],
        query.state.dataUpdateCount,
        query.state.status === 'error',
      ),
  });

  const mutation = useMutation({
    mutationFn: (action: FlowAction) => runAction(reportId, action),
    onSuccess: async (_result, action) => {
      await queryClient.invalidateQueries({ queryKey: publicationPreviewQueryKey(reportId) });
      // 공개·철회는 단지 리포트 목록의 publicationId 와 공개본 조회 결과를 바꾼다.
      await queryClient.invalidateQueries({ queryKey: ['report-publication'] });
      // 리포트 상세의 공개 사진(publication)도 공개·철회·동의 철회·사진 승인 철회에 따라 바뀐다.
      await queryClient.invalidateQueries({ queryKey: reportDetailQueryKey(reportId) });
      if (Number.isSafeInteger(apartmentId) && apartmentId > 0) {
        await queryClient.invalidateQueries({ queryKey: ['apartment', apartmentId, 'reports'] });
      }
      if (action.kind === 'publish')
        appAlert('공개했어요', '다른 회원이 단지 상세에서 볼 수 있어요.');
      if (action.kind === 'consent' && action.photos.length > 0)
        appAlert('동의했어요', `내 사진 ${action.photos.length}장도 공개 승인했어요.`);
      if (action.kind === 'withdraw')
        appAlert('공개를 내렸어요', '다른 회원에게 더 이상 보이지 않아요.');
    },
    onError: (error) => {
      appAlert(
        '처리하지 못했어요',
        error instanceof ReportPublicationFlowError
          ? error.message
          : publicationFlowErrorMessage(undefined),
      );
      void queryClient.invalidateQueries({ queryKey: publicationPreviewQueryKey(reportId) });
    },
  });

  const confirm = (title: string, message: string, action: FlowAction, confirmText: string) => {
    appAlert(title, message, [
      { text: '취소', style: 'cancel' },
      { text: confirmText, style: 'destructive', onPress: () => mutation.mutate(action) },
    ]);
  };

  const goBack = () => {
    if (router.canGoBack()) {
      router.back();
      return;
    }
    router.replace('/(app)/(tabs)/my');
  };

  const preview = previewQuery.data;
  const errorCode =
    previewQuery.error instanceof ReportPublicationFlowError ? previewQuery.error.code : undefined;
  const busy = mutation.isPending;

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
        <Text style={styles.headerTitle}>공개 설정</Text>
        <View style={styles.headerButton} />
      </View>

      {!isValidReportId ? (
        <View style={styles.state}>
          <Text style={styles.stateTitle}>리포트를 찾을 수 없어요</Text>
        </View>
      ) : previewQuery.isPending ? (
        <View style={styles.state}>
          <ActivityIndicator color={PRIMARY_COLOR} />
        </View>
      ) : previewQuery.isError || !preview ? (
        <View style={styles.state}>
          <Ionicons color={ERROR_COLOR} name="alert-circle-outline" size={30} />
          <Text style={styles.stateTitle}>{publicationFlowErrorMessage(errorCode)}</Text>
          {errorCode === 'REPORT_PUBLICATION_FORBIDDEN' ||
          errorCode === 'REPORT_NOT_FOUND' ? null : (
            <Pressable
              accessibilityRole="button"
              onPress={() => void previewQuery.refetch()}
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
          showsVerticalScrollIndicator={false}
        >
          <View style={styles.card}>
            <Text style={styles.cardTitle}>{publicationStatusLine(preview)}</Text>
            {preview.blockers.map((blocker) => (
              <View key={blocker} style={styles.blockerRow}>
                <Ionicons color={ERROR_COLOR} name="alert-circle-outline" size={16} />
                <Text style={styles.bodyText}>{blockerMessage(blocker, preview)}</Text>
              </View>
            ))}
            <Text style={styles.mutedText}>
              공개하면 로그인한 다른 회원이 단지 상세에서 분석문과 승인된 사진을 볼 수 있어요.
              참여자는 ‘참여자 N’으로만 보이고 원본 메모·녹음·사진은 공개되지 않아요.
            </Text>
            {preview.publicationId !== null ? (
              <Pressable
                accessibilityRole="button"
                onPress={() =>
                  router.push({
                    pathname: '/(app)/report-publication/[publicationId]',
                    params: { publicationId: String(preview.publicationId) },
                  })
                }
                style={({ pressed }) => [styles.secondaryButton, pressed && styles.pressed]}
              >
                <Text style={styles.secondaryButtonText}>공개된 리포트 보기</Text>
              </Pressable>
            ) : null}
          </View>

          <View style={styles.card}>
            <Text style={styles.cardTitle}>내 기록 공개 동의</Text>
            <Text style={styles.mutedText}>
              {`기록을 남긴 참여자 ${preview.consent.requiredCount}명 중 ${preview.consent.consentedCount}명 동의`}
            </Text>
            {preview.consent.requiredOfMe ? (
              preview.consent.consentedByMe ? (
                <>
                  <Text style={styles.bodyText}>내 기록 공개에 동의했어요.</Text>
                  <Pressable
                    accessibilityRole="button"
                    accessibilityState={{ disabled: busy }}
                    disabled={busy}
                    onPress={() =>
                      confirm(
                        '공개 동의를 철회할까요?',
                        preview.publicationId !== null
                          ? '지금 공개 중인 리포트가 바로 내려가요.'
                          : '모든 참여자가 동의하기 전까지 공개할 수 없어요.',
                        { kind: 'revokeConsent' },
                        '철회',
                      )
                    }
                    style={({ pressed }) => [styles.secondaryButton, pressed && styles.pressed]}
                  >
                    <Text style={styles.secondaryButtonText}>동의 철회</Text>
                  </Pressable>
                </>
              ) : (
                <Pressable
                  accessibilityRole="button"
                  accessibilityState={{ disabled: busy }}
                  disabled={busy}
                  onPress={() => {
                    // 아래 '보이는 사진 모두 승인'과 같은 기준: 사본을 실제로 불러온 승인 전 READY 사진만.
                    const photos = bulkApprovablePhotos(preview.myPhotos, previews.isLoaded);
                    if (photos.length === 0) {
                      mutation.mutate({ kind: 'consent', photos: [] });
                      return;
                    }
                    appAlert(
                      `내 사진 ${photos.length}장도 함께 공개할까요?`,
                      consentWithPhotosMessage(
                        photos.length,
                        photosNotReadyCount(preview.myPhotos),
                      ),
                      [
                        { text: '취소', style: 'cancel' },
                        {
                          text: '글만 동의',
                          onPress: () => mutation.mutate({ kind: 'consent', photos: [] }),
                        },
                        {
                          text: '사진도 함께 공개',
                          onPress: () => mutation.mutate({ kind: 'consent', photos }),
                        },
                      ],
                    );
                  }}
                  style={({ pressed }) => [styles.primaryButton, pressed && styles.pressed]}
                >
                  <Text style={styles.primaryButtonText}>
                    {preview.myPhotos.length > 0
                      ? '내 기록·사진 공개에 동의하기'
                      : '내 기록 공개에 동의하기'}
                  </Text>
                </Pressable>
              )
            ) : (
              <Text style={styles.bodyText}>이 임장에 남긴 기록이 없어 동의할 필요가 없어요.</Text>
            )}
          </View>

          {preview.myPhotos.length > 0 ? (
            <View style={styles.card}>
              <Text style={styles.cardTitle}>내 사진 공개 승인</Text>
              <Text style={styles.mutedText}>
                얼굴·차량 번호판을 가린 사본만 공개돼요. 승인한 사진만 공개 리포트에 들어가요.
              </Text>
              <PhotoPrivacyNotice />
              {(() => {
                const bulk = bulkApprovablePhotos(preview.myPhotos, previews.isLoaded);
                return bulk.length > 0 ? (
                  <Pressable
                    accessibilityLabel={`사진 ${bulk.length}장 한 번에 공개 승인`}
                    accessibilityRole="button"
                    accessibilityState={{ disabled: busy }}
                    disabled={busy}
                    onPress={() => mutation.mutate({ kind: 'approveAllPhotos', photos: bulk })}
                    style={({ pressed }) => [styles.smallPrimaryButton, pressed && styles.pressed]}
                  >
                    <Text
                      style={styles.primaryButtonText}
                    >{`보이는 사진 모두 승인 (${bulk.length}장)`}</Text>
                  </Pressable>
                ) : null;
              })()}
              {preview.myPhotos.map((photo) => (
                <View key={photo.fieldRecordId} style={styles.photoRow}>
                  {photo.previewUrl ? (
                    <Image
                      accessibilityLabel={`${photo.category} 사진 가린 사본`}
                      key={photoPreviewKey(photo)}
                      contentFit="cover"
                      source={{ uri: photo.previewUrl, cacheKey: photoPreviewKey(photo) }}
                      onLoad={() => previews.onLoad(photo)}
                      onError={() => previews.onError(photo)}
                      style={styles.photo}
                    />
                  ) : photo.originalUrl ? (
                    // 가린 사본이 아직 없으면 본인 원본을 보여 준다(공개되는 건 사본).
                    <Image
                      accessibilityLabel={`${photo.category} 사진 원본, 공개되지 않음`}
                      contentFit="cover"
                      source={{
                        uri: photo.originalUrl,
                        cacheKey: `original:${photo.fieldRecordId}`,
                      }}
                      style={styles.photo}
                    />
                  ) : (
                    <View style={[styles.photo, styles.photoMissing]}>
                      <Ionicons color={MUTED_TEXT_COLOR} name="image-outline" size={20} />
                    </View>
                  )}
                  <View style={styles.photoBody}>
                    <Text style={styles.bodyText}>{photo.category}</Text>
                    <Text style={styles.mutedText}>{photoStatusLabel(photo)}</Text>
                    {canReviewPhoto(photo) ? (
                      <Pressable
                        accessibilityLabel={`${photo.category} 사진 원본과 사본 비교, 더 가리기`}
                        accessibilityRole="button"
                        disabled={busy}
                        hitSlop={6}
                        onPress={() =>
                          router.push({
                            pathname: '/(app)/report/[reportId]/photo/[fieldRecordId]',
                            params: {
                              reportId: String(reportId),
                              fieldRecordId: String(photo.fieldRecordId),
                              category: photo.category,
                            },
                          })
                        }
                        style={({ pressed }) => pressed && styles.pressed}
                      >
                        <Text style={styles.linkText}>
                          {photo.derivativeStatus === 'REVIEW_REQUIRED'
                            ? '가린 결과 확인하기'
                            : '원본과 비교·더 가리기'}
                        </Text>
                      </Pressable>
                    ) : null}
                  </View>
                  {photo.approved ? (
                    <Pressable
                      accessibilityLabel={`${photo.category} 사진 승인 철회`}
                      accessibilityRole="button"
                      accessibilityState={{ disabled: busy }}
                      disabled={busy}
                      onPress={() =>
                        confirm(
                          '사진 공개 승인을 철회할까요?',
                          preview.publicationId !== null
                            ? '이 사진이 공개 리포트에 들어 있으면 공개가 바로 내려가요.'
                            : '이 사진은 공개 리포트에서 빠져요.',
                          { kind: 'revokePhoto', photo },
                          '철회',
                        )
                      }
                      style={({ pressed }) => [styles.smallButton, pressed && styles.pressed]}
                    >
                      <Text style={styles.secondaryButtonText}>철회</Text>
                    </Pressable>
                  ) : canApprovePhoto(photo, previews.isLoaded(photo)) ? (
                    <Pressable
                      accessibilityLabel={`${photo.category} 사진 공개 승인`}
                      accessibilityRole="button"
                      accessibilityState={{ disabled: busy }}
                      disabled={busy}
                      onPress={() => mutation.mutate({ kind: 'approvePhoto', photo })}
                      style={({ pressed }) => [
                        styles.smallPrimaryButton,
                        pressed && styles.pressed,
                      ]}
                    >
                      <Text style={styles.primaryButtonText}>승인</Text>
                    </Pressable>
                  ) : null}
                </View>
              ))}
            </View>
          ) : null}

          <PublicationTextRiskCard
            reportId={reportId}
            isLeader={isLeader}
            preview={preview}
            disabled={busy}
          />

          {isLeader ? (
            <View style={styles.card}>
              <Text style={styles.cardTitle}>스터디장 공개 관리</Text>
              {preview.publicationId !== null ? (
                <Pressable
                  accessibilityRole="button"
                  accessibilityState={{ disabled: busy }}
                  disabled={busy}
                  onPress={() =>
                    confirm(
                      '공개를 내릴까요?',
                      '다른 회원에게 더 이상 보이지 않아요. 다시 공개하면 새 버전으로 올라가요.',
                      { kind: 'withdraw' },
                      '내리기',
                    )
                  }
                  style={({ pressed }) => [styles.secondaryButton, pressed && styles.pressed]}
                >
                  <Text style={[styles.secondaryButtonText, styles.dangerText]}>공개 내리기</Text>
                </Pressable>
              ) : null}
              {preview.publicationId !== null ? (
                <Text style={styles.mutedText}>
                  공개한 뒤에 승인된 사진은 지금 공개본에 들어가지 않아요. 공개를 내리고 다시
                  공개하면 새 버전에 함께 올라가요.
                </Text>
              ) : (
                <>
                  <Text style={styles.mutedText}>
                    {`승인된 사진 ${preview.includedPhotoCount}장이 함께 공개돼요.`}
                  </Text>
                  <Pressable
                    accessibilityRole="button"
                    accessibilityState={{ disabled: busy || !preview.publishable }}
                    disabled={busy || !preview.publishable}
                    onPress={() => {
                      const warning = publishPhotoWarning(preview);
                      if (warning === null) {
                        mutation.mutate({ kind: 'publish' });
                        return;
                      }
                      appAlert('사진 일부가 빠져요', warning, [
                        { text: '취소', style: 'cancel' },
                        {
                          text: '그래도 공개',
                          onPress: () => mutation.mutate({ kind: 'publish' }),
                        },
                      ]);
                    }}
                    style={({ pressed }) => [
                      styles.primaryButton,
                      !preview.publishable && styles.disabledButton,
                      pressed && styles.pressed,
                    ]}
                  >
                    <Text style={styles.primaryButtonText}>다른 회원에게 공개하기</Text>
                  </Pressable>
                </>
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
  blockerRow: { flexDirection: 'row', gap: 6, alignItems: 'flex-start' },
  photoRow: { flexDirection: 'row', alignItems: 'center', gap: 12 },
  photo: { width: 64, height: 64, borderRadius: 12, backgroundColor: SOFT_GREEN_COLOR },
  photoMissing: { alignItems: 'center', justifyContent: 'center' },
  photoBody: { flex: 1, minWidth: 0, gap: 2 },
  linkText: { color: PRIMARY_COLOR, fontSize: 12, fontWeight: '800', paddingTop: 2 },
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
  dangerText: { color: ERROR_COLOR },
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
