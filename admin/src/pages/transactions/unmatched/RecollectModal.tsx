import { useMutation } from '@tanstack/react-query';
import { Alert, Button, Flex, Form, Input, Modal, Result, Select, Typography } from 'antd';
import { useState } from 'react';

import { ApiError } from '@/api/client';
import {
  recollectTransactions,
  type RecollectRequest,
  type RecollectResult,
  type TransactionGapGroup,
} from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { ImpactPreviewPanel } from '@/components/ImpactPreviewPanel';
import { SEOUL_DISTRICTS } from '@/constants/seoulDistricts';
import { useSingleFlight } from '@/hooks/useSingleFlight';

import { RECOLLECT_COPY, recollectStartedCopy } from './copy';
import {
  defaultRecollect,
  hasRecollectErrors,
  toRecollectRequest,
  validateRecollect,
  type RecollectErrors,
  type RecollectInput,
} from './recollectForm';
import { describeUnmatchedError, toRecollectFieldErrors } from './unmatchedErrors';

/**
 * 원문 재수집 확인창. 공공데이터를 다시 받아 적재 Job(마지막 결손 재처리 포함)을 비동기로 실행합니다(202).
 * 진행 조회 API 가 없어 runKey 만 보여 주고 몇 분 뒤 새로고침을 안내합니다. 자동 재시도하지 않습니다.
 */
export function RecollectModal({
  open,
  group,
  onClose,
}: {
  open: boolean;
  group: TransactionGapGroup;
  onClose: () => void;
}) {
  return (
    <Modal
      open={open}
      title={RECOLLECT_COPY.title}
      onCancel={onClose}
      footer={null}
      width={600}
      destroyOnHidden
    >
      {open && <RecollectForm group={group} onClose={onClose} />}
    </Modal>
  );
}

function RecollectForm({ group, onClose }: { group: TransactionGapGroup; onClose: () => void }) {
  const singleFlight = useSingleFlight();
  const [input, setInput] = useState<RecollectInput>(() => defaultRecollect(group, new Date()));
  const [serverErrors, setServerErrors] = useState<RecollectErrors>({});
  const [error, setError] = useState<string | null>(null);
  const [result, setResult] = useState<RecollectResult | null>(null);
  const mutation = useMutation({
    mutationFn: (body: RecollectRequest) => recollectTransactions(body),
  });

  const errors = validateRecollect(input, new Date());
  const shown: RecollectErrors = { ...errors, ...serverErrors };
  const invalid = hasRecollectErrors(errors);

  const patch = (next: Partial<RecollectInput>) => {
    setInput((current) => ({ ...current, ...next }));
    setServerErrors({});
    setError(null);
  };

  const submit = () =>
    singleFlight(async () => {
      if (mutation.isPending || invalid) return;
      setError(null);
      setServerErrors({});
      try {
        setResult(await mutation.mutateAsync(toRecollectRequest(input)));
      } catch (caught) {
        const fields = toRecollectFieldErrors(caught);
        if (Object.keys(fields).length > 0) {
          setServerErrors(fields);
          return;
        }
        setError(
          caught instanceof ApiError && caught.status === 500
            ? RECOLLECT_COPY.serverError
            : describeUnmatchedError(caught),
        );
      }
    });

  if (result) {
    return (
      <Result
        status="success"
        title={recollectStartedCopy(result.runKey)}
        subTitle={`${result.lawdCodes.join(', ')} · ${result.fromYm} ~ ${result.toYm} · Job #${result.jobExecutionId}`}
        extra={
          <Button type="primary" onClick={onClose}>
            닫기
          </Button>
        }
      />
    );
  }

  return (
    <Flex vertical gap={16}>
      <Typography.Text style={{ color: BRAND.label }}>{RECOLLECT_COPY.description}</Typography.Text>
      <Form layout="vertical" component={false}>
        <Form.Item
          label={RECOLLECT_COPY.districtLabel}
          required
          validateStatus={shown.lawdCodes ? 'error' : undefined}
          help={shown.lawdCodes}
        >
          <Select<string[]>
            mode="multiple"
            value={input.lawdCodes}
            disabled={mutation.isPending}
            showSearch={{ optionFilterProp: 'label' }}
            options={SEOUL_DISTRICTS.map((district) => ({
              value: district.code,
              label: district.name,
            }))}
            onChange={(value) => patch({ lawdCodes: value })}
          />
        </Form.Item>
        <Flex gap={12}>
          <Form.Item
            label={RECOLLECT_COPY.fromLabel}
            required
            validateStatus={shown.fromYm ? 'error' : undefined}
            help={shown.fromYm}
            style={{ flex: 1 }}
          >
            <Input
              value={input.fromYm}
              maxLength={6}
              placeholder="YYYYMM"
              disabled={mutation.isPending}
              onChange={(event) => patch({ fromYm: event.target.value.replace(/[^0-9]/g, '') })}
            />
          </Form.Item>
          <Form.Item
            label={RECOLLECT_COPY.toLabel}
            required
            validateStatus={shown.toYm ? 'error' : undefined}
            help={shown.toYm}
            style={{ flex: 1 }}
          >
            <Input
              value={input.toYm}
              maxLength={6}
              placeholder="YYYYMM"
              disabled={mutation.isPending}
              onChange={(event) => patch({ toYm: event.target.value.replace(/[^0-9]/g, '') })}
            />
          </Form.Item>
        </Flex>
      </Form>
      {error && <Alert type="error" showIcon title={error} />}
      <ImpactPreviewPanel
        title="재수집 확인"
        acknowledgeLabel={RECOLLECT_COPY.acknowledge}
        confirmLabel={RECOLLECT_COPY.confirm}
        onConfirm={() => void submit()}
        confirming={mutation.isPending}
        disabled={invalid}
        danger={false}
      >
        <Typography.Text>
          {input.lawdCodes.length}개 구 × {input.fromYm || '?'} ~ {input.toYm || '?'}
        </Typography.Text>
      </ImpactPreviewPanel>
    </Flex>
  );
}
