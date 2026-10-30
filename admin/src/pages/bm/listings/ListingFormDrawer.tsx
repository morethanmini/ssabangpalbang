import { DeleteOutlined, PlusOutlined } from '@ant-design/icons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  App as AntApp,
  Alert,
  Button,
  Card,
  Col,
  Divider,
  Drawer,
  Flex,
  Form,
  Input,
  InputNumber,
  Row,
  Segmented,
  Select,
  Typography,
} from 'antd';
import { useRef, useState } from 'react';

import { describeApiError, hasErrorCode } from '@/api/apiErrors';
import { brokerKeys, getBrokerOffices } from '@/api/brokerOffices';
import {
  createListing,
  listingKeys,
  updateListing,
  type Listing,
  type ListingDetails,
  type TradeType,
} from '@/api/listings';
import { canAccess } from '@/auth/access';
import { useAuth } from '@/auth/context';
import { ApartmentSearchSelect } from '@/components/apartment/ApartmentSearchSelect';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { nextCreateAttempt, type CreateAttempt } from '@/pages/bm/businesses/businessModel';

import { BROKER_STATUS_LABELS } from './brokerModel';
import {
  LISTING_ERROR_COPY,
  PHONE_PATTERN,
  toListingDetails,
  toListingFormValues,
  type ListingFormValues,
} from './listingModel';

const STALE_CODES = ['LISTING_VERSION_CONFLICT', 'LISTING_NOT_FOUND'];
const required = (message: string) => [{ required: true, whitespace: true, message }];
const wonFormatter = (value: number | string | undefined) =>
  value === undefined || value === '' ? '' : `${value}`.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
const wonParser = (value: string | undefined) => Number((value ?? '').replace(/[^0-9]/g, ''));
const optionalPhone = {
  validator: (_: unknown, value?: string) =>
    !value?.trim() || PHONE_PATTERN.test(value.trim())
      ? Promise.resolve()
      : Promise.reject(new Error('전화번호 형식을 확인해 주세요.')),
};
const notFuture = {
  validator: (_: unknown, value?: string) =>
    !value || value <= new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Seoul' })
      ? Promise.resolve()
      : Promise.reject(new Error('확인일은 오늘 이후일 수 없어요.')),
};

/** 매물 등록·상세 수정. listing 이 있으면 수정(사유 필수)이고, 고치면 승인이 풀립니다. */
export function ListingFormDrawer({
  open,
  listing,
  onClose,
  onSaved,
}: {
  open: boolean;
  listing: Listing | null;
  onClose: () => void;
  onSaved: (saved: Listing) => void;
}) {
  return (
    <Drawer
      open={open}
      onClose={onClose}
      title={listing ? '매물 상세 수정' : '매물 등록'}
      size={720}
      destroyOnHidden
      mask={{ closable: false }}
    >
      {open && (
        <ListingForm
          key={listing ? `${listing.listingId}:${listing.version}` : 'new'}
          listing={listing}
          onClose={onClose}
          onSaved={onSaved}
        />
      )}
    </Drawer>
  );
}

/** 아파트 권한이 있으면 단지 검색, 없으면(검색 API 403) 단지 ID 를 직접 넣습니다. */
function ApartmentField({ listing }: { listing: Listing | null }) {
  const { session } = useAuth();
  const canSearch = canAccess('APARTMENT', session);
  const current = listing?.apartment;
  return (
    <Form.Item
      name="apartmentId"
      label="단지"
      extra={
        <>
          {current &&
            `지금 연결: ${current.name}${current.address ? ` (${current.address})` : ''}. `}
          {canSearch
            ? '서울 등록 단지만 연결할 수 있어요.'
            : '단지 검색은 아파트 메뉴 권한이 필요해요. 단지 ID를 직접 넣어 주세요.'}
        </>
      }
      rules={[{ required: true, message: '단지를 골라 주세요.' }]}
    >
      {canSearch ? (
        <ApartmentSearchSelectField />
      ) : (
        <InputNumber min={1} precision={0} style={{ width: '100%' }} placeholder="단지 ID" />
      )}
    </Form.Item>
  );
}

/** Form.Item 이 넘기는 value/onChange 를 ApartmentSearchSelect 모양으로 맞춥니다. */
function ApartmentSearchSelectField({
  id,
  value,
  onChange,
}: {
  id?: string;
  value?: number | null;
  onChange?: (id: number | null) => void;
}) {
  // 부품이 id 를 받지 않아 감싸는 div 에 둡니다(오류 시 scrollToField 가 찾을 수 있게).
  return (
    <div id={id}>
      <ApartmentSearchSelect value={value} onChange={(next) => onChange?.(next)} />
    </div>
  );
}

