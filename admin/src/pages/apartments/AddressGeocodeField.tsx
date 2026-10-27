import { SearchOutlined } from '@ant-design/icons';
import { useMutation } from '@tanstack/react-query';
import { Alert, Button, Flex, Form, Input, Space, Tag, Typography } from 'antd';
import { useState } from 'react';

import { geocodeAddress, type GeocodeCandidate } from '@/api/apartments';
import { describeApiError, hasErrorCode, toFormFieldErrors } from '@/api/apiErrors';
import { BRAND } from '@/brand';

import { LIMITS, normalizeAddress, validators, type ApartmentFormValues } from './apartmentForm';
import { GEOCODE_COPY } from './copy';
import { deriveRegionNames, pickCandidateAddress } from './regionNames';

/**
 * 주소 입력 + "주소 검색"(POST …/geocode, 후보 최대 5건). 후보를 고르면 주소(도로명 우선)·법정동코드·좌표·
 * 시군구/법정동 이름을 폼에 미리 채웁니다(모두 고칠 수 있음). 주소 검색 장애(503)면 입력을 유지한 채 다시 시도할 수 있습니다.
 */
export function AddressGeocodeField({ disabled }: { disabled?: boolean }) {
  const form = Form.useFormInstance<ApartmentFormValues>();
  const [candidates, setCandidates] = useState<GeocodeCandidate[] | null>(null);
  const [picked, setPicked] = useState<number | null>(null);

  const geocode = useMutation({
    mutationFn: (address: string) => geocodeAddress(address),
    onSuccess: (data) => {
      setCandidates(data.candidates);
      setPicked(null);
    },
    onError: (error) => {
      setCandidates(null);
      const fields = toFormFieldErrors(error, ['address']);
      if (fields.length > 0) form.setFields([{ name: 'address', errors: fields[0].errors }]);
    },
  });

  const search = () => {
    if (geocode.isPending) return;
    const address = normalizeAddress(form.getFieldValue('address'));
    const error = validators.address(address);
    if (error) {
      form.setFields([{ name: 'address', errors: [error] }]);
      return;
    }
    geocode.mutate(address);
  };

  const pick = (candidate: GeocodeCandidate, index: number) => {
    const { districtName, dongName } = deriveRegionNames(candidate);
    const current = form.getFieldsValue([
      'districtName',
      'dongName',
    ]) as Partial<ApartmentFormValues>;
    form.setFieldsValue({
      address: pickCandidateAddress(candidate),
      legalDongCode: candidate.legalDongCode ?? '',
      latitude: candidate.latitude,
      longitude: candidate.longitude,
      districtName: districtName ?? current.districtName ?? '',
      dongName: dongName ?? current.dongName ?? '',
    });
    void form
      .validateFields([
        'address',
        'legalDongCode',
        'latitude',
        'longitude',
        'districtName',
        'dongName',
      ])
      .catch(() => undefined);
    setPicked(index);
  };

  const unavailable = hasErrorCode(geocode.error, 'APARTMENT_GEOCODING_UNAVAILABLE');

  return (
    <Flex vertical gap={8}>
      <Form.Item
        label="주소"
        required
        style={{ marginBottom: 0 }}
        extra="도로명 주소를 권해요(중복 확인이 도로명 기준으로 기존 단지를 찾아요)."
      >
        <Space.Compact style={{ width: '100%' }}>
          <Form.Item
            name="address"
            noStyle
            rules={[{ validator: (_, value) => promise(validators.address(value)) }]}
          >
            <Input
              placeholder="예: 서울 강남구 역삼로 314"
              maxLength={LIMITS.address}
              disabled={disabled}
              onPressEnter={(event) => {
                event.preventDefault();
                search();
              }}
            />
          </Form.Item>
          <Button
            icon={<SearchOutlined />}
            loading={geocode.isPending}
            disabled={disabled}
            onClick={search}
          >
            주소 검색
          </Button>
        </Space.Compact>
      </Form.Item>

      {geocode.isError && !toFormFieldErrors(geocode.error, ['address']).length && (
        <Alert
          type="error"
          showIcon
          title={unavailable ? GEOCODE_COPY.unavailable : describeApiError(geocode.error)}
          description={unavailable ? GEOCODE_COPY.unavailableRegister : undefined}
          action={
            <Button size="small" onClick={search} loading={geocode.isPending}>
              다시 시도
            </Button>
          }
        />
      )}

      {candidates && candidates.length === 0 && (
        <Alert type="info" showIcon title={GEOCODE_COPY.empty} />
      )}

      {candidates && candidates.length > 0 && (
        <Flex
          vertical
          style={{ border: `1px solid ${BRAND.border}`, borderRadius: 12, overflow: 'hidden' }}
        >
          <Typography.Text strong style={{ padding: '8px 12px', background: BRAND.softBackground }}>
            주소 검색 결과 {candidates.length}건 — 하나를 골라 주세요
          </Typography.Text>
          {candidates.map((candidate, index) => (
            <Flex
              key={`${candidate.roadAddress}-${candidate.jibunAddress}-${index}`}
              align="center"
              justify="space-between"
              gap={12}
              style={{
                padding: '8px 12px',
                borderTop: `1px solid ${BRAND.divider}`,
                background: picked === index ? BRAND.softGreen : BRAND.surface,
              }}
            >
              <Flex vertical gap={2} style={{ minWidth: 0 }}>
                <Typography.Text>
                  <Tag>도로명</Tag>
                  {candidate.roadAddress ?? '없음'}
                </Typography.Text>
                <Typography.Text style={{ color: BRAND.label }}>
                  <Tag>지번</Tag>
                  {candidate.jibunAddress ?? '없음'}
                </Typography.Text>
                <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
                  법정동코드 {candidate.legalDongCode ?? '없음'} · 위도 {candidate.latitude} · 경도{' '}
                  {candidate.longitude}
                </Typography.Text>
              </Flex>
              <Button
                size="small"
                type={picked === index ? 'primary' : 'default'}
                disabled={disabled}
                onClick={() => pick(candidate, index)}
              >
                {picked === index ? '선택됨' : '이 주소 사용'}
              </Button>
            </Flex>
          ))}
        </Flex>
      )}
    </Flex>
  );
}

function promise(error: string | null) {
  return error ? Promise.reject(new Error(error)) : Promise.resolve();
}
