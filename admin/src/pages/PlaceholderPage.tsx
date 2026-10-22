import { ToolOutlined } from '@ant-design/icons';
import { Flex, Typography } from 'antd';

import { BRAND, SOFT_SHADOW } from '@/brand';
import { PageHeader } from '@/components/PageHeader';

/**
 * 담당자가 아직 화면을 만들기 전 메뉴 자리. 실제 화면으로 바꿀 때 routes.tsx 의 element 만 교체합니다.
 * 운영 데이터를 보여 주는 척하지 않도록 "준비 중"임을 분명히 표시합니다.
 */
export function PlaceholderPage({
  title,
  owner,
  issue,
}: {
  title: string;
  owner: string;
  issue: string;
}) {
  return (
    <>
      <PageHeader title={title} />
      <Flex
        vertical
        align="center"
        gap={12}
        style={{
          background: BRAND.surface,
          borderRadius: 24,
          boxShadow: SOFT_SHADOW,
          padding: '64px 24px',
          textAlign: 'center',
        }}
      >
        <Flex
          align="center"
          justify="center"
          style={{
            width: 64,
            height: 64,
            borderRadius: 20,
            background: BRAND.softGreen,
            color: BRAND.primary,
            fontSize: 28,
          }}
        >
          <ToolOutlined />
        </Flex>
        <Typography.Title level={4} style={{ margin: '8px 0 0', color: BRAND.darkGreen }}>
          아직 준비 중인 화면이에요
        </Typography.Title>
        <span
          style={{
            fontSize: 13,
            fontWeight: 600,
            color: BRAND.primary,
            background: BRAND.mint,
            borderRadius: 999,
            padding: '4px 12px',
          }}
        >
          담당 {owner} · {issue}
        </span>
      </Flex>
    </>
  );
}
