import { Flex, Tag, Tooltip, Typography } from 'antd';
import type { ReactNode } from 'react';

import { BRAND } from '@/brand';

import {
  MATCH_METHOD_LABELS,
  PRIORITY_MATCH_METHODS,
  RELINK_STATUS_LABELS,
  REVIEW_STATUS_LABELS,
  WARNING_DESCRIPTIONS,
  WARNING_SHORT_LABELS,
  labelOf,
} from './labels';

/** 검수·재연결 화면 공용 태그(색은 BRAND 에서만) */
const TONES = {
  success: { color: BRAND.primary, background: BRAND.softGreen },
  warning: { color: BRAND.warning, background: BRAND.warningBackground },
  error: { color: BRAND.error, background: BRAND.errorBackground },
  info: { color: BRAND.info, background: BRAND.infoBackground },
  neutral: { color: BRAND.label, background: BRAND.softBackground },
} as const;

type Tone = keyof typeof TONES;

export function ToneTag({ tone, children }: { tone: Tone; children: ReactNode }) {
  return (
    <Tag
      variant="filled"
      style={{ ...TONES[tone], fontWeight: 600, marginInlineEnd: 0, whiteSpace: 'nowrap' }}
    >
      {children}
    </Tag>
  );
}

const REVIEW_TONES: Record<string, Tone> = {
  UNREVIEWED: 'neutral',
  CONFIRMED: 'success',
  ON_HOLD: 'info',
  STALE: 'warning',
};

export function ReviewStatusTag({ status }: { status: string }) {
  return (
    <ToneTag tone={REVIEW_TONES[status] ?? 'neutral'}>
      {labelOf(REVIEW_STATUS_LABELS, status)}
    </ToneTag>
  );
}

/** 서버 경고 → "확인 필요" 태그(합계 없음). 같은 주소 후보 여러 개는 의심 연결 배지로 강조 */
export function WarningTags({ warnings }: { warnings: readonly string[] }) {
  if (warnings.length === 0)
    return <Typography.Text style={{ color: BRAND.muted }}>—</Typography.Text>;
  return (
    <Flex gap={4} wrap>
      {warnings.map((code) => (
        <Tooltip key={code} title={WARNING_DESCRIPTIONS[code]}>
          <span>
            <ToneTag tone={code === 'MULTIPLE_ROAD_CANDIDATES' ? 'error' : 'warning'}>
              {labelOf(WARNING_SHORT_LABELS, code)}
            </ToneTag>
          </span>
        </Tooltip>
      ))}
    </Flex>
  );
}

/** 매칭 방식 태그. 부분일치(v1)·이름 일치는 우선 확인 대상으로 색을 둡니다 */
export function MatchMethodTags({ methods }: { methods: readonly string[] }) {
  if (methods.length === 0)
    return <Typography.Text style={{ color: BRAND.muted }}>—</Typography.Text>;
  return (
    <Flex gap={4} wrap>
      {methods.map((method) => (
        <ToneTag
          key={method}
          tone={
            method === 'NAME_PARTIAL'
              ? 'warning'
              : PRIORITY_MATCH_METHODS.includes(method)
                ? 'info'
                : 'neutral'
          }
        >
          {labelOf(MATCH_METHOD_LABELS, method)}
        </ToneTag>
      ))}
    </Flex>
  );
}

const RELINK_STATUS_TONES: Record<string, Tone> = {
  RUNNING: 'info',
  SUCCEEDED: 'success',
  PARTIAL: 'warning',
  FAILED: 'error',
};

export function RelinkStatusTag({ status }: { status: string }) {
  return (
    <ToneTag tone={RELINK_STATUS_TONES[status] ?? 'neutral'}>
      {labelOf(RELINK_STATUS_LABELS, status)}
    </ToneTag>
  );
}
