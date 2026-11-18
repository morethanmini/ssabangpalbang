import { useMutation, useQueryClient } from '@tanstack/react-query';
import { App as AntApp, Alert, Form, Modal } from 'antd';
import { useRef, useState } from 'react';

import { describeApiError, hasErrorCode } from '@/api/apiErrors';
import { businessKeys, createBusiness, type Business } from '@/api/businesses';
import { useSingleFlight } from '@/hooks/useSingleFlight';

import { BusinessFormFields } from './BusinessFormFields';
import {
  BUSINESS_ERROR_COPY,
  nextCreateAttempt,
  toBusinessDetails,
  type BusinessFormValues,
  type CreateAttempt,
} from './businessModel';

/** 업체 등록. 새 업체는 "작성 중"으로 만들어지고 바로 노출되지 않습니다. */
export function BusinessCreateModal({
  open,
  onClose,
  onCreated,
}: {
  open: boolean;
  onClose: () => void;
  onCreated: (business: Business) => void;
}) {
  const queryClient = useQueryClient();
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [form] = Form.useForm<BusinessFormValues>();
  const [error, setError] = useState<string | null>(null);
  const attempt = useRef<CreateAttempt | null>(null);
  const mutation = useMutation({
    mutationFn: ({ requestId, values }: { requestId: string; values: BusinessFormValues }) =>
      createBusiness(requestId, toBusinessDetails(values)),
  });

  const close = () => {
    if (mutation.isPending) return;
    form.resetFields();
    setError(null);
    attempt.current = null;
    onClose();
  };

  const save = () =>
    singleFlight(async () => {
      setError(null);
      let values: BusinessFormValues;
      try {
        values = await form.validateFields();
      } catch {
        return;
      }
      attempt.current = nextCreateAttempt(attempt.current, toBusinessDetails(values), () =>
        crypto.randomUUID(),
      );
      try {
        const created = await mutation.mutateAsync({
          requestId: attempt.current.requestId,
          values,
        });
        void queryClient.invalidateQueries({ queryKey: businessKeys.lists() });
        message.success('등록했어요. 검토 요청 후 활성화할 수 있어요.');
        form.resetFields();
        attempt.current = null;
        onCreated(created);
      } catch (caught) {
        if (hasErrorCode(caught, 'BUSINESS_REQUEST_CONFLICT')) attempt.current = null;
        setError(describeApiError(caught, BUSINESS_ERROR_COPY));
      }
    });

  return (
    <Modal
      open={open}
      title="업체 등록"
      okText="등록"
      cancelText="취소"
      onOk={() => void save()}
      onCancel={close}
      confirmLoading={mutation.isPending}
      mask={{ closable: false }}
      destroyOnHidden
    >
      <Form form={form} layout="vertical" preserve={false}>
        <BusinessFormFields />
      </Form>
      {error && <Alert type="error" showIcon title={error} />}
    </Modal>
  );
}
