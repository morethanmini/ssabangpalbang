import { useQuery } from '@tanstack/react-query';
import {
  Checkbox,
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
import { BUSINESS_STATUS_LABELS } from '@/pages/bm/businesses/businessModel';

import {
  isAllowedLandingUrl,
  PHONE_PATTERN,
  PLACEMENT_LABELS,
  REGION_OPTIONS,
} from './campaignModel';

// shortcut: 이 유형의 최근 100개까지만 고를 수 있다. 업체가 더 늘면 서버 검색을 붙인다.
const PICKER_TYPES: BusinessType[] = ['DEVELOPER_ADVERTISER'];

const PLACEMENT_OPTIONS = Object.entries(PLACEMENT_LABELS).map(([value, label]) => ({
  value,
  label,
}));

const wonFormatter = (value: number | string | undefined) =>
  value === undefined || value === '' ? '' : `${value}`.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
const wonParser = (value: string | undefined) => Number((value ?? '').replace(/[^0-9]/g, ''));

function optionalPattern(test: (value: string) => boolean, message: string) {
  return {
    validator: (_: unknown, value?: string) =>
      !value?.trim() || test(value.trim()) ? Promise.resolve() : Promise.reject(new Error(message)),
  };
}

/** 분양 광고주 업체 고르기 */
function AdvertiserSelect({ disabled }: { disabled: boolean }) {
  const query = useQuery({
    queryKey: businessKeys.list(0, 100, PICKER_TYPES),
    queryFn: () => getBusinesses(0, 100, PICKER_TYPES),
  });
  const options = (query.data?.items ?? []).map((item) => ({
    value: item.businessId,
    label: `${item.details.businessName} (${BUSINESS_STATUS_LABELS[item.status]})`,
  }));
  return (
    <Form.Item
      name="businessId"
      label="광고주 업체"
      extra={
        disabled
          ? '등록한 뒤에는 업체를 바꿀 수 없어요.'
          : '사업자 관리의 "분양 광고주" 업체만 보여요. 검수 요청에는 업체가 활성 상태여야 해요.'
      }
      rules={[{ required: true, message: '광고주 업체를 골라 주세요.' }]}
    >
      <Select
        options={options}
        loading={query.isLoading}
        disabled={disabled}
        showSearch={{ optionFilterProp: 'label' }}
        placeholder="업체 선택"
        notFoundContent={query.isLoading ? undefined : '분양 광고주 업체가 없어요.'}
      />
    </Form.Item>
  );
}

/**
 * 광고 소재 입력칸. 초안은 비워 둔 채 저장할 수 있고, 형식만 서버와 같은 기준으로 먼저 막습니다.
 * 필수 자료가 다 찼는지는 검수 요청 때 따로 보여 줍니다.
 */
export function CampaignFormFields({ editing }: { editing: boolean }) {
  return (
    <>
      <AdvertiserSelect disabled={editing} />
      <Form.Item name="type" label="유형">
        <Segmented
          options={[
            { value: 'PRESALE', label: '분양' },
            { value: 'UNSOLD', label: '미분양' },
          ]}
        />
      </Form.Item>

      <Divider titlePlacement="start">현장</Divider>
      <Form.Item name="siteName" label="현장명">
        <Input maxLength={150} />
      </Form.Item>
      <Form.Item name="address" label="주소">
        <Input maxLength={500} />
      </Form.Item>
      <Row gutter={12}>
        <Col span={8}>
          <Form.Item name="latitude" label="위도">
            <InputNumber min={-90} max={90} step={0.000001} style={{ width: '100%' }} />
          </Form.Item>
        </Col>
        <Col span={8}>
          <Form.Item name="longitude" label="경도">
            <InputNumber min={-180} max={180} step={0.000001} style={{ width: '100%' }} />
          </Form.Item>
        </Col>
        <Col span={8}>
          <Form.Item name="regionCode" label="지역">
            <Select
              options={REGION_OPTIONS}
              allowClear
              showSearch={{ optionFilterProp: 'label' }}
            />
          </Form.Item>
        </Col>
      </Row>

      <Divider titlePlacement="start">광고 내용</Divider>
      <Form.Item name="placements" label="노출 위치">
        <Checkbox.Group options={PLACEMENT_OPTIONS} />
      </Form.Item>
      <Form.Item name="title" label="광고 제목">
        <Input maxLength={150} />
      </Form.Item>
      <Form.Item name="description" label="광고 설명">
        <Input.TextArea maxLength={2000} rows={3} showCount />
      </Form.Item>
      <Form.Item
        name="landingUrl"
        label="공식 링크"
        rules={[
          optionalPattern(
            isAllowedLandingUrl,
            'https:// 로 시작하는 도메인 주소만 넣을 수 있어요.',
          ),
        ]}
      >
        <Input maxLength={2000} placeholder="https://" />
      </Form.Item>
      <Form.Item
        name="publicContact"
        label="공개 상담처"
        extra="앱에 보이는 번호예요. 업체 내부 담당자 번호를 자동으로 쓰지 않아요."
        rules={[optionalPattern((v) => PHONE_PATTERN.test(v), '전화번호 형식을 확인해 주세요.')]}
      >
        <Input maxLength={30} />
      </Form.Item>
      <Row gutter={12}>
        <Col span={12}>
          <Form.Item name="startsAt" label="광고 시작(서울 시각)">
            <Input type="datetime-local" />
          </Form.Item>
        </Col>
        <Col span={12}>
          <Form.Item
            name="endsAt"
            label="광고 종료(서울 시각)"
            dependencies={['startsAt']}
            rules={[
              ({ getFieldValue }) => ({
                validator: (_, value?: string) => {
                  const start = getFieldValue('startsAt') as string | undefined;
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
      <Form.Item name="budgetWon" label="예산(원, 선택)">
        <InputNumber
          min={0}
          precision={0}
          formatter={wonFormatter}
          parser={wonParser}
          style={{ width: '100%' }}
        />
      </Form.Item>

      <Divider titlePlacement="start">공급</Divider>
      <Row gutter={12}>
        <Col span={12}>
          <Form.Item name={['supply', 'totalUnits']} label="전체 세대">
            <InputNumber min={1} precision={0} style={{ width: '100%' }} />
          </Form.Item>
        </Col>
        <Col span={12}>
          <Form.Item
            name={['supply', 'availableUnits']}
            label="잔여 세대"
            dependencies={[['supply', 'totalUnits']]}
            rules={[
              ({ getFieldValue }) => ({
                validator: (_, value?: number | null) => {
                  const total = getFieldValue(['supply', 'totalUnits']) as
                    number | null | undefined;
                  return value === null ||
                    value === undefined ||
                    total === null ||
                    total === undefined ||
                    value <= total
                    ? Promise.resolve()
                    : Promise.reject(new Error('잔여 세대는 전체 세대보다 많을 수 없어요.'));
                },
              }),
            ]}
          >
            <InputNumber min={0} precision={0} style={{ width: '100%' }} />
          </Form.Item>
        </Col>
      </Row>
      <Row gutter={12}>
        <Col span={10}>
          <Form.Item name={['supply', 'asOf']} label="공급 기준일">
            <Input type="date" />
          </Form.Item>
        </Col>
        <Col span={14}>
          <Form.Item name={['supply', 'source']} label="공급 출처(자료 참조)">
            <Input maxLength={500} placeholder="예: 입주자모집공고 문서 번호" />
          </Form.Item>
        </Col>
      </Row>

      <Divider titlePlacement="start">가격</Divider>
      <Row gutter={12}>
        <Col span={12}>
          <Form.Item name={['price', 'minWon']} label="최저(원)">
            <InputNumber
              min={0}
              precision={0}
              formatter={wonFormatter}
              parser={wonParser}
              style={{ width: '100%' }}
            />
          </Form.Item>
        </Col>
        <Col span={12}>
          <Form.Item
            name={['price', 'maxWon']}
            label="최고(원)"
            dependencies={[['price', 'minWon']]}
            rules={[
              ({ getFieldValue }) => ({
                validator: (_, value?: number | null) => {
                  const min = getFieldValue(['price', 'minWon']) as number | null | undefined;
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
      </Row>
      <Form.Item name={['price', 'basis']} label="가격 기준">
        <Input maxLength={200} placeholder="예: 84㎡ 공급금액 범위" />
      </Form.Item>
      <Row gutter={12}>
        <Col span={10}>
          <Form.Item name={['price', 'asOf']} label="가격 기준일">
            <Input type="date" />
          </Form.Item>
        </Col>
        <Col span={14}>
          <Form.Item name={['price', 'source']} label="가격 출처(자료 참조)">
            <Input maxLength={500} />
          </Form.Item>
        </Col>
      </Row>

      <Divider titlePlacement="start">소재·계약 근거</Divider>
      <Typography.Paragraph type="secondary" style={{ fontSize: 13 }}>
        근거는 문서 번호 같은 참조만 적어요. 비밀 링크·토큰·개인정보는 넣지 마세요.
      </Typography.Paragraph>
      <Row gutter={12}>
        <Col span={12}>
          <Form.Item name={['material', 'reference']} label="소재 참조">
            <Input maxLength={500} />
          </Form.Item>
        </Col>
        <Col span={12}>
          <Form.Item name={['material', 'rightsEvidence']} label="소재 사용권 근거">
            <Input maxLength={500} />
          </Form.Item>
        </Col>
      </Row>
      <Row gutter={12}>
        <Col span={12}>
          <Form.Item name={['contract', 'reference']} label="계약 참조">
            <Input maxLength={500} />
          </Form.Item>
        </Col>
        <Col span={12}>
          <Form.Item name={['contract', 'version']} label="계약 버전">
            <Input maxLength={100} />
          </Form.Item>
        </Col>
      </Row>
      <Row gutter={12}>
        <Col span={12}>
          <Form.Item name={['contract', 'startsAt']} label="계약 시작(서울 시각)">
            <Input type="datetime-local" />
          </Form.Item>
        </Col>
        <Col span={12}>
          <Form.Item name={['contract', 'endsAt']} label="계약 종료(서울 시각)">
            <Input type="datetime-local" />
          </Form.Item>
        </Col>
      </Row>
    </>
  );
}
