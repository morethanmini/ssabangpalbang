import { useMutation, useQueries, useQueryClient } from '@tanstack/react-query';
import {
  App as AntApp,
  Alert,
  AutoComplete,
  Flex,
  Form,
  Input,
  Modal,
  Radio,
  Typography,
} from 'antd';
import { useState } from 'react';
import { useNavigate } from 'react-router-dom';

import {
  apartmentKeys,
  convertToKapt,
  getApartment,
  type AdminApartmentDetail,
  type KaptDuplicateItem,
} from '@/api/apartments';
import {
  describeApiError,
  describeQueryError,
  getValidationError,
  hasErrorCode,
  isIngestRunningError,
} from '@/api/apiErrors';
import { BRAND } from '@/brand';
import { ApartmentSearchSelect } from '@/components/apartment/ApartmentSearchSelect';
import { ApartmentSourceTag } from '@/components/apartment/ApartmentSourceTag';
import { ImpactPreviewPanel } from '@/components/ImpactPreviewPanel';
import { useSingleFlight } from '@/hooks/useSingleFlight';

import { NOTE_MAX, validateKaptCode } from './apartmentForm';
import { KAPT_DECISION_ERROR_COPY, KAPT_DUPLICATE_COPY } from './copy';

interface ManualChoice {
  id: number;
  name: string;
  complexCode: string;
}

/**
 * 수동 단지 → K-apt 단지 전환 확인창.
 * - 보류 목록에서 진입: kaptCode 고정, 후보 수동 단지(상세를 불러 이름 표시) 또는 수동 단지 검색으로 고름
 * - MANUAL 상세에서 진입: 수동 단지 고정, 이 단지가 후보인 보류 kaptCode 를 고르거나 직접 입력
 * 확인 체크 뒤에만 실행하며, 실패하면 창을 유지하고 보류 목록을 다시 불러옵니다.
 */
