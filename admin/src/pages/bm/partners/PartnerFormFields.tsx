import { DeleteOutlined, PlusOutlined } from '@ant-design/icons';
import { useQuery } from '@tanstack/react-query';
import {
  Button,
  Card,
  Col,
  Divider,
  Form,
  Input,
  InputNumber,
  Row,
  Segmented,
  Select,
  Typography,
} from 'antd';

import { businessKeys, getBusinesses, type BusinessType } from '@/api/businesses';
import type { PriceMode } from '@/api/partners';
import { REGION_OPTIONS } from '@/pages/bm/ads/campaignModel';
import { BUSINESS_STATUS_LABELS, BUSINESS_TYPE_LABELS } from '@/pages/bm/businesses/businessModel';

import { PHONE_PATTERN } from './partnerModel';

// shortcut: 이 유형의 최근 100개까지만 고를 수 있다. 업체가 더 늘면 서버 검색을 붙인다.
const PICKER_TYPES: BusinessType[] = ['MOVING_PARTNER', 'INTERIOR_PARTNER'];

const wonFormatter = (value: number | string | undefined) =>
  value === undefined || value === '' ? '' : `${value}`.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
const wonParser = (value: string | undefined) => Number((value ?? '').replace(/[^0-9]/g, ''));
const required = (message: string) => [{ required: true, whitespace: true, message }];

/** 이사·인테리어 업체 고르기. 고르면 업종을 업체 유형에 맞춥니다(서버가 다르면 거절). */
function PartnerBusinessSelect({ disabled }: { disabled: boolean }) {
  const form = Form.useFormInstance();
  const query = useQuery({
    queryKey: businessKeys.list(0, 100, PICKER_TYPES),
    queryFn: () => getBusinesses(0, 100, PICKER_TYPES),
  });
  const items = query.data?.items ?? [];
  return (
    <Form.Item
      name="businessId"
      label="제휴 업체"
      extra={
        disabled
          ? '등록한 뒤에는 업체를 바꿀 수 없어요.'
          : '사업자 관리의 이사·인테리어 업체만 보여요. 업체 하나에 제휴 프로필 하나예요.'
      }
      rules={[{ required: true, message: '업체를 골라 주세요.' }]}
    >
      <Select
        disabled={disabled}
        loading={query.isLoading}
        showSearch={{ optionFilterProp: 'label' }}
        placeholder="업체 선택"
        notFoundContent={query.isLoading ? undefined : '이사·인테리어 업체가 없어요.'}
        options={items.map((item) => ({
          value: item.businessId,
          label: `${item.details.businessName} · ${BUSINESS_TYPE_LABELS[item.details.businessType]} (${BUSINESS_STATUS_LABELS[item.status]})`,
        }))}
        onChange={(id: number) => {
          const type = items.find((item) => item.businessId === id)?.details.businessType;
          if (type) form.setFieldValue('serviceType', type);
        }}
      />
    </Form.Item>
  );
}

