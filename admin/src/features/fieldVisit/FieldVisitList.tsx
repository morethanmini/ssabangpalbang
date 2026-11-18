import { Empty, Tag, Typography } from 'antd';

import { BRAND } from '@/brand';

import { formatKstTime, itemTime, STATE_COLOR, STATE_LABEL } from './overviewModel';
import type { VisitItem } from './types';

export interface FieldVisitListProps {
  items: readonly VisitItem[];
  selectedStudyId: number | null;
  selectedApartmentId: number | null;
  onSelectStudy: (studyId: number) => void;
  /** 필터에 맞는 항목이 없을 때 보여 줄 문구 */
  emptyText?: string;
}

/** 당일 임장 목록. 참여자 정보는 인원 수만 보여 주고 개인 식별 정보는 받지도 않는다. */
export default function FieldVisitList({
  items,
  selectedStudyId,
  selectedApartmentId,
  onSelectStudy,
  emptyText = '임장 일정이 없어요.',
}: FieldVisitListProps) {
  if (items.length === 0)
    return <Empty description={emptyText} image={Empty.PRESENTED_IMAGE_SIMPLE} />;
  return (
    <ul style={{ listStyle: 'none', margin: 0, padding: 0 }}>
      {items.map((item) => {
        const selected = item.studyId === selectedStudyId;
        const sameApartment = item.apartmentId === selectedApartmentId;
        return (
          <li key={item.studyId}>
            <button
              type="button"
              aria-pressed={selected}
              onClick={() => onSelectStudy(item.studyId)}
              style={{
                width: '100%',
                textAlign: 'left',
                padding: '10px 12px',
                marginBottom: 6,
                cursor: 'pointer',
                borderRadius: 8,
                border: `1px solid ${selected ? BRAND.primary : BRAND.border}`,
                background: selected
                  ? BRAND.softGreen
                  : sameApartment
                    ? BRAND.screen
                    : BRAND.surface,
              }}
            >
              <div style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
                <Tag color={STATE_COLOR[item.state]} style={{ margin: 0 }}>
                  {STATE_LABEL[item.state]}
                </Tag>
                {item.startOverdue ? (
                  <Tag color="warning" style={{ margin: 0 }}>
                    시작 지연
                  </Tag>
                ) : null}
                <Typography.Text strong>{item.studyTitle}</Typography.Text>
              </div>
              <Typography.Text type="secondary">
                {item.apartmentName}
                {item.districtName ? ` · ${item.districtName}` : ''} ·{' '}
                {formatKstTime(itemTime(item))}
                {item.state === 'IN_PROGRESS' ? ` · 참여 ${item.activeParticipantCount}명` : ''}
              </Typography.Text>
            </button>
          </li>
        );
      })}
    </ul>
  );
}