export function KaptConvertModal({
  open,
  onClose,
  item,
  manual,
  pendingItems = [],
}: {
  open: boolean;
  onClose: () => void;
  item?: KaptDuplicateItem;
  manual?: AdminApartmentDetail;
  pendingItems?: KaptDuplicateItem[];
}) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();

  const candidateIds = item?.candidateApartmentIds ?? [];
  const [manualChoice, setManualChoice] = useState<ManualChoice | null>(
    manual ? { id: manual.id, name: manual.name, complexCode: manual.complexCode } : null,
  );
  const [kaptCode, setKaptCode] = useState(item?.kaptCode ?? pendingItems[0]?.kaptCode ?? '');
  const [kaptCodeServerError, setKaptCodeServerError] = useState<string | null>(null);
  const [note, setNote] = useState('');
  const [error, setError] = useState<string | null>(null);

  const candidates = useQueries({
    queries: candidateIds.map((id) => ({
      queryKey: apartmentKeys.detail(id),
      queryFn: () => getApartment(id),
      enabled: open && !manual,
    })),
  });

  const kaptCodeError = item ? null : validateKaptCode(kaptCode);
  const mutation = useMutation({
    mutationFn: (input: { manualId: number; kaptCode: string; note?: string }) =>
      convertToKapt(input.manualId, { kaptCode: input.kaptCode, note: input.note }),
  });

  const confirm = () =>
    singleFlight(async () => {
      if (mutation.isPending || !manualChoice || kaptCodeError) return;
      setError(null);
      setKaptCodeServerError(null);
      try {
        const result = await mutation.mutateAsync({
          manualId: manualChoice.id,
          kaptCode: kaptCode.trim(),
          note: note.trim() || undefined,
        });
        queryClient.setQueryData(apartmentKeys.detail(result.id), result);
        await queryClient.invalidateQueries({ queryKey: apartmentKeys.all });
        message.success('K-apt 단지로 전환했어요');
        onClose();
        navigate(`/apartments/${result.id}`, { state: { notice: 'converted' } });
      } catch (caught) {
        const validation = getValidationError(caught);
        if (validation?.field === 'kaptCode') setKaptCodeServerError(validation.reason);
        setError(describeApiError(caught, KAPT_DECISION_ERROR_COPY));
        if (
          hasErrorCode(caught, 'APARTMENT_KAPT_DUPLICATE_NOT_FOUND') ||
          hasErrorCode(caught, 'APARTMENT_KAPT_CODE_CONFLICT') ||
          hasErrorCode(caught, 'APARTMENT_SOURCE_READ_ONLY') ||
          isIngestRunningError(caught)
        ) {
          void queryClient.invalidateQueries({ queryKey: apartmentKeys.kaptDuplicates() });
        }
        if (
          hasErrorCode(caught, 'APARTMENT_SOURCE_READ_ONLY') ||
          hasErrorCode(caught, 'APARTMENT_NOT_FOUND')
        ) {
          void queryClient.invalidateQueries({ queryKey: apartmentKeys.detail(manualChoice.id) });
        }
      }
    });

  return (
    <Modal
      open={open}
      title="수동 단지를 K-apt 단지로 전환"
      onCancel={() => {
        if (!mutation.isPending) onClose();
      }}
      footer={null}
      width={720}
      destroyOnHidden
      mask={{ closable: !mutation.isPending }}
    >
      <Flex vertical gap={16}>
        <Typography.Text style={{ color: BRAND.label }}>
          {KAPT_DUPLICATE_COPY.description}
        </Typography.Text>

        <Form layout="vertical" component={false}>
          {item ? (
            <Form.Item label="전환할 수동 단지" required>
              <Flex vertical gap={8}>
                {candidateIds.length > 0 && (
                  <Radio.Group
                    value={manualChoice?.id}
                    onChange={(event) => {
                      const index = candidateIds.indexOf(event.target.value as number);
                      const data = candidates[index]?.data;
                      setManualChoice(
                        data
                          ? { id: data.id, name: data.name, complexCode: data.complexCode }
                          : {
                              id: candidateIds[index],
                              name: `#${candidateIds[index]}`,
                              complexCode: 'MANUAL-…',
                            },
                      );
                    }}
                  >
                    <Flex vertical gap={6}>
                      {candidateIds.map((id, index) => {
                        const candidate = candidates[index];
                        return (
                          <Radio
                            key={id}
                            value={id}
                            disabled={candidate?.data ? candidate.data.source !== 'MANUAL' : false}
                          >
                            <Flex align="center" gap={8}>
                              #{id}
                              {candidate?.isLoading && (
                                <Typography.Text style={{ color: BRAND.muted }}>
                                  불러오는 중…
                                </Typography.Text>
                              )}
                              {candidate?.isError && (
                                <Typography.Text style={{ color: BRAND.error }}>
                                  {describeQueryError(candidate.error, {
                                    APARTMENT_NOT_FOUND: '찾을 수 없는 단지(병합·이관됐을 수 있음)',
                                  })}
                                </Typography.Text>
                              )}
                              {candidate?.data && (
                                <>
                                  {candidate.data.name} · {candidate.data.complexCode}
                                  <ApartmentSourceTag source={candidate.data.source} />
                                </>
                              )}
                            </Flex>
                          </Radio>
                        );
                      })}
                    </Flex>
                  </Radio.Group>
                )}
                <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
                  후보가 아닌 수동 단지는 아래에서 검색해 고를 수 있어요.
                </Typography.Text>
                <ApartmentSearchSelect
                  source="MANUAL"
                  value={
                    manualChoice && !candidateIds.includes(manualChoice.id) ? manualChoice.id : null
                  }
                  placeholder="수동 등록 단지 검색"
                  onChange={(id, found) =>
                    setManualChoice(
                      id && found ? { id, name: found.name, complexCode: found.complexCode } : null,
                    )
                  }
                />
              </Flex>
            </Form.Item>
          ) : (
            <Form.Item
              label="보류된 K-apt 단지코드"
              required
              validateStatus={
                kaptCode && (kaptCodeError || kaptCodeServerError) ? 'error' : undefined
              }
              help={kaptCode ? (kaptCodeError ?? kaptCodeServerError ?? undefined) : undefined}
              extra="이 단지가 후보인 보류 항목에서 고르거나 직접 입력해요. 보류 항목이 아니면 서버가 거절해요."
            >
              <AutoComplete
                value={kaptCode}
                onChange={(value: string) => {
                  setKaptCode(value);
                  setKaptCodeServerError(null);
                }}
                options={pendingItems.map((pending) => ({
                  value: pending.kaptCode,
                  label: `${pending.kaptCode} · ${pending.kaptName ?? '이름 없음'} · ${pending.address ?? '주소 없음'}`,
                }))}
                placeholder="예: A10027999"
                maxLength={60}
              />
            </Form.Item>
          )}
          <Form.Item label="메모(선택)">
            <Input.TextArea
              value={note}
              onChange={(event) => setNote(event.target.value)}
              maxLength={NOTE_MAX}
              showCount
              rows={2}
            />
          </Form.Item>
        </Form>

        {error && <Alert type="error" showIcon title={error} />}

        <ImpactPreviewPanel
          title="변경 내용 확인"
          acknowledgeLabel="되돌릴 수 없는 작업임을 확인했어요"
          confirmLabel="K-apt로 전환"
          onConfirm={() => void confirm()}
          confirming={mutation.isPending}
          disabled={!manualChoice || Boolean(kaptCodeError)}
          disabledReason={
            !manualChoice ? '전환할 수동 단지를 골라 주세요.' : (kaptCodeError ?? undefined)
          }
        >
          <Flex vertical gap={6}>
            <Typography.Text>
              아파트 <b>#{manualChoice?.id ?? '?'}</b> {manualChoice?.name ?? ''}
            </Typography.Text>
            <Typography.Text>
              단지코드 <b>{manualChoice?.complexCode ?? 'MANUAL-…'}</b> →{' '}
              <b>{kaptCode.trim() || '?'}</b>
            </Typography.Text>
            <Typography.Text>
              출처 <b>수동 등록</b> → <b>K-apt</b>
            </Typography.Text>
            <Typography.Text style={{ color: BRAND.label }}>
              {KAPT_DUPLICATE_COPY.convertResult}
            </Typography.Text>
          </Flex>
        </ImpactPreviewPanel>
      </Flex>
    </Modal>
  );
}
