import { useMutation, useQueryClient } from '@tanstack/react-query';
import { App as AntApp, Alert, Button, Drawer, Flex, Form, Input } from 'antd';
import { useRef, useState } from 'react';

import { describeApiError, hasErrorCode } from '@/api/apiErrors';
import {
  createPartner,
  partnerKeys,
  updatePartner,
  type Partner,
  type PartnerDetails,
} from '@/api/partners';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { nextCreateAttempt, type CreateAttempt } from '@/pages/bm/businesses/businessModel';

import { PartnerFormFields } from './PartnerFormFields';
import {
  PARTNER_ERROR_COPY,
  toPartnerDetails,
  toPartnerFormValues,
  type PartnerFormValues,
} from './partnerModel';

const STALE_CODES = ['PARTNER_VERSION_CONFLICT', 'PARTNER_NOT_FOUND'];

/** 제휴 등록·내용 수정. partner 가 있으면 수정(사유 필수)이고, 고치면 승인이 풀립니다. */
export function PartnerFormDrawer({
  open,
  partner,
  onClose,
  onSaved,
}: {
  open: boolean;
  partner: Partner | null;
  onClose: () => void;
  onSaved: (saved: Partner) => void;
}) {
  return (
    <Drawer
      open={open}
      onClose={onClose}
      title={partner ? '제휴 내용 수정' : '제휴 등록'}
      size={720}
      destroyOnHidden
      mask={{ closable: false }}
    >
      {open && (
        <PartnerForm
          key={partner ? `${partner.partnerId}:${partner.version}` : 'new'}
          partner={partner}
          onClose={onClose}
          onSaved={onSaved}
        />
      )}
    </Drawer>
  );
}

function PartnerForm({
  partner,
  onClose,
  onSaved,
}: {
  partner: Partner | null;
  onClose: () => void;
  onSaved: (saved: Partner) => void;
}) {
  const queryClient = useQueryClient();
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [form] = Form.useForm<PartnerFormValues & { reason?: string }>();
  const [error, setError] = useState<string | null>(null);
  const attempt = useRef<CreateAttempt | null>(null);
  const editing = partner !== null;

  const mutation = useMutation({
    mutationFn: async ({
      businessId,
      details,
      reason,
    }: {
      businessId: number;
      details: PartnerDetails;
      reason: string;
    }) => {
      if (partner) return updatePartner(partner.partnerId, partner.version, details, reason);
      attempt.current = nextCreateAttempt(attempt.current, { businessId, details }, () =>
        crypto.randomUUID(),
      );
      return createPartner(attempt.current.requestId, businessId, details);
    },
  });

  const save = () =>
    singleFlight(async () => {
      setError(null);
      let values: PartnerFormValues & { reason?: string };
      try {
        values = await form.validateFields();
      } catch (caught) {
        const name = (caught as { errorFields?: { name: (string | number)[] }[] }).errorFields?.[0]
          ?.name;
        if (name) form.scrollToField(name, { behavior: 'smooth', block: 'center' });
        return;
      }
      try {
        const saved = await mutation.mutateAsync({
          businessId: values.businessId as number,
          details: toPartnerDetails(form.getFieldsValue(true) as PartnerFormValues),
          reason: values.reason?.trim() ?? '',
        });
        queryClient.setQueryData(partnerKeys.detail(saved.partnerId), saved);
        void queryClient.invalidateQueries({ queryKey: partnerKeys.lists() });
        void queryClient.invalidateQueries({ queryKey: partnerKeys.audits(saved.partnerId) });
        message.success(
          editing ? '저장했어요. 다시 검수를 받아야 해요.' : '제휴 초안을 저장했어요.',
        );
        attempt.current = null;
        onSaved(saved);
      } catch (caught) {
        if (hasErrorCode(caught, 'PARTNER_REQUEST_CONFLICT')) attempt.current = null;
        if (editing && STALE_CODES.some((code) => hasErrorCode(caught, code))) {
          message.warning(describeApiError(caught, PARTNER_ERROR_COPY));
          void queryClient.invalidateQueries({ queryKey: partnerKeys.all });
          onClose();
          return;
        }
        setError(describeApiError(caught, PARTNER_ERROR_COPY));
      }
    });

  return (
    <Flex vertical gap={12}>
      {partner && partner.status !== 'DRAFT' && (
        <Alert
          type="warning"
          showIcon
          title="내용을 고치면 승인이 풀리고 작성 중으로 돌아가요."
          description="저장한 뒤 다시 검수 요청과 검수를 거쳐야 해요."
        />
      )}
      <Form
        form={form}
        layout="vertical"
        initialValues={
          partner
            ? toPartnerFormValues(partner.businessId, partner.details)
            : { priceMode: 'UNKNOWN', serviceRegionCodes: [], workCases: [] }
        }
        disabled={mutation.isPending}
      >
        <PartnerFormFields editing={editing} />
        {editing && (
          <Form.Item
            name="reason"
            label="수정 사유"
            rules={[{ required: true, whitespace: true, message: '수정 사유를 넣어 주세요.' }]}
          >
            <Input.TextArea maxLength={500} rows={2} showCount placeholder="감사 이력에 남아요" />
          </Form.Item>
        )}
      </Form>
      {error && <Alert type="error" showIcon title={error} />}
      <Flex justify="flex-end" gap={8}>
        <Button onClick={onClose} disabled={mutation.isPending}>
          취소
        </Button>
        <Button type="primary" loading={mutation.isPending} onClick={() => void save()}>
          {editing ? '저장' : '초안 저장'}
        </Button>
      </Flex>
    </Flex>
  );
}
