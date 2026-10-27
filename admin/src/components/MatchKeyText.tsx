import { Tooltip } from 'antd';
import type { ReactNode } from 'react';

import { BRAND } from '@/brand';

export type MatchKeyTone = 'same' | 'different';

/**
 * 매칭 기준 값 글자. same → BRAND.primary, different → BRAND.error 글자색만 바꾸고(아이콘·배지 없음)
 * 툴팁에 원래 값을 보여 줍니다. tone 이 없으면 색·툴팁 없이 글자만(옛 응답·비교 불가).
 */
export function MatchKeyText({
  tone,
  tooltip,
  children,
}: {
  tone?: MatchKeyTone;
  /** '\n' 으로 줄바꿈 */
  tooltip?: string;
  children: ReactNode;
}) {
  if (!tone) return <>{children}</>;
  const text = (
    <span style={{ color: tone === 'same' ? BRAND.primary : BRAND.error, cursor: 'help' }}>
      {children}
    </span>
  );
  if (!tooltip) return text;
  return (
    <Tooltip title={<span style={{ whiteSpace: 'pre-line' }}>{tooltip}</span>}>{text}</Tooltip>
  );
}

/** 순수 행 데이터(keyTone·툴팁 포함) → CompareCard 행 */
export function toCompareCardRows(
  rows: readonly {
    label: string;
    left: string;
    right: string;
    differs: boolean;
    keyTone?: MatchKeyTone;
    leftTooltip?: string;
    rightTooltip?: string;
  }[],
) {
  return rows.map((row) => ({
    label: row.label,
    differs: row.differs,
    left: (
      <MatchKeyText tone={row.keyTone} tooltip={row.leftTooltip}>
        {row.left}
      </MatchKeyText>
    ),
    right: (
      <MatchKeyText tone={row.keyTone} tooltip={row.rightTooltip}>
        {row.right}
      </MatchKeyText>
    ),
  }));
}
