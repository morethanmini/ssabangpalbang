import {
  Card,
  Col,
  Collapse,
  Flex,
  Form,
  Input,
  InputNumber,
  Row,
  Typography,
  type FormInstance,
  type FormRule,
} from 'antd';
import type { ReactNode } from 'react';

import { KakaoCoordinateMap } from '@/components/apartment/KakaoCoordinateMap';
import { BRAND } from '@/brand';

import { AddressGeocodeField } from './AddressGeocodeField';
import { LIMITS, validators, type ApartmentFormValues } from './apartmentForm';
import { PLACE_SEARCH_COPY } from './copy';

function rule<T>(check: (value: T) => string | null): FormRule {
  return {
    validator: (_rule, value: T) => {
      const error = check(value);
      return error ? Promise.reject(new Error(error)) : Promise.resolve();
    },
  };
}

const districtNameRule = rule(validators.regionName('시군구 이름'));
const dongNameRule = rule(validators.regionName('법정동 이름'));

const OPTIONAL_PANEL_KEY = 'optional';

/**
 * 수동 단지 등록·수정 공용 폼. 선택값(세대수·준공 연월·주차)은 비워 둘 수 있고, 비우면 null 로 보냅니다.
 * variant='standard'(기본, 수정 화면·지도 SDK 를 못 쓸 때 등록 화면): 위도·경도 입력칸과 좌표 지도(카카오, 키 없음·로드 실패면 Leaflet) 마커가 같은 폼 값을 봐서 서로 맞춰집니다.
 * variant='placeSearch'(등록 화면 카카오 지도 배치): 좌표 카드 대신 숨은 위도·경도 칸(검증 유지, 핀은 위 지도에서),
 * 선택 정보는 접은 "선택 항목"(펼침 상태는 부모가 제어), 주소·법정동코드 아래 안내 자리를 둡니다.
 */
