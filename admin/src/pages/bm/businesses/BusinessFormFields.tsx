import { Form, Input, Select } from 'antd';

import { BUSINESS_TYPE_LABELS, PHONE_PATTERN, normalizeRegistrationNumber } from './businessModel';

const TYPE_OPTIONS = Object.entries(BUSINESS_TYPE_LABELS).map(([value, label]) => ({
  value,
  label,
}));

/** 등록·수정 공용 입력칸. 서버 BusinessDetails 검증과 같은 기준으로 먼저 막습니다. */
export function BusinessFormFields() {
  return (
    <>
      <Form.Item
        name="businessType"
        label="유형"
        rules={[{ required: true, message: '유형을 골라 주세요.' }]}
      >
        <Select options={TYPE_OPTIONS} placeholder="유형 선택" />
      </Form.Item>
      <Form.Item
        name="businessName"
        label="상호"
        rules={[{ required: true, whitespace: true, message: '상호를 넣어 주세요.' }]}
      >
        <Input maxLength={150} />
      </Form.Item>
      <Form.Item
        name="businessRegistrationNumber"
        label="사업자등록번호(선택)"
        extra="숫자 10자리. 실제 사업자 여부를 확인하지는 않아요."
        rules={[
          {
            validator: (_, value?: string) => {
              const digits = normalizeRegistrationNumber(value);
              return digits === null || /^[0-9]{10}$/.test(digits)
                ? Promise.resolve()
                : Promise.reject(new Error('숫자 10자리로 넣어 주세요.'));
            },
          },
        ]}
      >
        <Input maxLength={14} placeholder="123-45-67890" />
      </Form.Item>
      <Form.Item
        name="contactName"
        label="담당자"
        rules={[{ required: true, whitespace: true, message: '담당자 이름을 넣어 주세요.' }]}
      >
        <Input maxLength={100} />
      </Form.Item>
      <Form.Item
        name="contactPhone"
        label="연락처"
        rules={[
          { required: true, whitespace: true, message: '연락처를 넣어 주세요.' },
          {
            validator: (_, value?: string) =>
              !value?.trim() || PHONE_PATTERN.test(value.trim())
                ? Promise.resolve()
                : Promise.reject(new Error('전화번호 형식을 확인해 주세요.')),
          },
        ]}
      >
        <Input maxLength={30} placeholder="010-1234-5678" />
      </Form.Item>
      <Form.Item
        name="contactEmail"
        label="이메일(선택)"
        rules={[{ type: 'email', message: '이메일 형식을 확인해 주세요.' }]}
      >
        <Input maxLength={254} />
      </Form.Item>
    </>
  );
}
