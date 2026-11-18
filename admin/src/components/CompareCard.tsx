import { Card } from 'antd';
import type { ReactNode } from 'react';

import { BRAND } from '@/brand';

export interface CompareRow {
  label: ReactNode;
  left: ReactNode;
  right: ReactNode;
  /** 두 값이 다르면 강조 */
  differs?: boolean;
}

/** 두 값 나란히 비교(입력값 ↔ 후보, 원문 ↔ 후보). 224·225·227 공용 */
export function CompareCard({
  leftTitle,
  rightTitle,
  rows,
  extra,
  title,
}: {
  leftTitle: ReactNode;
  rightTitle: ReactNode;
  rows: CompareRow[];
  extra?: ReactNode;
  title?: ReactNode;
}) {
  const cell = {
    padding: '8px 12px',
    borderBottom: `1px solid ${BRAND.divider}`,
    verticalAlign: 'top' as const,
  };
  return (
    <Card
      size="small"
      title={title}
      extra={extra}
      style={{ border: `1px solid ${BRAND.border}` }}
      styles={{ body: { padding: 0 } }}
    >
      <table style={{ width: '100%', borderCollapse: 'collapse', fontSize: 13 }}>
        <thead>
          <tr style={{ background: BRAND.softBackground, color: BRAND.label, textAlign: 'left' }}>
            <th style={{ ...cell, width: 110 }} />
            <th style={cell}>{leftTitle}</th>
            <th style={cell}>{rightTitle}</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row, index) => (
            <tr
              key={index}
              style={row.differs ? { background: BRAND.warningBackground } : undefined}
            >
              <td style={{ ...cell, color: BRAND.muted, fontWeight: 600 }}>{row.label}</td>
              <td style={{ ...cell, wordBreak: 'break-all' }}>{row.left}</td>
              <td style={{ ...cell, wordBreak: 'break-all' }}>{row.right}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  );
}
