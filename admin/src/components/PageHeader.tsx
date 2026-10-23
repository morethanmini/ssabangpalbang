import { Flex, Typography } from 'antd';
import type { ReactNode } from 'react';

import { BRAND } from '@/brand';

/**
 * 화면 맨 위 큰 제목. 앱 탭 화면 제목(Noto Sans KR Black, 자간 좁게)과 같은 모양입니다.
 * 각 관리 화면은 본문 첫 줄에 이걸 두고, 오른쪽 버튼(등록 등)은 extra 에 넣습니다.
 */
export function PageHeader({
  title,
  description,
  extra,
}: {
  title: ReactNode;
  description?: ReactNode;
  extra?: ReactNode;
}) {
  return (
    <Flex align="flex-end" justify="space-between" gap={16} style={{ marginBottom: 20 }}>
      <div>
        <h1 className="display-title" style={{ margin: 0, fontSize: 27, lineHeight: '34px' }}>
          {title}
        </h1>
        {description && (
          <Typography.Paragraph style={{ margin: '6px 0 0', color: BRAND.muted }}>
            {description}
          </Typography.Paragraph>
        )}
      </div>
      {extra}
    </Flex>
  );
}