/** 제휴 프로필 입력칸. 서버는 초안에도 업종·지역·이름·소개·상담처를 요구합니다. */
export function PartnerFormFields({ editing }: { editing: boolean }) {
  const priceMode = Form.useWatch<PriceMode | undefined>('priceMode');
  return (
    <>
      <PartnerBusinessSelect disabled={editing} />
      <Form.Item name="serviceType" label="업종" extra="업체 유형과 같아야 해요.">
        <Segmented
          disabled
          options={[
            { value: 'MOVING_PARTNER', label: '이사' },
            { value: 'INTERIOR_PARTNER', label: '인테리어' },
          ]}
        />
      </Form.Item>
      <Form.Item
        name="serviceRegionCodes"
        label="서비스 지역"
        rules={[{ required: true, message: '서비스 지역을 하나 이상 골라 주세요.' }]}
      >
        <Select
          mode="multiple"
          options={REGION_OPTIONS}
          showSearch={{ optionFilterProp: 'label' }}
        />
      </Form.Item>

      <Divider titlePlacement="start">소개</Divider>
      <Form.Item name="displayName" label="표시 이름" rules={required('표시 이름을 넣어 주세요.')}>
        <Input maxLength={150} />
      </Form.Item>
      <Form.Item name="introduction" label="소개" rules={required('소개를 넣어 주세요.')}>
        <Input.TextArea maxLength={2000} rows={3} showCount />
      </Form.Item>
      <Form.Item
        name="publicContact"
        label="공개 상담처"
        extra="앱에 보이는 번호예요. 업체 내부 담당자 번호를 자동으로 쓰지 않아요."
        rules={[
          ...required('공개 상담처를 넣어 주세요.'),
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

      <Divider titlePlacement="start">시공·작업 사례(선택, 최대 20개)</Divider>
      <Form.List name="workCases">
        {(fields, { add, remove }) => (
          <>
            {fields.map((field, index) => (
              <Card
                key={field.key}
                size="small"
                title={`사례 ${index + 1}`}
                style={{ marginBottom: 12 }}
                extra={
                  <Button
                    type="text"
                    danger
                    icon={<DeleteOutlined />}
                    onClick={() => remove(field.name)}
                    aria-label={`사례 ${index + 1} 삭제`}
                  />
                }
              >
                <Form.Item
                  name={[field.name, 'title']}
                  label="제목"
                  rules={required('제목을 넣어 주세요.')}
                >
                  <Input maxLength={150} />
                </Form.Item>
                <Form.Item
                  name={[field.name, 'description']}
                  label="설명"
                  rules={required('설명을 넣어 주세요.')}
                >
                  <Input.TextArea maxLength={1000} rows={2} />
                </Form.Item>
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
                사례 추가
              </Button>
            )}
          </>
        )}
      </Form.List>

      <Divider titlePlacement="start">가격 안내</Divider>
      <Form.Item name="priceMode" label="안내 방식">
        <Segmented
          options={[
            { value: 'UNKNOWN', label: '안내 안 함' },
            { value: 'FROM', label: '~부터' },
            { value: 'RANGE', label: '범위' },
          ]}
        />
      </Form.Item>
      {priceMode && priceMode !== 'UNKNOWN' && (
        <>
          <Row gutter={12}>
            <Col span={12}>
              <Form.Item
                name="priceMinWon"
                label={priceMode === 'FROM' ? '시작 가격(원)' : '최저(원)'}
                rules={[{ required: true, message: '가격을 넣어 주세요.' }]}
              >
                <InputNumber
                  min={0}
                  precision={0}
                  formatter={wonFormatter}
                  parser={wonParser}
                  style={{ width: '100%' }}
                />
              </Form.Item>
            </Col>
            {priceMode === 'RANGE' && (
              <Col span={12}>
                <Form.Item
                  name="priceMaxWon"
                  label="최고(원)"
                  dependencies={['priceMinWon']}
                  rules={[
                    { required: true, message: '최고 가격을 넣어 주세요.' },
                    ({ getFieldValue }) => ({
                      validator: (_, value?: number | null) => {
                        const min = getFieldValue('priceMinWon') as number | null | undefined;
                        return value === null ||
                          value === undefined ||
                          min === null ||
                          min === undefined ||
                          min <= value
                          ? Promise.resolve()
                          : Promise.reject(new Error('최고 가격은 최저 가격보다 작을 수 없어요.'));
                      },
                    }),
                  ]}
                >
                  <InputNumber
                    min={0}
                    precision={0}
                    formatter={wonFormatter}
                    parser={wonParser}
                    style={{ width: '100%' }}
                  />
                </Form.Item>
              </Col>
            )}
          </Row>
          <Form.Item
            name="priceBasis"
            label="가격 기준"
            rules={required('가격 기준을 넣어 주세요.')}
          >
            <Input maxLength={200} placeholder="예: 원룸 이사 기본" />
          </Form.Item>
          <Row gutter={12}>
            <Col span={10}>
              <Form.Item
                name="priceAsOf"
                label="기준일"
                rules={[{ required: true, message: '기준일을 넣어 주세요.' }]}
              >
                <Input type="date" />
              </Form.Item>
            </Col>
            <Col span={14}>
              <Form.Item
                name="priceSource"
                label="출처(자료 참조)"
                rules={required('출처를 넣어 주세요.')}
              >
                <Input maxLength={500} />
              </Form.Item>
            </Col>
          </Row>
          <Typography.Paragraph type="secondary" style={{ fontSize: 13 }}>
            확정 견적이 아니라 안내예요. 앱에는 "견적 보장 아님"으로 보여요.
          </Typography.Paragraph>
        </>
      )}

      <Divider titlePlacement="start">계약(검수 요청에 필요)</Divider>
      <Row gutter={12}>
        <Col span={12}>
          <Form.Item name="contractReference" label="계약 참조">
            <Input maxLength={500} />
          </Form.Item>
        </Col>
        <Col span={12}>
          <Form.Item name="contractVersion" label="계약 버전">
            <Input maxLength={100} />
          </Form.Item>
        </Col>
      </Row>
      <Row gutter={12}>
        <Col span={12}>
          <Form.Item name="contractStartsAt" label="계약 시작(서울 시각)">
            <Input type="datetime-local" />
          </Form.Item>
        </Col>
        <Col span={12}>
          <Form.Item
            name="contractEndsAt"
            label="계약 종료(서울 시각)"
            dependencies={['contractStartsAt']}
            rules={[
              ({ getFieldValue }) => ({
                validator: (_, value?: string) => {
                  const start = getFieldValue('contractStartsAt') as string | undefined;
                  return !value || !start || start < value
                    ? Promise.resolve()
                    : Promise.reject(new Error('종료는 시작보다 뒤여야 해요.'));
                },
              }),
            ]}
          >
            <Input type="datetime-local" />
          </Form.Item>
        </Col>
      </Row>
    </>
  );
}
