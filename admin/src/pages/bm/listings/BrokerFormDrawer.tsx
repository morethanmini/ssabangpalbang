import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { App as AntApp, Alert, Button, Col, Drawer, Flex, Form, Input, Row, Select } from 'antd';
import { useRef, useState } from 'react';

import { describeApiError, hasErrorCode } from '@/api/apiErrors';
import {
  brokerKeys,
  createBrokerOffice,
  updateBrokerOffice,
  type BrokerDetails,
  type BrokerOffice,
} from '@/api/brokerOffices';
import { businessKeys, getBusinesses, type BusinessType } from '@/api/businesses';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { REGION_OPTIONS } from '@/pages/bm/ads/campaignModel';
import {
  BUSINESS_STATUS_LABELS,
  nextCreateAttempt,
  type CreateAttempt,
} from '@/pages/bm/businesses/businessModel';

import {
  BROKER_ERROR_COPY,
  PHONE_PATTERN,
  toBrokerDetails,
  toBrokerFormValues,
  type BrokerFormValues,
} from './brokerModel';

// shortcut: 이 유형의 최근 100개까지만 고를 수 있다. 업체가 더 늘면 서버 검색을 붙인다.
const PICKER_TYPES: BusinessType[] = ['REAL_ESTATE_BROKER'];

const STALE_CODES = ['BROKER_VERSION_CONFLICT', 'BROKER_NOT_FOUND'];
const required = (message: string) => [{ required: true, whitespace: true, message }];

/** 중개사무소 등록·정보 수정. office 가 있으면 수정(사유 필수)이고, 고치면 확인이 풀립니다. */
export function BrokerFormDrawer({
  open,
  office,
  onClose,
  onSaved,
}: {
  open: boolean;
  office: BrokerOffice | null;
  onClose: () => void;
  onSaved: (saved: BrokerOffice) => void;
}) {
  return (
    <Drawer
      open={open}
      onClose={onClose}
      title={office ? '사무소 정보 수정' : '사무소 등록'}
      size={640}
      destroyOnHidden
      mask={{ closable: false }}
    >
      {open && (
        <BrokerForm
          key={office ? `${office.officeId}:${office.version}` : 'new'}
          office={office}
          onClose={onClose}
          onSaved={onSaved}
        />
      )}
    </Drawer>
  );
}

