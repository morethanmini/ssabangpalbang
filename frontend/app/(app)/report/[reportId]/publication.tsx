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
  consentToPublication,
  getPublicationPreview,
  publicationPreviewQueryKey,
  publishReport,
  setPublicationPhotosPublic,
  ReportPublicationFlowError,
  revokePublicationConsent,
  withdrawReportPublication,
} from '@/features/report/api/reportPublicationFlow';
import {
  blockerMessage,
  canReviewPhoto,
  photoPreviewKey,
  photoPublicationSummary,
  photoRefreshInterval,
  photoStatusLabel,
  publicationFlowErrorMessage,
  publicationStatusLine,
  publishPhotoWarning,
} from '@/features/report/publicationFlow';
import { PhotoPrivacyNotice } from '@/features/report/PhotoPrivacyNotice';
import { PhotosPublicSwitch } from '@/features/report/PhotosPublicSwitch';
import { PublicationTextRiskCard } from '@/features/report/PublicationTextRiskCard';
import { useLoadedPhotoPreviews } from '@/features/report/useLoadedPhotoPreviews';
import { useStudyDetail } from '@/features/study/useStudyDetail';
import { reportDetailQueryKey } from '@/features/report/api/reportDetail';

type FlowAction =
  | { kind: 'consent' }
  | { kind: 'revokeConsent' }
  | { kind: 'photosPublic'; value: boolean }
  | { kind: 'publish' }
  | { kind: 'withdraw' };

function runAction(reportId: number, action: FlowAction): Promise<unknown> {
  switch (action.kind) {
    case 'consent':
      return consentToPublication(reportId);
    case 'revokeConsent':
      return revokePublicationConsent(reportId);
    case 'photosPublic':
      return setPublicationPhotosPublic(reportId, action.value);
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
 * 기록 작성자는 내 기록 공개에 동의하고, 사진 공개는 스터디장이 예/아니오로 정한다(S15P31F104-289).
 * 작성자 전원이 동의하면 서버가 바로 공개한다(문장 확인이 필요하면 스터디장이 공개). 스터디장은 내릴 수 있다.
 * 공개하는 순간 가리기가 끝난 사진이 들어간다. 판정은 서버가 한다.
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

  const photosPublic = previewQuery.data?.photosPublic === true;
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
      // 마지막 작성자가 동의하면 서버가 그 자리에서 공개한다(S15P31F104-289).
      const publishedByConsent =
        action.kind === 'consent' &&
        queryClient.getQueryData<{ publicationId: number | null }>(
          publicationPreviewQueryKey(reportId),
        )?.publicationId != null;
      if (action.kind === 'publish' || publishedByConsent)
        appAlert('공개했어요', '다른 회원이 단지 상세에서 볼 수 있어요.');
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
              공개하면 로그인한 다른 회원이 단지 상세에서 분석문과 얼굴·번호판을 가린 사진(사진
              공개를 켠 경우)을 볼 수 있어요. 참여자는 ‘참여자 N’으로만 보이고 원본 메모·녹음·사진은
              공개되지 않아요.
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
                  onPress={() => mutation.mutate({ kind: 'consent' })}
                  style={({ pressed }) => [styles.primaryButton, pressed && styles.pressed]}
                >
                  <Text style={styles.primaryButtonText}>내 기록 공개에 동의하기</Text>
                </Pressable>
              )
            ) : (
              <Text style={styles.bodyText}>이 임장에 남긴 기록이 없어 동의할 필요가 없어요.</Text>
            )}
            {preview.consent.requiredOfMe &&
            !preview.consent.consentedByMe &&
            preview.publicationId === null ? (
              <Text style={styles.mutedText}>
                {photosPublic
                  ? '모든 참여자가 동의하면 리포트와 사진이 바로 공개돼요.'
                  : '모든 참여자가 동의하면 리포트가 바로 공개돼요.'}
              </Text>
            ) : null}
          </View>

          <View style={styles.card}>
            <Text style={styles.cardTitle}>사진 공개</Text>
            {isLeader ? (
              <>
                <PhotosPublicSwitch
                  disabled={busy}
                  onChange={(next) =>
                    next
                      ? mutation.mutate({ kind: 'photosPublic', value: true })
                      : confirm(
                          '사진 공개를 끌까요?',
                          preview.publicationId !== null
                            ? '공개 중인 리포트에 사진이 있으면 공개가 바로 내려가요.'
                            : '리포트를 공개해도 사진은 보이지 않아요.',
                          { kind: 'photosPublic', value: false },
                          '끄기',
                        )
                  }
                  value={photosPublic}
                />
                <Text style={styles.mutedText}>
                  {photoPublicationSummary(photosPublic, preview.myPhotos)}
                </Text>
                <PhotoPrivacyNotice />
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
                      // 가린 사본이 아직 없으면 본인 원본을 보여 준다(공개되는 건 사본, 다른 사람 사진은 원본 없음).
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
                          accessibilityLabel={`${photo.category} 가린 사진 확인, 더 가리기`}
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
                              : '가린 사진 확인·더 가리기'}
                          </Text>
                        </Pressable>
                      ) : null}
                    </View>
                  </View>
                ))}
              </>
            ) : (
              <Text style={styles.bodyText}>
                {`사진 공개는 스터디장이 정해요. 지금은 ${photosPublic ? '켜져' : '꺼져'} 있어요.`}
              </Text>
            )}
          </View>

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
                  공개한 뒤에 바뀐 사진은 지금 공개본에 들어가지 않아요. 공개를 내리고 다시 공개하면
                  그때의 사진으로 새 버전이 올라가요.
                </Text>
              ) : (
                <>
                  <Text style={styles.mutedText}>
                    {`사진 ${preview.includedPhotoCount}장이 함께 공개돼요.`}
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
