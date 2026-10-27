import { AutoComplete, Flex, Form, Radio, Typography } from 'antd';

import { BRAND } from '@/brand';
import { formatNumber } from '@/utils/format';

import { LINK_COPY } from './copy';
import { dongOptions } from './groupSummary';
import { APT_DONG_MAX, scopeError, type LinkScope } from './linkForm';

/** 범위 칸 오류 문구(서버 오류가 있으면 그것을 먼저) */
export function scopeFieldError(
  scope: LinkScope | null,
  serverError: string | null | undefined,
  show: boolean,
): string | null {
  if (serverError) return serverError;
  if (!show) return null;
  const error = scopeError(scope);
  if (error === 'aptDong') return LINK_COPY.dongRequired;
  if (error === 'aptDongTooLong') return LINK_COPY.dongTooLong;
  return null;
}

/**
 * 적용·제외 범위: "단지 전체" / "특정 동"(+동). 둘 다 선택 안 된 상태로 시작하고, 동 미입력을 단지 전체로 바꾸지 않습니다.
 * 동 선택지 = 묶음 countsByDong 키(빈 키 제외, 건수 표시) + 자유 입력(≤30자).
 */
export function ScopeFields({
  scope,
  onChange,
  countsByDong,
  disabled,
  dongError,
  label = LINK_COPY.scopeLabel,
}: {
  scope: LinkScope | null;
  onChange: (scope: LinkScope | null) => void;
  countsByDong: Record<string, number>;
  disabled?: boolean;
  dongError: string | null;
  label?: string;
}) {
  const options = dongOptions(countsByDong).map((dong) => ({
    value: dong,
    label: `${dong} (미매칭 ${formatNumber(countsByDong[dong] ?? 0)}건)`,
  }));
  return (
    <Flex vertical gap={8}>
      <Typography.Text strong style={{ color: BRAND.label }}>
        {label}
      </Typography.Text>
      <Radio.Group
        value={scope?.kind ?? null}
        disabled={disabled}
        onChange={(event) =>
          onChange(
            event.target.value === 'COMPLEX'
              ? { kind: 'COMPLEX' }
              : { kind: 'DONG', aptDong: scope?.kind === 'DONG' ? scope.aptDong : '' },
          )
        }
        options={[
          { value: 'COMPLEX', label: LINK_COPY.scopeComplex },
          { value: 'DONG', label: LINK_COPY.scopeDong },
        ]}
      />
      {scope === null && (
        <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
          {LINK_COPY.scopeRequired}
        </Typography.Text>
      )}
      {scope?.kind === 'DONG' && (
        <Form.Item
          label="동"
          required
          validateStatus={dongError ? 'error' : undefined}
          help={dongError ?? undefined}
          style={{ marginBottom: 0, maxWidth: 360 }}
        >
          <AutoComplete
            value={scope.aptDong}
            disabled={disabled}
            maxLength={APT_DONG_MAX}
            placeholder={LINK_COPY.dongPlaceholder}
            options={options}
            onChange={(value: string) => onChange({ kind: 'DONG', aptDong: value ?? '' })}
            allowClear
          />
        </Form.Item>
      )}
    </Flex>
  );
}
