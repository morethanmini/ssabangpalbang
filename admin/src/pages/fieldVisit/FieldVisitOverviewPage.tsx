import { ReloadOutlined } from '@ant-design/icons';
import { useQuery } from '@tanstack/react-query';
import { Alert, Button, Card, DatePicker, Flex, Segmented, Spin, Tag, Typography } from 'antd';
import dayjs, { type Dayjs } from 'dayjs';
import { useEffect, useMemo, useState } from 'react';

import { isNotFoundError } from '@/api/apiErrors';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { loadFieldVisitOverview } from '@/features/fieldVisit/api';
import FieldVisitList from '@/features/fieldVisit/FieldVisitList';
import FieldVisitMapPanel from '@/features/fieldVisit/FieldVisitMapPanel';
import {
  buildMapModel,
  emptyMessage,
  filterItems,
  NO_SELECTION,
  reconcileSelection,
  selectApartment,
  selectStudy,
  sortItems,
  STATE_COLOR,
  STATE_LABEL,
  STATE_ORDER,
  type Selection,
} from '@/features/fieldVisit/overviewModel';
import type { VisitCounts, VisitState } from '@/features/fieldVisit/types';

type StateFilter = VisitState | 'ALL';

const STATE_FILTER_OPTIONS: { label: string; value: StateFilter }[] = [
  { label: '전체', value: 'ALL' },
  ...STATE_ORDER.map((state) => ({ label: STATE_LABEL[state], value: state as StateFilter })),
];

const COUNT_KEY: Record<VisitState, keyof VisitCounts> = {
  SCHEDULED: 'scheduled',
  IN_PROGRESS: 'inProgress',
  ENDED: 'ended',
  CANCELED: 'canceled',
};

/** 서버 조회 가능 범위(오늘 기준 ±366일)와 같게 날짜 선택을 막는다. */
function outOfRange(day: Dayjs) {
  return day.isAfter(dayjs().add(366, 'day')) || day.isBefore(dayjs().subtract(366, 'day'));
}

/** 관리자 당일 임장 현황(MENTOR-12). 읽기 전용이며 단지 중심점·상태 건수만 보여 준다. */
export function FieldVisitOverviewPage() {
  const [date, setDate] = useState<Dayjs>(() => dayjs());
  const [stateFilter, setStateFilter] = useState<StateFilter>('ALL');
  const [selection, setSelection] = useState<Selection>(NO_SELECTION);
  const dateText = date.format('YYYY-MM-DD');

  const query = useQuery({
    queryKey: ['admin', 'field-visits', 'overview', dateText],
    queryFn: ({ signal }) => loadFieldVisitOverview(dateText, signal),
    retry: false,
  });
  const overview = query.data;

  const visible = useMemo(
    () =>
      overview
        ? sortItems(
            filterItems(overview.items, { states: stateFilter === 'ALL' ? [] : [stateFilter] }),
          )
        : [],
    [overview, stateFilter],
  );
  const mapModel = useMemo(
    () => (overview ? buildMapModel(overview, visible) : { mapped: [], unmapped: [] }),
    [overview, visible],
  );

  useEffect(() => {
    setSelection((current) => reconcileSelection(current, visible));
  }, [visible]);

  return (
    <>
      <PageHeader
        title="임장 현황"
        description="하루 동안의 임장 일정을 단지 단위로 보여 줍니다. 참여자 개인 위치·이동 경로는 제공하지 않아요."
        extra={
          <Flex gap={8}>
            <DatePicker
              value={date}
              allowClear={false}
              onChange={(value) => value && setDate(value)}
              disabledDate={outOfRange}
            />
            <Button
              icon={<ReloadOutlined />}
              loading={query.isFetching}
              onClick={() => query.refetch()}
            >
              새로고침
            </Button>
          </Flex>
        }
      />
      {query.isLoading && <Spin style={{ display: 'block', margin: '48px auto' }} />}
      {query.isError &&
        (isNotFoundError(query.error) ? (
          <Alert
            type="info"
            showIcon
            message="임장 현황 기능이 아직 켜져 있지 않아요."
            description="서버에서 임장 현황 조회가 활성화되면 이 화면에서 볼 수 있어요."
          />
        ) : (
          <QueryErrorResult error={query.error} onRetry={() => query.refetch()} />
        ))}
      {overview && (
        <Flex vertical gap={16}>
          <Flex gap={8} wrap align="center">
            {STATE_ORDER.map((state) => (
              <Tag key={state} color={STATE_COLOR[state]}>
                {STATE_LABEL[state]} {overview.counts[COUNT_KEY[state]]}
              </Tag>
            ))}
            <Typography.Text type="secondary">{overview.date} 기준</Typography.Text>
          </Flex>
          <Segmented
            value={stateFilter}
            options={STATE_FILTER_OPTIONS}
            onChange={(value) => setStateFilter(value as StateFilter)}
          />
          {mapModel.unmapped.length > 0 && (
            <Alert
              type="warning"
              showIcon
              message={`좌표가 없어 지도에 표시하지 못한 단지 ${mapModel.unmapped.length}곳`}
              description={mapModel.unmapped
                .map((a) => `${a.apartmentName}(${a.total})`)
                .join(', ')}
            />
          )}
          <Flex gap={16} align="flex-start" wrap>
            <Card style={{ flex: '1 1 420px', minWidth: 320 }} styles={{ body: { padding: 8 } }}>
              <FieldVisitMapPanel
                markers={mapModel.mapped}
                selectedApartmentId={selection.apartmentId}
                onSelectApartment={(id) => setSelection((cur) => selectApartment(cur, id))}
                height={520}
              />
            </Card>
            <Card style={{ flex: '1 1 360px', minWidth: 320 }}>
              <FieldVisitList
                items={visible}
                selectedStudyId={selection.studyId}
                selectedApartmentId={selection.apartmentId}
                onSelectStudy={(id) => setSelection((cur) => selectStudy(cur, visible, id))}
                emptyText={emptyMessage(overview, visible) ?? undefined}
              />
            </Card>
          </Flex>
        </Flex>
      )}
    </>
  );
}
