import { useMutation, useQueryClient } from '@tanstack/react-query';
import { App as AntApp, Alert, Button, Drawer, Flex, Form, Input } from 'antd';
import { useRef, useState } from 'react';

import { describeApiError, hasErrorCode } from '@/api/apiErrors';
import {
  campaignKeys,
  createCampaign,
  updateCampaign,
  type Campaign,
  type CampaignDetails,
} from '@/api/campaigns';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { nextCreateAttempt, type CreateAttempt } from '@/pages/bm/businesses/businessModel';

import { CampaignFormFields } from './CampaignFormFields';
import {
  CAMPAIGN_ERROR_COPY,
  toCampaignDetails,
  toCampaignFormValues,
  type CampaignFormValues,
} from './campaignModel';

const STALE_CODES = ['CAMPAIGN_VERSION_CONFLICT', 'CAMPAIGN_NOT_FOUND'];

/**
 * 광고 등록·소재 수정. campaign 이 있으면 수정(사유 필수), 없으면 등록입니다.
 * 수정하면 서버가 새 소재 revision 을 만들고 승인을 풀어 작성 중으로 돌립니다.
 */
export function CampaignFormDrawer({
  open,
  campaign,
  onClose,
  onSaved,
}: {
  open: boolean;
  campaign: Campaign | null;
  onClose: () => void;
  onSaved: (saved: Campaign) => void;
}) {
  return (
    <Drawer
      open={open}
      onClose={onClose}
      title={campaign ? '광고 소재 수정' : '광고 등록'}
      size={720}
      destroyOnHidden
      mask={{ closable: false }}
    >
      {open && (
        <CampaignForm
          key={campaign ? `${campaign.campaignId}:${campaign.version}` : 'new'}
          campaign={campaign}
          onClose={onClose}
          onSaved={onSaved}
        />
      )}
    </Drawer>
  );
}

function CampaignForm({
  campaign,
  onClose,
  onSaved,
}: {
  campaign: Campaign | null;
  onClose: () => void;
  onSaved: (saved: Campaign) => void;
}) {
  const queryClient = useQueryClient();
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [form] = Form.useForm<CampaignFormValues & { reason?: string }>();
  const [error, setError] = useState<string | null>(null);
  const attempt = useRef<CreateAttempt | null>(null);
  const editing = campaign !== null;

  const mutation = useMutation({
    mutationFn: async ({
      businessId,
      details,
      reason,
    }: {
      businessId: number;
      details: CampaignDetails;
      reason: string;
    }) => {
      if (campaign) return updateCampaign(campaign.campaignId, campaign.version, details, reason);
      attempt.current = nextCreateAttempt(attempt.current, { businessId, details }, () =>
        crypto.randomUUID(),
      );
      return createCampaign(attempt.current.requestId, businessId, details);
    },
  });

  const save = () =>
    singleFlight(async () => {
      setError(null);
      let values: CampaignFormValues & { reason?: string };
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
          details: toCampaignDetails(values),
          reason: values.reason?.trim() ?? '',
        });
        queryClient.setQueryData(campaignKeys.detail(saved.campaignId), saved);
        void queryClient.invalidateQueries({ queryKey: campaignKeys.lists() });
        message.success(
          editing ? '저장했어요. 다시 검수를 받아야 해요.' : '광고 초안을 저장했어요.',
        );
        attempt.current = null;
        onSaved(saved);
      } catch (caught) {
        if (hasErrorCode(caught, 'CAMPAIGN_REQUEST_CONFLICT')) attempt.current = null;
        if (STALE_CODES.some((code) => hasErrorCode(caught, code))) {
          // 다시 불러오면 이 폼이 새 값으로 바뀌므로 안내는 토스트로 하고 닫습니다.
          message.warning(describeApiError(caught, CAMPAIGN_ERROR_COPY));
          void queryClient.invalidateQueries({ queryKey: campaignKeys.all });
          onClose();
          return;
        }
        setError(describeApiError(caught, CAMPAIGN_ERROR_COPY));
      }
    });

  return (
    <Flex vertical gap={12}>
      {campaign && campaign.status !== 'DRAFT' && (
        <Alert
          type="warning"
          showIcon
          title="소재를 고치면 승인이 풀리고 작성 중으로 돌아가요."
          description="저장한 뒤 다시 검수 요청과 검수를 거쳐야 해요."
        />
      )}
      <Form
        form={form}
        layout="vertical"
        initialValues={
          campaign
            ? toCampaignFormValues(campaign.businessId, campaign.details)
            : { type: 'PRESALE', placements: [] }
        }
        disabled={mutation.isPending}
      >
        <CampaignFormFields editing={editing} />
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
