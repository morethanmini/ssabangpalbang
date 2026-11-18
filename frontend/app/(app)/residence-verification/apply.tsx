import Ionicons from '@expo/vector-icons/Ionicons';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Image } from 'expo-image';
import * as ImagePicker from 'expo-image-picker';
import { StatusBar } from 'expo-status-bar';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { appAlert } from '@/components/AppDialog';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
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
  cancelIdentityVerification,
  completeIdentityVerification,
  getIdentityVerificationCapabilities,
  getMyResidenceVerification,
  putEvidenceFile,
  reserveEvidenceUpload,
  residenceVerificationQueryKeys,
  ResidenceVerificationApiError,
  resubmitResidenceApplication,
  startIdentityVerification,
  submitResidenceApplication,
} from '@/features/residenceVerification/api/residenceVerificationApi';
import {
  discardEvidenceFile,
  type EvidenceDraft,
  EvidenceImageError,
  prepareEvidence,
  renderEvidenceForUpload,
} from '@/features/residenceVerification/evidenceImage';
import { imageBoxToView } from '@/features/report/photoRedaction';
import { EvidenceMaskEditor } from '@/features/residenceVerification/EvidenceMaskEditor';
import {
  IDENTITY_SDK_ATTACHED,
  launchIdentityVerification,
} from '@/features/residenceVerification/identityVerificationLauncher';
import {
  availableActions,
  EVIDENCE_GUIDES,
  evidenceGuide,
  formatRemaining,
  type IdentityStepState,
  identityStepFromStatus,
  isIdentityUsable,
  MAX_EVIDENCE_FILES,
  residenceErrorMessage,
  supplementReasonLabel,
  type ResidenceDocumentType,
} from '@/features/residenceVerification/residenceVerification';
import { AuthSessionChangedError, AuthSessionExpiredError } from '@/lib/authenticatedFetch';

function firstParam(value: string | string[] | undefined): string | undefined {
  return Array.isArray(value) ? value[0] : value;
}

function errorCode(error: unknown): string | undefined {
  if (error instanceof ResidenceVerificationApiError) return error.code;
  if (error instanceof EvidenceImageError) return error.code;
  return undefined;
}

const THUMB_SIZE = 72;

/** 개발 빌드에서만: 본인확인 SDK가 없을 때 증빙 화면을 확인하려고 쓰는 가짜 상태. 제출은 막는다. */
const DEV_PREVIEW_REQUEST_ID = 'dev-preview';

/**
 * 거주 인증 신청·보완 재제출(FE-038). 순서: 거주 인증 동의 → 본인확인(서버 확정, 10분) →
 * 증빙 종류·사진 고르기 → 가리기 → 제출. 보완 재제출은 사유가 본인확인 재요청일 때만 본인확인을 다시 한다.
 * 어느 단계에서 그만두거나 실패해도 일반 리뷰 작성은 그대로 쓸 수 있다.
 */
export default function ResidenceVerificationApplyScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const queryClient = useQueryClient();
  const params = useLocalSearchParams<{
    mode?: string | string[];
    apartmentId?: string | string[];
    apartmentName?: string | string[];
  }>();
  const mode = firstParam(params.mode) === 'resubmit' ? 'resubmit' : 'new';
  const apartmentIdParam = Number(firstParam(params.apartmentId));
  const apartmentId =
    Number.isSafeInteger(apartmentIdParam) && apartmentIdParam > 0 ? apartmentIdParam : null;
  const apartmentName = firstParam(params.apartmentName) ?? null;

  const mineQuery = useQuery({
    queryKey: residenceVerificationQueryKeys.mine,
    queryFn: getMyResidenceVerification,
  });
  const capabilitiesQuery = useQuery({
    queryKey: residenceVerificationQueryKeys.capabilities,
    queryFn: getIdentityVerificationCapabilities,
  });
  // 서버가 거주 인증을 켜기 전에는 본인확인을 시작하지 않는다(요청해도 404·503).
  const serviceAvailable = capabilitiesQuery.data?.residencyVerificationEnabled === true;
  const latest = mineQuery.data?.latest ?? null;
  const actions = mineQuery.data ? availableActions(mineQuery.data) : null;
  const resubmitting = mode === 'resubmit';
  const needsIdentity = !resubmitting || actions?.resubmitNeedsIdentity === true;

  const [consented, setConsented] = useState(false);
  const [identity, setIdentity] = useState<IdentityStepState>({ kind: 'idle' });
  const [identityBusy, setIdentityBusy] = useState(false);
  const [documentType, setDocumentType] = useState<ResidenceDocumentType>('MAIL');
  const [drafts, setDrafts] = useState<EvidenceDraft[]>([]);
  const [editingKey, setEditingKey] = useState<string | null>(null);
  const [replacingKey, setReplacingKey] = useState<string | null>(null);
  const [checkedMasking, setCheckedMasking] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [progress, setProgress] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [now, setNow] = useState(() => Date.now());

  // 화면을 떠나면 캐시에 남은 증빙 사본을 지운다.
  const draftsRef = useRef<EvidenceDraft[]>([]);
  useEffect(() => {
    draftsRef.current = drafts;
  }, [drafts]);
  useEffect(
    () => () => {
      for (const draft of draftsRef.current) discardEvidenceFile(draft.uri);
    },
    [],
  );

  // 본인확인 남은 시간 표시.
  useEffect(() => {
    if (identity.kind !== 'verified') return;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [identity.kind]);

  const effectiveType: ResidenceDocumentType =
    resubmitting && latest?.documentType === 'BILL_CAPTURE'
      ? 'BILL_CAPTURE'
      : resubmitting
        ? 'MAIL'
        : documentType;
  const guide = evidenceGuide(effectiveType);
  const targetName = resubmitting ? (latest?.apartmentName ?? '신청한 단지') : apartmentName;
  const identityReady =
    !needsIdentity || (identity.kind === 'verified' && isIdentityUsable(identity.expiresAt, now));
  const isDevPreview =
    identity.kind === 'verified' && identity.requestId === DEV_PREVIEW_REQUEST_ID;
  const editingDraft = drafts.find((draft) => draft.key === editingKey) ?? null;

  const goBack = () => {
    if (submitting) return;
    if (router.canGoBack()) router.back();
    else router.replace('/(app)/residence-verification');
  };

  const showError = (caught: unknown) => {
    if (caught instanceof AuthSessionExpiredError || caught instanceof AuthSessionChangedError) {
      return;
    }
    setError(residenceErrorMessage(errorCode(caught)));
  };

  const runIdentity = async () => {
    setError(null);
    setIdentityBusy(true);
    let requestId: string | null = null;
    try {
      const start = await startIdentityVerification();
      requestId = start.requestId;
      if (start.mode !== 'LIVE') {
        // TEST 결과는 서버가 신청에 쓰지 않는다. 화면에서도 테스트임을 숨기지 않는다.
        setError('지금은 테스트 본인확인 환경이라 실제 신청에는 쓸 수 없어요.');
      }
      const launched = await launchIdentityVerification(start);
      if (launched !== 'finished') {
        await cancelIdentityVerification(start.requestId).catch(() => undefined);
        setIdentity({
          kind: 'failed',
          message:
            launched === 'canceled'
              ? '본인확인을 취소했어요. 원하면 다시 시작할 수 있어요.'
              : '본인확인 화면이 아직 연결되지 않았어요. 준비되면 바로 열릴 거예요.',
        });
        return;
      }
      // SDK 결과는 참고만 하고 서버가 다시 조회해 확정한다.
      const status = await completeIdentityVerification(start.requestId);
      setIdentity(identityStepFromStatus(status));
    } catch (caught) {
      if (requestId !== null && errorCode(caught) !== 'NETWORK_ERROR') {
        await cancelIdentityVerification(requestId).catch(() => undefined);
      }
      if (caught instanceof AuthSessionExpiredError || caught instanceof AuthSessionChangedError) {
        return;
      }
      setIdentity({ kind: 'failed', message: residenceErrorMessage(errorCode(caught)) });
    } finally {
      setIdentityBusy(false);
    }
  };

  const pickAsset = async (source: 'library' | 'camera') => {
    if (source === 'camera') {
      const permission = await ImagePicker.requestCameraPermissionsAsync();
      if (!permission.granted) {
        appAlert('카메라 권한 필요', '우편물을 찍으려면 카메라 권한을 허용해 주세요.');
        return null;
      }
    }
    const result =
      source === 'camera'
        ? await ImagePicker.launchCameraAsync({ mediaTypes: ['images'], quality: 1 })
        : await ImagePicker.launchImageLibraryAsync({ mediaTypes: ['images'], quality: 1 });
    if (result.canceled) return null;
    return result.assets[0] ?? null;
  };

  const addOrReplace = async (source: 'library' | 'camera', replaceKey: string | null) => {
    setError(null);
    try {
      const asset = await pickAsset(source);
      if (!asset) return;
      const draft = await prepareEvidence(asset);
      setCheckedMasking(false);
      setDrafts((current) => {
        if (replaceKey === null) return [...current, draft].slice(0, MAX_EVIDENCE_FILES);
        return current.map((item) => {
          if (item.key !== replaceKey) return item;
          discardEvidenceFile(item.uri);
          return draft;
        });
      });
      // 고르자마자 가릴 곳을 고르게 한다.
      setEditingKey(draft.key);
    } catch (caught) {
      showError(caught);
    } finally {
      setReplacingKey(null);
    }
  };

  const choosePhotoSource = (replaceKey: string | null) => {
    setReplacingKey(replaceKey);
    appAlert(replaceKey ? '사진 바꾸기' : '증빙 사진 추가', '어디에서 가져올까요?', [
      { text: '취소', style: 'cancel', onPress: () => setReplacingKey(null) },
      { text: '카메라로 찍기', onPress: () => void addOrReplace('camera', replaceKey) },
      { text: '앨범에서 고르기', onPress: () => void addOrReplace('library', replaceKey) },
    ]);
  };

  const removeDraft = (key: string) => {
    setDrafts((current) =>
      current.filter((item) => {
        if (item.key === key) discardEvidenceFile(item.uri);
        return item.key !== key;
      }),
    );
    setCheckedMasking(false);
  };

  const submit = async () => {
    if (submitting) return;
    setError(null);
    if (needsIdentity && !identityReady) {
      setError('본인확인 시간이 지났어요. 본인확인을 다시 해 주세요.');
      setIdentity({ kind: 'idle' });
      return;
    }
    if (isDevPreview) {
      // 개발 미리보기: 가린 사진을 실제로 만들어 보기만 하고(업로드·제출 안 함) 바로 지운다.
      setSubmitting(true);
      try {
        const sizes: number[] = [];
        for (const draft of drafts) {
          const file = await renderEvidenceForUpload(draft);
          sizes.push(Math.round(file.sizeBytes / 1024));
          if (file.uri !== draft.uri) discardEvidenceFile(file.uri);
        }
        setError(
          `개발 미리보기: 가린 사진 ${sizes.length}장을 만들었어요(${sizes.join(', ')}KB). 제출은 하지 않아요.`,
        );
      } catch (caught) {
        showError(caught);
      } finally {
        setSubmitting(false);
      }
      return;
    }
    setSubmitting(true);
    const rendered: string[] = [];
    try {
      const fileIds: number[] = [];
      for (const [index, draft] of drafts.entries()) {
        setProgress(`${index + 1}/${drafts.length}번째 사진 가리는 중`);
        const file = await renderEvidenceForUpload(draft);
        if (file.uri !== draft.uri) rendered.push(file.uri);
        setProgress(`${index + 1}/${drafts.length}번째 사진 올리는 중`);
        const grant = await reserveEvidenceUpload({
          contentType: file.contentType,
          sizeBytes: file.sizeBytes,
        });
        await putEvidenceFile(grant, file.uri, file.contentType);
        fileIds.push(grant.fileId);
      }
      setProgress('신청 내는 중');
      const identityId = identity.kind === 'verified' ? identity.requestId : undefined;
      if (resubmitting) {
        if (!latest) throw new ResidenceVerificationApiError('RESIDENCE_APPLICATION_NOT_FOUND', '');
        await resubmitResidenceApplication(latest.applicationId, {
          evidenceFileIds: fileIds,
          ...(needsIdentity && identityId ? { identityVerificationRequestId: identityId } : {}),
        });
      } else {
        if (apartmentId === null || !identityId) {
          throw new ResidenceVerificationApiError('INVALID_INPUT_VALUE', '');
        }
        await submitResidenceApplication({
          apartmentId,
          documentType: effectiveType,
          evidenceFileIds: fileIds,
          identityVerificationRequestId: identityId,
        });
      }
      await queryClient.invalidateQueries({ queryKey: residenceVerificationQueryKeys.mine });
      appAlert(
        resubmitting ? '보완 자료를 냈어요' : '거주 인증을 신청했어요',
        '심사가 끝나면 알림으로 알려 드려요. 그동안 리뷰는 그대로 쓸 수 있어요.',
      );
      router.replace('/(app)/residence-verification');
    } catch (caught) {
      const code = errorCode(caught);
      if (
        code === 'IDENTITY_VERIFICATION_STATE_CONFLICT' ||
        code === 'IDENTITY_VERIFICATION_NOT_FOUND'
      ) {
        setIdentity({ kind: 'idle' });
      }
      showError(caught);
    } finally {
      for (const uri of rendered) discardEvidenceFile(uri);
      setProgress(null);
      setSubmitting(false);
    }
  };

  if (mineQuery.isPending) {
    return (
      <View style={[styles.screen, styles.center]}>
        <ActivityIndicator color={PRIMARY_COLOR} />
      </View>
    );
  }

  const invalidTarget =
    (resubmitting && !actions?.canResubmit) ||
    (!resubmitting && (apartmentId === null || !actions?.canApply));

  const canSubmit =
    !submitting &&
    identityReady &&
    drafts.length > 0 &&
    checkedMasking &&
    (needsIdentity ? identity.kind === 'verified' : true);

  return (
    <View style={styles.screen}>
      <StatusBar style="dark" />
      <View style={[styles.header, { paddingTop: insets.top + 10 }]}>
        <Pressable
          accessibilityLabel="뒤로 가기"
          accessibilityRole="button"
          disabled={submitting}
          onPress={goBack}
          style={({ pressed }) => [styles.headerButton, pressed && styles.pressed]}
        >
          <Ionicons color={TEXT_COLOR} name="chevron-back" size={25} />
        </Pressable>
        <Text style={styles.headerTitle}>{resubmitting ? '보완 자료 내기' : '거주 인증 신청'}</Text>
        <View style={styles.headerButton} />
      </View>

      {invalidTarget ? (
        <View style={[styles.center, styles.flex]}>
          <Text style={styles.stateTitle}>
            {resubmitting
              ? '보완을 요청받은 신청이 없어요.'
              : apartmentId === null
                ? '인증할 단지를 찾을 수 없어요.'
                : '이미 진행 중인 신청이 있어요.'}
          </Text>
          <Pressable
            accessibilityRole="button"
            onPress={() => router.replace('/(app)/residence-verification')}
            style={({ pressed }) => [styles.secondaryButton, pressed && styles.pressed]}
          >
            <Text style={styles.secondaryText}>내 거주 인증 보기</Text>
          </Pressable>
        </View>
      ) : (
        <ScrollView
          contentContainerStyle={[
            styles.content,
            { paddingBottom: Math.max(insets.bottom, 20) + 24 },
          ]}
          keyboardShouldPersistTaps="handled"
        >
          {targetName ? <Text style={styles.eyebrow}>{targetName}</Text> : null}
          {resubmitting && latest ? (
            <View style={styles.supplementBox}>
              <Text style={styles.supplementTitle}>보완 요청 사유</Text>
              <Text style={styles.body}>{supplementReasonLabel(latest.reasonCode)}</Text>
              {latest.reasonMessage ? (
                <Text style={styles.caption}>심사자 메모: {latest.reasonMessage}</Text>
              ) : null}
            </View>
          ) : null}

          {needsIdentity ? (
            <View style={styles.step}>
              <Text style={styles.stepTitle}>1. 본인확인</Text>
              <Text style={styles.body}>
                증빙의 이름이 본인인지 확인하려고 휴대폰 본인확인을 해요. 확인한 이름은 심사자만
                보고, 심사가 끝나고 30일 뒤에 지워져요. 다른 앱의 아이디·비밀번호는 묻지 않아요.
              </Text>
              <Pressable
                accessibilityRole="checkbox"
                accessibilityState={{ checked: consented, disabled: identity.kind === 'verified' }}
                disabled={identity.kind === 'verified'}
                onPress={() => setConsented((value) => !value)}
                style={styles.checkRow}
              >
                <Ionicons
                  color={consented ? PRIMARY_COLOR : MUTED_TEXT_COLOR}
                  name={consented ? 'checkbox' : 'square-outline'}
                  size={22}
                />
                <Text style={styles.checkText}>
                  거주 인증을 위한 본인확인 정보(이름) 수집·이용에 동의해요.
                </Text>
              </Pressable>

              {identity.kind === 'verified' ? (
                <View style={styles.okRow}>
                  <Ionicons color={PRIMARY_COLOR} name="checkmark-circle" size={20} />
                  <Text style={styles.okText}>
                    {isDevPreview ? '개발 미리보기(본인확인 생략)' : '본인확인 완료'} · 남은 시간{' '}
                    {formatRemaining(identity.expiresAt, now)}
                  </Text>
                </View>
              ) : (
                <>
                  {identity.kind === 'failed' ? (
                    <Text style={styles.errorText}>{identity.message}</Text>
                  ) : null}
                  {!serviceAvailable && !capabilitiesQuery.isPending ? (
                    <Text style={styles.caption}>
                      거주 인증은 아직 준비 중이라 본인확인을 시작할 수 없어요. 일반 리뷰는 그대로
                      남길 수 있어요.
                    </Text>
                  ) : null}
                  <Pressable
                    accessibilityRole="button"
                    accessibilityState={{
                      disabled: !consented || identityBusy || !serviceAvailable,
                    }}
                    disabled={!consented || identityBusy || !serviceAvailable}
                    onPress={() => void runIdentity()}
                    style={({ pressed }) => [
                      styles.primaryButton,
                      (!consented || identityBusy || !serviceAvailable) && styles.disabled,
                      pressed && styles.pressed,
                    ]}
                  >
                    {identityBusy ? (
                      <ActivityIndicator color={SURFACE_COLOR} />
                    ) : (
                      <Text style={styles.primaryText}>
                        {identity.kind === 'failed' ? '본인확인 다시 하기' : '본인확인 하기'}
                      </Text>
                    )}
                  </Pressable>
                  {__DEV__ && !IDENTITY_SDK_ATTACHED ? (
                    <Pressable
                      accessibilityRole="button"
                      onPress={() =>
                        setIdentity({
                          kind: 'verified',
                          requestId: DEV_PREVIEW_REQUEST_ID,
                          expiresAt: new Date(Date.now() + 10 * 60 * 1000).toISOString(),
                        })
                      }
                      style={styles.devButton}
                    >
                      <Text style={styles.devText}>개발용: 본인확인 건너뛰고 화면 보기</Text>
                    </Pressable>
                  ) : null}
                </>
              )}
            </View>
          ) : null}

          <View style={[styles.step, !identityReady && styles.stepLocked]}>
            <Text style={styles.stepTitle}>{needsIdentity ? '2. ' : '1. '}증빙 사진</Text>
            {!resubmitting ? (
              <View style={styles.typeRow}>
                {EVIDENCE_GUIDES.map((item) => {
                  const selected = documentType === item.type;
                  return (
                    <Pressable
                      key={item.type}
                      accessibilityRole="radio"
                      accessibilityState={{
                        checked: selected,
                        disabled: !identityReady || submitting,
                      }}
                      disabled={!identityReady || submitting}
                      onPress={() => {
                        setDocumentType(item.type);
                        setCheckedMasking(false);
                      }}
                      style={[styles.typeOption, selected && styles.typeOptionOn]}
                    >
                      <Text style={[styles.typeTitle, selected && styles.typeTitleOn]}>
                        {item.title}
                      </Text>
                      <Text style={styles.caption}>{item.description}</Text>
                    </Pressable>
                  );
                })}
              </View>
            ) : (
              <Text style={styles.body}>{guide.title}로 다시 내 주세요.</Text>
            )}

            <View style={styles.guideBox}>
              <Text style={styles.guideLabel}>보여야 해요</Text>
              <Text style={styles.guideItems}>{guide.keep.join(' · ')}</Text>
              <Text style={[styles.guideLabel, styles.guideLabelHide]}>가려 주세요</Text>
              <Text style={styles.guideItems}>{guide.hide.join(' · ')}</Text>
              <Text style={styles.caption}>
                가족 명의·이름이 없는 증빙, 3개월이 지난 증빙은 인정되지 않아요.
              </Text>
            </View>

            {drafts.map((draft, index) => (
              <View key={draft.key} style={styles.draftRow}>
                <Pressable
                  accessibilityLabel={`${index + 1}번째 증빙 가리기`}
                  disabled={submitting}
                  onPress={() => setEditingKey(draft.key)}
                  style={styles.thumbWrap}
                >
                  <Image contentFit="contain" source={{ uri: draft.uri }} style={styles.thumb} />
                  {draft.masks.map((box, maskIndex) => {
                    const view = imageBoxToView(box, {
                      frameWidth: THUMB_SIZE,
                      frameHeight: THUMB_SIZE,
                      naturalWidth: draft.width,
                      naturalHeight: draft.height,
                    });
                    return view ? (
                      <View
                        key={maskIndex}
                        pointerEvents="none"
                        style={[
                          styles.thumbMask,
                          { left: view.x, top: view.y, width: view.width, height: view.height },
                        ]}
                      />
                    ) : null;
                  })}
                </Pressable>
                <View style={styles.draftText}>
                  <Text style={styles.draftTitle}>{index + 1}번째 사진</Text>
                  <Text style={draft.masks.length > 0 ? styles.caption : styles.warnText}>
                    {draft.masks.length > 0
                      ? `${draft.masks.length}곳 가림`
                      : '가린 곳이 없어요. 가릴 정보가 없는지 확인해 주세요.'}
                  </Text>
                  <View style={styles.draftActions}>
                    <Pressable
                      accessibilityRole="button"
                      disabled={submitting}
                      onPress={() => setEditingKey(draft.key)}
                    >
                      <Text style={styles.linkText}>가리기</Text>
                    </Pressable>
                    <Pressable
                      accessibilityRole="button"
                      disabled={submitting || replacingKey !== null}
                      onPress={() => choosePhotoSource(draft.key)}
                    >
                      <Text style={styles.linkText}>바꾸기</Text>
                    </Pressable>
                    <Pressable
                      accessibilityRole="button"
                      disabled={submitting}
                      onPress={() => removeDraft(draft.key)}
                    >
                      <Text style={[styles.linkText, styles.linkDanger]}>빼기</Text>
                    </Pressable>
                  </View>
                </View>
              </View>
            ))}

            {drafts.length < MAX_EVIDENCE_FILES ? (
              <Pressable
                accessibilityRole="button"
                accessibilityState={{ disabled: !identityReady || submitting }}
                disabled={!identityReady || submitting}
                onPress={() => choosePhotoSource(null)}
                style={({ pressed }) => [
                  styles.addButton,
                  (!identityReady || submitting) && styles.disabled,
                  pressed && styles.pressed,
                ]}
              >
                <Ionicons color={DARK_GREEN_COLOR} name="add" size={20} />
                <Text style={styles.secondaryText}>
                  사진 추가 ({drafts.length}/{MAX_EVIDENCE_FILES})
                </Text>
              </Pressable>
            ) : null}

            {drafts.length > 0 ? (
              <Pressable
                accessibilityRole="checkbox"
                accessibilityState={{ checked: checkedMasking, disabled: submitting }}
                disabled={submitting}
                onPress={() => setCheckedMasking((value) => !value)}
                style={styles.checkRow}
              >
                <Ionicons
                  color={checkedMasking ? PRIMARY_COLOR : MUTED_TEXT_COLOR}
                  name={checkedMasking ? 'checkbox' : 'square-outline'}
                  size={22}
                />
                <Text style={styles.checkText}>
                  가릴 정보를 가렸고, 이름·단지 주소·발행일·기관은 알아볼 수 있어요.
                </Text>
              </Pressable>
            ) : null}
          </View>

          {error ? <Text style={styles.errorText}>{error}</Text> : null}

          <Pressable
            accessibilityRole="button"
            accessibilityState={{ disabled: !canSubmit, busy: submitting }}
            disabled={!canSubmit}
            onPress={() => void submit()}
            style={({ pressed }) => [
              styles.primaryButton,
              styles.submitButton,
              !canSubmit && styles.disabled,
              pressed && styles.pressed,
            ]}
          >
            {submitting ? (
              <View style={styles.progressRow}>
                <ActivityIndicator color={SURFACE_COLOR} />
                <Text style={styles.primaryText}>{progress ?? '보내는 중'}</Text>
              </View>
            ) : (
              <Text style={styles.primaryText}>{resubmitting ? '보완 자료 내기' : '신청하기'}</Text>
            )}
          </Pressable>
          <Text style={styles.caption}>
            낸 사진은 심사자만 보고, 앱에서 다시 열 수 없어요. 심사가 끝나고 30일 뒤에 지워져요.
          </Text>
        </ScrollView>
      )}

      <EvidenceMaskEditor
        documentType={effectiveType}
        draft={editingDraft}
        onCancel={() => setEditingKey(null)}
        onSave={(masks) => {
          setDrafts((current) =>
            current.map((item) => (item.key === editingKey ? { ...item, masks } : item)),
          );
          setCheckedMasking(false);
          setEditingKey(null);
        }}
      />
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: SCREEN_BACKGROUND_COLOR },
  flex: { flex: 1 },
  center: { alignItems: 'center', justifyContent: 'center', gap: 14, padding: 24 },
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
  pressed: { opacity: 0.7 },
  disabled: { opacity: 0.45 },
  stateTitle: { color: TEXT_COLOR, fontSize: 15, fontWeight: '800', textAlign: 'center' },
  content: { paddingHorizontal: 20, paddingTop: 4, gap: 14 },
  eyebrow: { color: PRIMARY_COLOR, fontSize: 13, fontWeight: '900' },
  body: { color: TEXT_COLOR, fontSize: 14, fontWeight: '600', lineHeight: 21 },
  caption: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '600', lineHeight: 18 },
  warnText: { color: '#B7791F', fontSize: 12, fontWeight: '700', lineHeight: 18 },
  errorText: { color: ERROR_COLOR, fontSize: 13, fontWeight: '700', lineHeight: 19 },
  supplementBox: {
    padding: 14,
    borderRadius: 16,
    backgroundColor: '#FFF6E0',
    gap: 4,
  },
  supplementTitle: { color: '#B7791F', fontSize: 13, fontWeight: '900' },
  step: {
    padding: 18,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 20,
    backgroundColor: SURFACE_COLOR,
    gap: 12,
  },
  stepLocked: { opacity: 0.55 },
  stepTitle: { color: TEXT_COLOR, fontSize: 16, fontWeight: '900' },
  checkRow: { flexDirection: 'row', alignItems: 'flex-start', gap: 8 },
  checkText: { flex: 1, color: TEXT_COLOR, fontSize: 13, fontWeight: '700', lineHeight: 20 },
  okRow: { flexDirection: 'row', alignItems: 'center', gap: 6 },
  okText: { color: PRIMARY_COLOR, fontSize: 14, fontWeight: '800' },
  primaryButton: {
    minHeight: 48,
    paddingHorizontal: 18,
    borderRadius: 24,
    backgroundColor: PRIMARY_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  primaryText: { color: SURFACE_COLOR, fontSize: 15, fontWeight: '900' },
  submitButton: { minHeight: 54 },
  progressRow: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  secondaryButton: {
    minHeight: 44,
    paddingHorizontal: 18,
    borderRadius: 22,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    backgroundColor: SURFACE_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  secondaryText: { color: DARK_GREEN_COLOR, fontSize: 14, fontWeight: '800' },
  devButton: { alignSelf: 'center', paddingVertical: 4 },
  devText: {
    color: MUTED_TEXT_COLOR,
    fontSize: 12,
    fontWeight: '700',
    textDecorationLine: 'underline',
  },
  typeRow: { gap: 8 },
  typeOption: {
    padding: 14,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 16,
    gap: 2,
  },
  typeOptionOn: { borderColor: PRIMARY_COLOR, backgroundColor: SOFT_GREEN_COLOR },
  typeTitle: { color: TEXT_COLOR, fontSize: 14, fontWeight: '800' },
  typeTitleOn: { color: PRIMARY_COLOR },
  guideBox: { padding: 14, borderRadius: 16, backgroundColor: SOFT_BACKGROUND_COLOR, gap: 4 },
  guideLabel: { color: PRIMARY_COLOR, fontSize: 12, fontWeight: '900' },
  guideLabelHide: { marginTop: 6, color: ERROR_COLOR },
  guideItems: { color: TEXT_COLOR, fontSize: 13, fontWeight: '700', lineHeight: 19 },
  draftRow: { flexDirection: 'row', gap: 12, alignItems: 'center' },
  thumbWrap: { borderRadius: 12, overflow: 'hidden' },
  thumb: { width: THUMB_SIZE, height: THUMB_SIZE, backgroundColor: SOFT_BACKGROUND_COLOR },
  thumbMask: { position: 'absolute', backgroundColor: '#000' },
  draftText: { flex: 1, gap: 2 },
  draftTitle: { color: TEXT_COLOR, fontSize: 14, fontWeight: '800' },
  draftActions: { flexDirection: 'row', gap: 16, marginTop: 4 },
  linkText: { color: PRIMARY_COLOR, fontSize: 13, fontWeight: '800' },
  linkDanger: { color: ERROR_COLOR },
  addButton: {
    minHeight: 46,
    borderRadius: 16,
    borderWidth: 1,
    borderStyle: 'dashed',
    borderColor: BORDER_COLOR,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
  },
});