function ListingForm({
  listing,
  onClose,
  onSaved,
}: {
  listing: Listing | null;
  onClose: () => void;
  onSaved: (saved: Listing) => void;
}) {
  const queryClient = useQueryClient();
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [form] = Form.useForm<ListingFormValues & { reason?: string }>();
  const tradeType = Form.useWatch<TradeType | undefined>('tradeType', form);
  const [error, setError] = useState<string | null>(null);
  const attempt = useRef<CreateAttempt | null>(null);
  const editing = listing !== null;
  const offices = useQuery({
    queryKey: brokerKeys.list(0, 100),
    queryFn: () => getBrokerOffices(0, 100),
  });

  const mutation = useMutation({
    mutationFn: async ({
      officeId,
      sourceReference,
      details,
      reason,
    }: {
      officeId: number;
      sourceReference: string;
      details: ListingDetails;
      reason: string;
    }) => {
      if (listing) return updateListing(listing.listingId, listing.version, details, reason);
      attempt.current = nextCreateAttempt(
        attempt.current,
        { officeId, sourceReference, details },
        () => crypto.randomUUID(),
      );
      return createListing(attempt.current.requestId, officeId, sourceReference, details);
    },
  });

  const save = () =>
    singleFlight(async () => {
      setError(null);
      let values: ListingFormValues & { reason?: string };
      try {
        values = await form.validateFields();
      } catch (caught) {
        const name = (caught as { errorFields?: { name: (string | number)[] }[] }).errorFields?.[0]
          ?.name;
        if (name) form.scrollToField(name, { behavior: 'smooth', block: 'center' });
        return;
      }
      try {
        const all = form.getFieldsValue(true) as ListingFormValues & { reason?: string };
        const saved = await mutation.mutateAsync({
          officeId: all.officeId as number,
          sourceReference: all.sourceReference?.trim() ?? '',
          details: toListingDetails(all),
          reason: values.reason?.trim() ?? '',
        });
        queryClient.setQueryData(listingKeys.detail(saved.listingId), saved);
        void queryClient.invalidateQueries({ queryKey: listingKeys.lists() });
        void queryClient.invalidateQueries({ queryKey: listingKeys.audits(saved.listingId) });
        message.success(
          editing ? '저장했어요. 다시 검수를 받아야 해요.' : '매물 초안을 저장했어요.',
        );
        attempt.current = null;
        onSaved(saved);
      } catch (caught) {
        if (hasErrorCode(caught, 'LISTING_REQUEST_CONFLICT')) attempt.current = null;
        if (editing && STALE_CODES.some((code) => hasErrorCode(caught, code))) {
          message.warning(describeApiError(caught, LISTING_ERROR_COPY));
          void queryClient.invalidateQueries({ queryKey: listingKeys.all });
          onClose();
          return;
        }
        setError(describeApiError(caught, LISTING_ERROR_COPY));
      }
    });

  const won = (name: keyof ListingFormValues, label: string, rules: object[] = []) => (
    <Form.Item name={name} label={label} rules={rules}>
      <InputNumber
        min={0}
        precision={0}
        formatter={wonFormatter}
        parser={wonParser}
        style={{ width: '100%' }}
      />
    </Form.Item>
  );

  return (
    <Flex vertical gap={12}>
      {listing && listing.status !== 'DRAFT' && (
        <Alert
          type="warning"
          showIcon
          title="상세를 고치면 승인이 풀리고 작성 중으로 돌아가요."
          description="저장한 뒤 다시 검수 요청과 검수를 거쳐야 해요."
        />
      )}
      <Form
        form={form}
        layout="vertical"
        initialValues={
          listing
            ? toListingFormValues(listing.officeId, listing.sourceReference, listing.details)
            : { photos: [] }
        }
        disabled={mutation.isPending}
      >
        <Row gutter={12}>
          <Col span={14}>
            <Form.Item
              name="officeId"
              label="중개사무소"
              extra={editing ? '등록한 뒤에는 바꿀 수 없어요.' : undefined}
              rules={[{ required: true, message: '사무소를 골라 주세요.' }]}
            >
              <Select
                disabled={editing}
                loading={offices.isLoading}
                showSearch={{ optionFilterProp: 'label' }}
                placeholder="사무소 선택"
                notFoundContent={offices.isLoading ? undefined : '등록된 사무소가 없어요.'}
                options={(offices.data?.items ?? []).map((office) => ({
                  value: office.officeId,
                  label: `${office.details.officeName} (${BROKER_STATUS_LABELS[office.status]})`,
                }))}
              />
            </Form.Item>
          </Col>
          <Col span={10}>
            <Form.Item
              name="sourceReference"
              label="원본 매물번호"
              extra={editing ? '등록한 뒤에는 바꿀 수 없어요.' : '사무소에서 쓰는 매물 번호'}
              rules={required('원본 매물번호를 넣어 주세요.')}
            >
              <Input maxLength={100} disabled={editing} />
            </Form.Item>
          </Col>
        </Row>
        <ApartmentField listing={listing} />
        <Form.Item name="title" label="매물 제목" rules={required('제목을 넣어 주세요.')}>
          <Input maxLength={150} />
        </Form.Item>

        <Divider titlePlacement="start">거래·가격(호가)</Divider>
        <Form.Item name="tradeType" label="거래 유형">
          <Segmented
            options={[
              { value: 'SALE', label: '매매' },
              { value: 'JEONSE', label: '전세' },
              { value: 'MONTHLY_RENT', label: '월세' },
            ]}
          />
        </Form.Item>
        {tradeType === 'SALE' &&
          won('saleWon', '매매가(원)', [{ type: 'number', min: 1, message: '0보다 커야 해요.' }])}
        {tradeType === 'JEONSE' &&
          won('depositWon', '전세 보증금(원)', [
            { type: 'number', min: 1, message: '0보다 커야 해요.' },
          ])}
        {tradeType === 'MONTHLY_RENT' && (
          <Row gutter={12}>
            <Col span={12}>
              {won('depositWon', '보증금(원)', [
                ({ getFieldValue }: { getFieldValue: (name: string) => unknown }) => ({
                  required:
                    getFieldValue('monthlyRentWon') !== null &&
                    getFieldValue('monthlyRentWon') !== undefined,
                  message: '월세에는 보증금도 넣어 주세요(없으면 0).',
                }),
              ])}
            </Col>
            <Col span={12}>
              {won('monthlyRentWon', '월세(원)', [
                { type: 'number', min: 1, message: '0보다 커야 해요.' },
              ])}
            </Col>
          </Row>
        )}
        <Typography.Paragraph type="secondary" style={{ fontSize: 13 }}>
          실거래가가 아니라 중개사가 제시한 호가예요.
        </Typography.Paragraph>

        <Divider titlePlacement="start">매물 정보(검수 요청에 필요)</Divider>
        <Row gutter={12}>
          <Col span={8}>
            <Form.Item name="exclusiveArea" label="전용면적(㎡)">
              <InputNumber min={0.01} precision={2} step={0.01} style={{ width: '100%' }} />
            </Form.Item>
          </Col>
          <Col span={8}>
            <Form.Item name="floorDescription" label="층">
              <Input maxLength={50} placeholder="예: 중층 / 12층" />
            </Form.Item>
          </Col>
          <Col span={8}>
            <Form.Item name="confirmedOn" label="확인일" rules={[notFuture]}>
              <Input type="date" />
            </Form.Item>
          </Col>
        </Row>
        <Form.Item name="moveInDescription" label="입주 가능 시기">
          <Input maxLength={200} placeholder="예: 즉시 입주 / 2026년 12월 협의" />
        </Form.Item>
        <Form.Item
          name="publicContact"
          label="공개 연락처"
          extra="앱에 보이는 번호예요."
          rules={[optionalPhone]}
        >
          <Input maxLength={30} />
        </Form.Item>
        <Form.Item name="sourceEvidence" label="원본 근거(자료 참조)">
          <Input maxLength={500} />
        </Form.Item>
        <Form.Item
          name="advertisingInformation"
          label="광고 표시 정보"
          extra="중개사무소 이름·등록번호 등 법정 표시 사항"
        >
          <Input.TextArea maxLength={2000} rows={3} showCount />
        </Form.Item>

        <Divider titlePlacement="start">사진 근거(최대 20개)</Divider>
        <Form.List name="photos">
          {(fields, { add, remove }) => (
            <>
              {fields.map((field, index) => (
                <Card
                  key={field.key}
                  size="small"
                  title={`사진 근거 ${index + 1}`}
                  style={{ marginBottom: 12 }}
                  extra={
                    <Button
                      type="text"
                      danger
                      icon={<DeleteOutlined />}
                      onClick={() => remove(field.name)}
                      aria-label={`사진 근거 ${index + 1} 삭제`}
                    />
                  }
                >
                  <Row gutter={12}>
                    <Col span={12}>
                      <Form.Item
                        name={[field.name, 'materialReference']}
                        label="자료 참조"
                        rules={required('자료 참조를 넣어 주세요.')}
                      >
                        <Input maxLength={500} />
                      </Form.Item>
                    </Col>
                    <Col span={12}>
                      <Form.Item
                        name={[field.name, 'rightsEvidence']}
                        label="사용권 근거"
                        rules={required('사용권 근거를 넣어 주세요.')}
                      >
                        <Input maxLength={500} />
                      </Form.Item>
                    </Col>
                  </Row>
                </Card>
              ))}
              {fields.length < 20 && (
                <Button icon={<PlusOutlined />} onClick={() => add({})} block>
                  사진 근거 추가
                </Button>
              )}
            </>
          )}
        </Form.List>

        {editing && (
          <Form.Item
            name="reason"
            label="수정 사유"
            style={{ marginTop: 16 }}
            rules={required('수정 사유를 넣어 주세요.')}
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
