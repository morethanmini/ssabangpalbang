import { Alert, Flex, Tag, Typography } from 'antd';

import { BRAND } from '@/brand';

export interface ServerWarning {
  code: string;
  message: string;
}

/**
 * 서버 경고 목록. 본문은 서버 message 를 그대로 보여 주고, 코드는 라벨(있으면)과 작은 태그로만 씁니다.
 * emphasize 에 든 코드는 오류 톤으로 강조합니다.
 */
export function ServerWarningList({
  warnings,
  labels = {},
  emphasize = [],
}: {
  warnings: readonly ServerWarning[];
  labels?: Record<string, string>;
  emphasize?: readonly string[];
}) {
  if (warnings.length === 0) return null;
  return (
    <Flex vertical gap={8}>
      {warnings.map((warning, index) => {
        const strong = emphasize.includes(warning.code);
        return (
          <Alert
            key={`${warning.code}-${index}`}
            type={strong ? 'error' : 'warning'}
            showIcon
            title={
              <Flex align="center" gap={8} wrap>
                <Typography.Text strong={strong}>{labels[warning.code] ?? '주의'}</Typography.Text>
                <Tag style={{ fontSize: 11, color: BRAND.muted, background: BRAND.softBackground }}>
                  {warning.code}
                </Tag>
              </Flex>
            }
            description={warning.message}
          />
        );
      })}
    </Flex>
  );
}