function BrokerForm({
  office,
  onClose,
  onSaved,
}: {
  office: BrokerOffice | null;
  onClose: () => void;
  onSaved: (saved: BrokerOffice) => void;
}) {
  const queryClient = useQueryClient();
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [form] = Form.useForm<BrokerFormValues & { reason?: string }>();
  const [error, setError] = useState<string | null>(null);
  const attempt = useRef<CreateAttempt | null>(null);
  const editing = office !== null;
  const businesses = useQuery({
    queryKey: businessKeys.list(0, 100, PICKER_TYPES),
    queryFn: () => getBusinesses(0, 100, PICKER_TYPES),
  });
  const brokerBusinesses = businesses.data?.items ?? [];

  const mutation = useMutation({
    mutationFn: async ({
      businessId,
      details,
      reason,
    }: {
      businessId: number;
      details: BrokerDetails;
      reason: string;
    }) => {
      if (office) return updateBrokerOffice(office.officeId, office.version, details, reason);
      attempt.current = nextCreateAttempt(attempt.current, { businessId, details }, () =>
        crypto.randomUUID(),
      );
      return createBrokerOffice(attempt.current.requestId, businessId, details);
    },
  });

  const save = () =>
    singleFlight(async () => {
      setError(null);
      let values: BrokerFormValues & { reason?: string };
      try {
        values = await form.validateFields();
      } catch {
        return;
      }
      try {
        const saved = await mutation.mutateAsync({
          businessId: values.businessId as number,
          details: toBrokerDetails(values),
          reason: values.reason?.trim() ?? '',
        });
        queryClient.setQueryData(brokerKeys.detail(saved.officeId), saved);
        void queryClient.invalidateQueries({ queryKey: brokerKeys.lists() });
        void queryClient.invalidateQueries({ queryKey: brokerKeys.audits(saved.officeId) });
        message.success(
          editing ? '저장했어요. 다시 확인을 받아야 해요.' : '사무소 초안을 저장했어요.',
        );
        attempt.current = null;
        onSaved(saved);
      } catch (caught) {
        if (hasErrorCode(caught, 'BROKER_REQUEST_CONFLICT')) attempt.current = null;
        if (editing && STALE_CODES.some((code) => hasErrorCode(caught, code))) {
          message.warning(describeApiError(caught, BROKER_ERROR_COPY));
          void queryClient.invalidateQueries({ queryKey: brokerKeys.all });
          onClose();
          return;
        }
        setError(describeApiError(caught, BROKER_ERROR_COPY));
      }
    });

  return (
    <Flex vertical gap={12}>
      {office && office.status !== 'DRAFT' && (
        <Alert
          type="warning"
          showIcon
          title="정보를 고치면 확인이 풀리고 작성 중으로 돌아가요."
          description="이 사무소 매물은 다시 확인을 받기 전까지 노출 후보가 되지 않아요."
        />
      )}
      <Form
        form={form}
        layout="vertical"
        initialValues={
          office
            ? toBrokerFormValues(office.businessId, office.details)
            : { serviceRegionCodes: [] }
        }
        disabled={mutation.isPending}
      >
        <Form.Item
          name="businessId"
          label="공인중개사 업체"
          extra={
            editing
              ? '등록한 뒤에는 업체를 바꿀 수 없어요.'
              : '사업자 관리의 공인중개사 업체만 보여요. 업체 하나에 사무소 하나예요.'
          }
          rules={[{ required: true, message: '업체를 골라 주세요.' }]}
        >
          <Select
            disabled={editing}
            loading={businesses.isLoading}
            showSearch={{ optionFilterProp: 'label' }}
            placeholder="업체 선택"
            notFoundContent={businesses.isLoading ? undefined : '공인중개사 업체가 없어요.'}
            options={brokerBusinesses.map((item) => ({
              value: item.businessId,
              label: `${item.details.businessName} (${BUSINESS_STATUS_LABELS[item.status]})`,
            }))}
          />
        </Form.Item>
        <Form.Item
          name="officeName"
          label="사무소 이름"
          rules={required('사무소 이름을 넣어 주세요.')}
        >
          <Input maxLength={150} />
        </Form.Item>
        <Form.Item name="address" label="사무소 주소" rules={required('주소를 넣어 주세요.')}>
          <Input maxLength={500} />
        </Form.Item>
        <Row gutter={12}>
          <Col span={12}>
            <Form.Item
              name="registrationNumber"
              label="중개사무소 등록번호"
              rules={required('등록번호를 넣어 주세요.')}
            >
              <Input maxLength={100} />
            </Form.Item>
          </Col>
          <Col span={12}>
            <Form.Item
              name="representativeName"
              label="대표 공인중개사"
              rules={required('대표 이름을 넣어 주세요.')}
            >
              <Input maxLength={100} />
            </Form.Item>
          </Col>
        </Row>
        <Row gutter={12}>
          <Col span={12}>
            <Form.Item name="contactName" label="담당자" rules={required('담당자를 넣어 주세요.')}>
              <Input maxLength={100} />
            </Form.Item>
          </Col>
          <Col span={12}>
            <Form.Item
              name="contactPhone"
              label="연락처"
              rules={[
                ...required('연락처를 넣어 주세요.'),
                {
                  validator: (_, value?: string) =>
                    !value?.trim() || PHONE_PATTERN.test(value.trim())
                      ? Promise.resolve()
                      : Promise.reject(new Error('전화번호 형식을 확인해 주세요.')),
                },
              ]}
            >
              <Input maxLength={30} />
            </Form.Item>
          </Col>
        </Row>
        <Form.Item
          name="serviceRegionCodes"
          label="영업 지역"
          extra="매물 단지가 이 지역 밖이면 노출 후보가 되지 않아요."
          rules={[{ required: true, message: '영업 지역을 하나 이상 골라 주세요.' }]}
        >
          <Select
            mode="multiple"
            options={REGION_OPTIONS}
            showSearch={{ optionFilterProp: 'label' }}
          />
        </Form.Item>
        {editing && (
          <Form.Item name="reason" label="수정 사유" rules={required('수정 사유를 넣어 주세요.')}>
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