export function ManualApartmentForm({
  form,
  initialValues,
  mode,
  reservedSourceNoteLength = 0,
  disabled,
  onValuesChange,
  children,
  variant = 'standard',
  optionalOpen,
  onOptionalOpenChange,
  addressNote,
  legalDongNote,
}: {
  form: FormInstance<ApartmentFormValues>;
  initialValues: ApartmentFormValues;
  mode: 'create' | 'edit';
  /** 중복 의심 확인 등록 때 서버가 sourceNote 끝에 덧붙일 글자 수 */
  reservedSourceNoteLength?: number;
  disabled?: boolean;
  onValuesChange?: (changed: Partial<ApartmentFormValues>, all: ApartmentFormValues) => void;
  children?: ReactNode;
  variant?: 'standard' | 'placeSearch';
  /** placeSearch: 선택 항목 펼침(부모 제어) */
  optionalOpen?: boolean;
  onOptionalOpenChange?: (open: boolean) => void;
  /** placeSearch: 주소 칸 아래 안내(지번 참고·도로명 없음) */
  addressNote?: ReactNode;
  /** placeSearch: 법정동코드 칸 아래 안내(법정동 못 찾음) */
  legalDongNote?: ReactNode;
}) {
  const placeSearch = variant === 'placeSearch';
  const latitude = Form.useWatch('latitude', form);
  const longitude = Form.useWatch('longitude', form);
  const sourceNoteMax = LIMITS.sourceNote - reservedSourceNoteLength;

  const setCoordinate = (lat: number, lng: number) => {
    form.setFieldsValue({ latitude: lat, longitude: lng });
    void form.validateFields(['latitude', 'longitude']).catch(() => undefined);
    onValuesChange?.({ latitude: lat, longitude: lng }, form.getFieldsValue(true));
  };

  const optionalFields = (
    <Row gutter={16}>
      <Col xs={24} md={8}>
        <Form.Item label="세대수" name="householdCount" rules={[rule(validators.householdCount)]}>
          <InputNumber style={{ width: '100%' }} min={1} precision={0} placeholder="모름" />
        </Form.Item>
      </Col>
      <Col xs={24} md={8}>
        <Form.Item
          label="준공 연월"
          name="completionYearMonth"
          rules={[rule(validators.completionYearMonth)]}
        >
          <Input placeholder="예: 2004-03" maxLength={7} />
        </Form.Item>
      </Col>
      <Col xs={24} md={8}>
        <Form.Item
          label="주차 대수"
          name="parkingSpaceCount"
          rules={[rule(validators.parkingSpaceCount)]}
        >
          <InputNumber style={{ width: '100%' }} min={0} precision={0} placeholder="모름" />
        </Form.Item>
      </Col>
    </Row>
  );

  const sourceNoteCard = (
    <Card title="등록 근거" variant="borderless" style={{ border: `1px solid ${BRAND.border}` }}>
      <Form.Item
        name="sourceNote"
        required
        rules={[
          {
            validator: (_, value: string) => {
              const error = validators.sourceNote(value, reservedSourceNoteLength);
              return error ? Promise.reject(new Error(error)) : Promise.resolve();
            },
          },
        ]}
        extra={
          mode === 'edit'
            ? '등록 때 붙은 [중복 확인] 줄도 함께 저장돼요. 지우지 않는 것을 권해요.'
            : reservedSourceNoteLength > 0
              ? `중복 의심 후보를 별개로 확인하고 등록하면 서버가 확인 기록(${reservedSourceNoteLength}자)을 덧붙여요. 등록 근거는 ${sourceNoteMax}자까지 쓸 수 있어요.`
              : 'K-apt 동기화로 들어오지 않은 이유, 확인한 자료(분양 공고·현장 확인 등)를 적어 주세요.'
        }
      >
        <Input.TextArea
          rows={4}
          showCount
          maxLength={LIMITS.sourceNote}
          placeholder="예: 2025년 준공 신축, 분양 공고로 확인"
        />
      </Form.Item>
    </Card>
  );

  return (
    <Form<ApartmentFormValues>
      form={form}
      layout="vertical"
      initialValues={initialValues}
      disabled={disabled}
      onValuesChange={onValuesChange}
      requiredMark
      // Enter 로 폼이 제출되지 않게(등록·저장은 버튼 처리기에서만)
      onFinish={() => undefined}
    >
      <Flex vertical gap={16}>
        <Card
          title="단지 기본 정보"
          variant="borderless"
          style={{ border: `1px solid ${BRAND.border}` }}
        >
          <Form.Item label="단지명" name="name" required rules={[rule(validators.name)]}>
            <Input placeholder="예: 역삼미등록빌" maxLength={LIMITS.name} showCount />
          </Form.Item>
          <AddressGeocodeField disabled={disabled} />
          {placeSearch && addressNote}
          <Row gutter={16} style={{ marginTop: 16 }}>
            <Col xs={24} md={8}>
              <Form.Item
                label="법정동코드"
                name="legalDongCode"
                required
                rules={[rule(validators.legalDongCode)]}
                extra={
                  placeSearch
                    ? (legalDongNote ?? '숫자 10자리. 지도·주소 검색 결과를 고르면 채워져요.')
                    : '숫자 10자리. 주소 검색 결과를 고르면 채워져요.'
                }
              >
                <Input placeholder="예: 1168010100" maxLength={10} inputMode="numeric" />
              </Form.Item>
            </Col>
            <Col xs={24} md={8}>
              <Form.Item
                label="시군구 이름"
                name="districtName"
                required
                rules={[districtNameRule]}
              >
                <Input placeholder="예: 강남구" maxLength={LIMITS.regionName} />
              </Form.Item>
            </Col>
            <Col xs={24} md={8}>
              <Form.Item
                label="법정동 이름"
                name="dongName"
                required
                rules={[dongNameRule]}
                extra="주소 검색 결과로 추정해 채워요. 다르면 고쳐 주세요."
              >
                <Input placeholder="예: 역삼동" maxLength={LIMITS.regionName} />
              </Form.Item>
            </Col>
          </Row>
        </Card>

        {placeSearch ? (
          <>
            {/* 좌표는 위 지도 핀으로 정하고, 칸은 숨긴 채 검증·등록 게이트만 그대로 씁니다. */}
            <Form.Item name="latitude" hidden rules={[rule(validators.latitude)]}>
              <InputNumber />
            </Form.Item>
            <Form.Item name="longitude" hidden rules={[rule(validators.longitude)]}>
              <InputNumber />
            </Form.Item>
          </>
        ) : (
          <Card title="좌표" variant="borderless" style={{ border: `1px solid ${BRAND.border}` }}>
            <Row gutter={16}>
              <Col xs={24} md={12}>
                <Form.Item
                  label={`위도 (${LIMITS.latitude.min.toFixed(1)}~${LIMITS.latitude.max})`}
                  name="latitude"
                  required
                  rules={[rule(validators.latitude)]}
                >
                  <InputNumber
                    style={{ width: '100%' }}
                    step={0.000001}
                    placeholder="예: 37.500123"
                  />
                </Form.Item>
              </Col>
              <Col xs={24} md={12}>
                <Form.Item
                  label={`경도 (${LIMITS.longitude.min}~${LIMITS.longitude.max})`}
                  name="longitude"
                  required
                  rules={[rule(validators.longitude)]}
                >
                  <InputNumber
                    style={{ width: '100%' }}
                    step={0.000001}
                    placeholder="예: 127.036123"
                  />
                </Form.Item>
              </Col>
            </Row>
            <KakaoCoordinateMap
              latitude={latitude}
              longitude={longitude}
              onChange={disabled ? undefined : setCoordinate}
              readOnly={disabled}
            />
          </Card>
        )}

        {placeSearch ? (
          <>
            {sourceNoteCard}
            <Collapse
              activeKey={optionalOpen ? [OPTIONAL_PANEL_KEY] : []}
              onChange={(keys) =>
                onOptionalOpenChange?.(
                  (Array.isArray(keys) ? keys : [keys]).includes(OPTIONAL_PANEL_KEY),
                )
              }
              items={[
                {
                  key: OPTIONAL_PANEL_KEY,
                  label: PLACE_SEARCH_COPY.optionalTitle,
                  forceRender: true,
                  children: optionalFields,
                },
              ]}
              style={{ background: BRAND.surface, border: `1px solid ${BRAND.border}` }}
            />
          </>
        ) : (
          <>
            <Card
              title="선택 정보"
              extra={
                <Typography.Text style={{ color: BRAND.muted }}>
                  모르면 비워 두세요(“모름”으로 저장)
                </Typography.Text>
              }
              variant="borderless"
              style={{ border: `1px solid ${BRAND.border}` }}
            >
              {optionalFields}
            </Card>
            {sourceNoteCard}
          </>
        )}
        {children}
      </Flex>
    </Form>
  );
}
