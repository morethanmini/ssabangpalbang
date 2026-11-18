import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Alert, Button, Descriptions, Flex, Input, Modal, Result, Typography } from 'antd';
import { useState } from 'react';
import { Link } from 'react-router-dom';

import {
  apartmentKeys,
  confirmKaptDistinct,
  type KaptDuplicateItem,
  type KaptLinkDecision,
} from '@/api/apartments';
import { describeApiError, hasErrorCode, isIngestRunningError } from '@/api/apiErrors';
import { BRAND } from '@/brand';
import { ImpactPreviewPanel } from '@/components/ImpactPreviewPanel';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { EMPTY_LABEL, formatAdminId, formatDateTime } from '@/utils/format';

import { KAPT_DECISION_ERROR_COPY, KAPT_DUPLICATE_COPY } from './copy';
import { NOTE_MAX } from './apartmentForm';

/** 보류 K-apt 단지를 수동 단지와 별개 단지로 확정. 결과(DISTINCT·결정자·시각)를 창 안에서 보여 줍니다. */
export function KaptDistinctModal({
  open,
  item,
  onClose,
}: {
  open: boolean;
  item: KaptDuplicateItem;
  onClose: () => void;
}) {
  const queryClient = useQueryClient();
  const singleFlight = useSingleFlight();
  const [note, setNote] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<KaptLinkDecision | null>(null);

  const mutation = useMutation({
    mutationFn: (input: { kaptCode: string; note?: string }) =>
      confirmKaptDistinct(input.kaptCode, { note: input.note }),
  });

  const confirm = () =>
    singleFlight(async () => {
      if (mutation.isPending || result) return;
      setError(null);
      try {
        const decision = await mutation.mutateAsync({
          kaptCode: item.kaptCode,
          note: note.trim() || undefined,
        });
        setResult(decision);
        void queryClient.invalidateQueries({ queryKey: apartmentKeys.kaptDuplicates() });
        item.candidateApartmentIds.forEach(
          (id) => void queryClient.invalidateQueries({ queryKey: apartmentKeys.detail(id) }),
        );
      } catch (caught) {
        setError(describeApiError(caught, KAPT_DECISION_ERROR_COPY));
        if (
          hasErrorCode(caught, 'APARTMENT_KAPT_DUPLICATE_NOT_FOUND') ||
          hasErrorCode(caught, 'APARTMENT_KAPT_CODE_CONFLICT') ||
          isIngestRunningError(caught)
        ) {
          void queryClient.invalidateQueries({ queryKey: apartmentKeys.kaptDuplicates() });
        }
      }
    });

  return (
    <Modal
      open={open}
      title="별개 단지로 확정"
      onCancel={() => {
        if (!mutation.isPending) onClose();
      }}
      footer={
        result ? (
          <Button type="primary" onClick={onClose}>
            닫기
          </Button>
        ) : null
      }
      width={640}
      destroyOnHidden
      mask={{ closable: !mutation.isPending }}
    >
      {result ? (
        <Result
          status="success"
          title="별개 단지로 확정했어요"
          subTitle={KAPT_DUPLICATE_COPY.distinctResult}
          extra={
            <Descriptions
              bordered
              size="small"
              column={1}
              items={[
                { key: 'code', label: 'K-apt 단지코드', children: result.kaptCode },
                { key: 'decision', label: '결정', children: `별개 단지 확정 (${result.decision})` },
                { key: 'by', label: '결정자', children: formatAdminId(result.decidedBy) },
                { key: 'at', label: '결정 시각', children: formatDateTime(result.decidedAt) },
                { key: 'note', label: '메모', children: result.note ?? EMPTY_LABEL },
              ]}
            />
          }
        />
      ) : (
        <Flex vertical gap={16}>
          <Input.TextArea
            value={note}
            onChange={(event) => setNote(event.target.value)}
            maxLength={NOTE_MAX}
            showCount
            rows={2}
            placeholder="메모(선택) — 예: 현장 확인 결과 다른 단지"
          />
          {error && <Alert type="error" showIcon title={error} />}
          <ImpactPreviewPanel
            title="변경 내용 확인"
            acknowledgeLabel="되돌릴 수 없는 작업임을 확인했어요"
            confirmLabel="별개 단지로 확정"
            onConfirm={() => void confirm()}
            confirming={mutation.isPending}
          >
            <Flex vertical gap={6}>
              <Typography.Text>
                K-apt 단지코드 <b>{item.kaptCode}</b> {item.kaptName ?? ''}
              </Typography.Text>
              <Typography.Text>
                후보 수동 단지{' '}
                {item.candidateApartmentIds.length === 0
                  ? EMPTY_LABEL
                  : item.candidateApartmentIds.map((id, index) => (
                      <span key={id}>
                        {index > 0 && ', '}
                        <Link to={`/apartments/${id}`} target="_blank" rel="noreferrer">
                          #{id}
                        </Link>
                      </span>
                    ))}
              </Typography.Text>
              <Typography.Text style={{ color: BRAND.label }}>
                {KAPT_DUPLICATE_COPY.distinctResult}
              </Typography.Text>
            </Flex>
          </ImpactPreviewPanel>
        </Flex>
      )}
    </Modal>
  );
}
