import { Descriptions, Flex } from 'antd';

import type { RelinkCounts } from '@/api/relinks';
import { EMPTY_LABEL, formatNumber } from '@/utils/format';

import { ApartmentIdLabel } from './ApartmentIdLabel';

/** 재연결 실행·재시도·이력의 건수(재시도면 누적). 빈 건수는 0·null 로 옵니다. */
export function RelinkCountsTable({ counts }: { counts: RelinkCounts }) {
  const recovery = counts.recovery;
  const recoveredTo = counts.recoveredTo ?? [];
  const n = (value: number | null | undefined) => `${formatNumber(value ?? 0)}건`;
  return (
    <Descriptions
      size="small"
      bordered
      column={{ xs: 1, md: 2, xl: 3 }}
      items={[
        { key: 'scanned', label: '판정한 거래', children: n(counts.scanned) },
        { key: 'relinked', label: '옮김', children: n(counts.relinked) },
        { key: 'unchanged', label: '그대로', children: n(counts.unchanged) },
        { key: 'detached', label: '미매칭(결손)으로 이동', children: n(counts.detached) },
        { key: 'skipped', label: '원문 없어 건너뜀', children: n(counts.skippedNoSource) },
        { key: 'ruleDetached', label: '규칙 해제로 떼어냄', children: n(counts.ruleDetached) },
        {
          key: 'recovery',
          label: '결손 복구',
          span: 'filled',
          children: recovery
            ? `대상 ${formatNumber(recovery.targeted)} · 연결 ${formatNumber(recovery.resolved)} · 여전히 미매칭 ${formatNumber(recovery.stillFailed)} · 제외 ${formatNumber(recovery.excluded)} · 건너뜀 ${formatNumber(recovery.skipped)} · 오류 ${formatNumber(recovery.failedWithError)}`
            : EMPTY_LABEL,
        },
        {
          key: 'recoveredTo',
          label: '다시 붙은 곳',
          span: 'filled',
          children:
            recoveredTo.length === 0 ? (
              EMPTY_LABEL
            ) : (
              <Flex vertical gap={2}>
                {recoveredTo.map((item) => (
                  <span key={item.apartmentId}>
                    <ApartmentIdLabel id={item.apartmentId} /> {formatNumber(item.count)}건
                  </span>
                ))}
              </Flex>
            ),
        },
      ]}
    />
  );
}
