import { PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { useQueries } from '@tanstack/react-query';
import { Alert, Button, Flex, Spin, Table, Typography, type TableColumnsType } from 'antd';
import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';

import { isNotFoundError } from '@/api/apiErrors';
import {
  apartmentKeys,
  getApartment,
  type AdminApartmentDetail,
  type ApartmentSource,
} from '@/api/apartments';
import type { GapRecommendationRepresentative, TransactionGapGroup } from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { ApartmentSearchSelect } from '@/components/apartment/ApartmentSearchSelect';
import { ApartmentSourceTag } from '@/components/apartment/ApartmentSourceTag';
import { CoordinateMap } from '@/components/apartment/CoordinateMap';
import { MatchKeyText } from '@/components/MatchKeyText';
import { COMPLETION_YEAR_LABEL, KEY_FIELD_LABELS } from '@/pages/transactions/matchKeyCompare';
import { ToneTag } from '@/pages/transactions/matches/LinkTags';
import { EMPTY_LABEL } from '@/utils/format';

import { COMPARE_COPY, RECOMMEND_COPY, distanceTag, kaptLoadFailedInline } from './copy';
import {
  candidateCompareRows,
  collectCandidates,
  sourceCompareValues,
  summaryFromGroup,
  type CandidateEntry,
} from './groupSummary';
import { CANDIDATE_ORIGIN_LABELS } from './labels';
import { SectionCard } from './parts';
import {
  buildingNameText,
  canForceRefresh,
  evidenceTags,
  recommendationNotes,
  recommendationNotice,
  representativeText,
  type RecommendationNotice,
} from './recommendation';
import type { GapRecommendationApi } from './useGapRecommendation';

/** 후보 상세는 최대 5개만 부르고 나머지는 거리 추천 응답 값(단지명·주소)만 둡니다(227 과 같은 기준). */
const MAX_CANDIDATE_DETAILS = 5;

/** 다른 단지 찾기 결과는 한 번에 5개만 보이고 나머지는 스크롤 */
const SEARCH_VISIBLE_COUNT = 5;

/** 두 표(현재·추천)의 열이 맞도록 같은 최소 너비. 좁은 화면에서는 가로 스크롤 */
const COMPARE_TABLE_MIN_WIDTH = 1320;

const KNOWN_SOURCES: readonly string[] = ['KAPT', 'MANUAL'] satisfies ApartmentSource[];

/** 표 한 칸: 글자 + 매칭 기준 값이면 초록/빨강 글자색·툴팁 */
type Cell = ReactNode;

interface CompareTableRow {
  key: string;
  order: ReactNode;
  name: Cell;
  roadAddress: Cell;
  legalDong: Cell;
  year: Cell;
  household: Cell;
  distance: Cell;
  evidence: Cell;
  source: Cell;
  action: Cell;
  selected: boolean;
}

const COLUMNS: TableColumnsType<CompareTableRow> = [
  { title: '순서', dataIndex: 'order', width: 64, align: 'center' },
  { title: KEY_FIELD_LABELS.name, dataIndex: 'name' },
  { title: KEY_FIELD_LABELS.roadAddress, dataIndex: 'roadAddress' },
  { title: KEY_FIELD_LABELS.legalDong, dataIndex: 'legalDong', width: 200 },
  { title: COMPLETION_YEAR_LABEL, dataIndex: 'year', width: 100, align: 'center' },
  { title: '세대수', dataIndex: 'household', width: 90, align: 'center' },
  { title: COMPARE_COPY.distanceColumn, dataIndex: 'distance', width: 80, align: 'center' },
  { title: COMPARE_COPY.evidenceColumn, dataIndex: 'evidence', width: 240 },
  { title: '출처', dataIndex: 'source', width: 100, align: 'center' },
  { title: '', dataIndex: 'action', width: 130, align: 'center' },
];

/**
 * 추천 후보: 위에 "현재 아파트"(원문) 한 줄, 아래 추천 아파트 표(같은 열). 후보 = 거리 추천(최대 3, 서버 rank 순)·검색 선택·
 * 방금 등록(Q4-B 완전 대체, collectCandidates 순서, 같은 id 는 한 줄). 표 위에 대표 주소 줄·카카오 건물명(참고)·상태 안내를 두고,
 * 거리 추천 행은 "거리"·"근거"(태그) 열을 채웁니다. 단지명·도로명 주소·법정동은 원래 값을 보여 주고, 원문과 정제 값이 같으면 초록,
 * 다르면 빨강 글자(툴팁에 비교한 정제 값). 고른 대상만 표 아래 지도를 보여 줍니다.
 */
export function CandidateComparePanel({
  group,
  targetId,
  onSelectTarget,
  searchedId,
  onSearchSelect,
  registeredId,
  recommendation,
  kaptLoadFailed,
  onRegister,
  disabled,
}: {
  group: TransactionGapGroup;
  targetId: number | null;
  onSelectTarget: (id: number) => void;
  searchedId: number | null;
  onSearchSelect: (id: number | null) => void;
  registeredId: number | null;
  recommendation: GapRecommendationApi;
  kaptLoadFailed: boolean;
  onRegister: () => void;
  disabled: boolean;
}) {
  const summary = summaryFromGroup(group);
  const recommendationState = recommendation.state;
  const recommended = recommendationState.data;
  const notice = recommendationNotice(recommendationState);
  const notes = recommendationNotes(recommendationState);
  const representative = recommended?.representative ?? null;
  const representativeLine = recommended
    ? (representativeText(representative) ?? RECOMMEND_COPY.noRepresentative)
    : null;
  const buildingName = buildingNameText(recommended);
  const geocoding = recommendationState.geocoding;
  const waiting = notice?.tone === 'loading';

  const entries = collectCandidates({
    group,
    geo: recommended?.candidates ?? [],
    searchedId,
    registeredId,
  });
  const geoCount = entries.filter((entry) => entry.origins.includes('GEO')).length;
  // 고른 대상·방금 등록·검색 선택은 상세를 꼭 불러오도록 앞쪽에 둡니다(표 순서는 그대로).
  const priority = [targetId, registeredId, searchedId].filter((id): id is number => id !== null);
  const detailIds = [...new Set([...priority, ...entries.map((entry) => entry.apartmentId)])].slice(
    0,
    MAX_CANDIDATE_DETAILS,
  );
  const details = useQueries({
    queries: detailIds.map((id) => ({
      queryKey: apartmentKeys.detail(id),
      queryFn: () => getApartment(id),
    })),
  });
  const detailOf = (id: number) => {
    const index = detailIds.indexOf(id);
    return index < 0 ? null : details[index];
  };

  const source = sourceCompareValues(group);
  const sourceRow: CompareTableRow = {
    key: 'source',
    order: <ToneTag tone="success">{COMPARE_COPY.currentTag}</ToneTag>,
    name: <Typography.Text strong>{source.name}</Typography.Text>,
    roadAddress: source.roadAddress,
    legalDong: source.legalDong,
    year: source.year,
    household: EMPTY_LABEL,
    distance: EMPTY_LABEL,
    evidence: null,
    source: <ToneTag tone="neutral">{COMPARE_COPY.sourceTag}</ToneTag>,
    action: null,
    selected: false,
  };

  const candidateRows = entries.map((entry, index) => {
    const query = detailOf(entry.apartmentId);
    return candidateRow({
      group,
      entry,
      order: index + 1,
      detail: query?.data,
      loading: query?.isLoading ?? false,
      gone: isNotFoundError(query?.error),
      representative,
      selected: targetId === entry.apartmentId,
      onSelect: () => onSelectTarget(entry.apartmentId),
      disabled,
    });
  });
  const target = targetId === null ? null : (detailOf(targetId)?.data ?? null);

  return (
    <SectionCard
      title={
        <Typography.Text strong style={{ fontSize: 20, fontWeight: 800, color: BRAND.text }}>
          {COMPARE_COPY.title}
        </Typography.Text>
      }
    >
      <Flex vertical gap={8}>
        <SubTitle>{COMPARE_COPY.currentTitle}</SubTitle>
        <Table<CompareTableRow>
          size="middle"
          tableLayout="fixed"
          scroll={{ x: COMPARE_TABLE_MIN_WIDTH }}
          pagination={false}
          columns={COLUMNS}
          dataSource={[sourceRow]}
          onRow={() => ({ style: { background: BRAND.softGreen } })}
        />
      </Flex>

      <Flex vertical gap={8}>
        <Flex justify="space-between" align="center" gap={8} wrap>
          <SubTitle>{COMPARE_COPY.candidatesTitle}</SubTitle>
          {canForceRefresh(recommendationState) && (
            <Button
              size="small"
              icon={<ReloadOutlined />}
              loading={geocoding}
              disabled={disabled || geocoding}
              onClick={recommendation.forceRefresh}
            >
              {RECOMMEND_COPY.forceRefresh}
            </Button>
          )}
        </Flex>
        {!recommendationState.unsupported && (
          <Typography.Text style={{ color: BRAND.muted }}>{RECOMMEND_COPY.caption}</Typography.Text>
        )}
        {representativeLine && (
          <Flex vertical gap={2}>
            <Typography.Text strong style={{ color: BRAND.label }}>
              {representativeLine}
            </Typography.Text>
            {buildingName && (
              <Typography.Text style={{ color: BRAND.muted }}>{buildingName}</Typography.Text>
            )}
          </Flex>
        )}
        {notice && (
          <RecommendationNoticeView
            notice={notice}
            disabled={disabled}
            onRetry={recommendation.retry}
            onReload={recommendation.reload}
          />
        )}
        {notes.map((note) => (
          <Typography.Text key={note} style={{ color: BRAND.warning }}>
            {note}
          </Typography.Text>
        ))}
        {geoCount === 0 && !waiting && (
          <Typography.Text style={{ color: BRAND.label }}>
            {RECOMMEND_COPY.searchHint}
          </Typography.Text>
        )}
        <Table<CompareTableRow>
          size="middle"
          tableLayout="fixed"
          scroll={{ x: COMPARE_TABLE_MIN_WIDTH }}
          pagination={false}
          columns={COLUMNS}
          dataSource={candidateRows}
          loading={waiting && candidateRows.length === 0}
          locale={{ emptyText: COMPARE_COPY.noCandidates }}
          onRow={(row) => ({
            style: row.selected ? { background: BRAND.softGreen } : undefined,
          })}
        />
      </Flex>

      {target && (
        <CoordinateMap
          latitude={target.latitude}
          longitude={target.longitude}
          readOnly
          height={220}
        />
      )}

      <Flex vertical gap={8}>
        <SubTitle>{COMPARE_COPY.searchTitle}</SubTitle>
        <Flex gap={12} wrap align="center">
          <div style={{ flex: 1, minWidth: 320 }}>
            <ApartmentSearchSelect
              value={searchedId}
              onChange={(id) => onSearchSelect(id)}
              districtCode={summary.districtCode}
              visibleCount={SEARCH_VISIBLE_COUNT}
              disabled={disabled}
            />
          </div>
          <Button icon={<PlusOutlined />} disabled={disabled} onClick={onRegister}>
            {COMPARE_COPY.registerNew}
          </Button>
        </Flex>
        {kaptLoadFailed && (
          <Typography.Text style={{ color: BRAND.error }}>{kaptLoadFailedInline()}</Typography.Text>
        )}
      </Flex>
    </SectionCard>
  );
}

/** 상태 안내: 계산 중이면 스피너, 그 밖은 Alert(FAILED·503 은 "다시 시도", 조회 실패는 "다시 불러오기") */
function RecommendationNoticeView({
  notice,
  disabled,
  onRetry,
  onReload,
}: {
  notice: RecommendationNotice;
  disabled: boolean;
  onRetry: () => void;
  onReload: () => void;
}) {
  if (notice.tone === 'loading') {
    return (
      <Flex gap={8} align="center">
        <Spin size="small" />
        <Typography.Text style={{ color: BRAND.label }}>{notice.message}</Typography.Text>
      </Flex>
    );
  }
  const action =
    notice.action === 'retry' ? (
      <Button size="small" icon={<ReloadOutlined />} disabled={disabled} onClick={onRetry}>
        {RECOMMEND_COPY.retry}
      </Button>
    ) : notice.action === 'reload' ? (
      <Button size="small" icon={<ReloadOutlined />} onClick={onReload}>
        {RECOMMEND_COPY.reload}
      </Button>
    ) : undefined;
  return (
    <Alert
      type={notice.tone}
      showIcon
      title={notice.message}
      description={notice.detail ?? undefined}
      action={action}
    />
  );
}

/** 출처 열: K-apt·수동 등록 태그. 모르는 값은 원래 이름 */
function SourceCell({ source }: { source: string | null | undefined }) {
  if (!source) return EMPTY_LABEL;
  if (KNOWN_SOURCES.includes(source))
    return <ApartmentSourceTag source={source as ApartmentSource} />;
  return <ToneTag tone="neutral">{source}</ToneTag>;
}

/** 근거 열: 행 출처(거리 추천·검색으로 고름·방금 등록) → 거리 추천 근거 태그(거리는 "거리" 열에 있어 뺌) */
function EvidenceCell({
  entry,
  representative,
}: {
  entry: CandidateEntry;
  representative: GapRecommendationRepresentative | null;
}) {
  const tags = entry.geo
    ? evidenceTags(entry.geo, representative).filter((tag) => tag.key !== 'distance')
    : [];
  return (
    <Flex gap={4} wrap>
      {entry.origins.map((origin) => (
        <ToneTag key={origin} tone={origin === 'GEO' ? 'success' : 'neutral'}>
          {CANDIDATE_ORIGIN_LABELS[origin]}
        </ToneTag>
      ))}
      {tags.map((tag) => (
        <ToneTag key={tag.key} tone={tag.tone}>
          {tag.label}
        </ToneTag>
      ))}
    </Flex>
  );
}

function SubTitle({ children }: { children: ReactNode }) {
  return (
    <Typography.Text strong style={{ fontSize: 15, color: BRAND.label }}>
      {children}
    </Typography.Text>
  );
}

function candidateRow({
  group,
  entry,
  order,
  detail,
  loading,
  gone,
  representative,
  selected,
  onSelect,
  disabled,
}: {
  group: TransactionGapGroup;
  entry: CandidateEntry;
  order: number;
  detail: AdminApartmentDetail | undefined;
  loading: boolean;
  gone: boolean;
  representative: GapRecommendationRepresentative | null;
  selected: boolean;
  onSelect: () => void;
  disabled: boolean;
}): CompareTableRow {
  const id = entry.apartmentId;
  const base = {
    key: String(id),
    order,
    selected,
    distance: entry.geo ? distanceTag(entry.geo.distanceMeters) : EMPTY_LABEL,
    evidence: <EvidenceCell entry={entry} representative={representative} />,
  };
  if (gone) {
    const message =
      entry.origins.includes('REGISTERED') && entry.origins.length === 1
        ? COMPARE_COPY.registeredMissing(id)
        : COMPARE_COPY.candidateGone(id);
    return {
      ...base,
      name: <Typography.Text style={{ color: BRAND.muted }}>{message}</Typography.Text>,
      roadAddress: EMPTY_LABEL,
      legalDong: EMPTY_LABEL,
      year: EMPTY_LABEL,
      household: EMPTY_LABEL,
      source: EMPTY_LABEL,
      action: null,
    };
  }

  const rows = candidateCompareRows(group, entry, detail);
  const cell = (label: string): Cell => {
    const row = rows.find((item) => item.label === label);
    if (!row) return EMPTY_LABEL;
    return (
      <MatchKeyText tone={row.keyTone} tooltip={row.rightTooltip}>
        {row.right}
      </MatchKeyText>
    );
  };
  return {
    ...base,
    name: (
      <Link to={`/apartments/${id}`}>
        {loading && !entry.geo ? `#${id}` : cell(KEY_FIELD_LABELS.name)}
      </Link>
    ),
    roadAddress: cell(KEY_FIELD_LABELS.roadAddress),
    legalDong: cell(KEY_FIELD_LABELS.legalDong),
    year: cell(COMPLETION_YEAR_LABEL),
    household: cell('세대수'),
    source: <SourceCell source={detail?.source ?? entry.geo?.source} />,
    action: selected ? (
      <ToneTag tone="success">{COMPARE_COPY.chosenTarget}</ToneTag>
    ) : (
      <Button size="small" type="primary" disabled={disabled} onClick={onSelect}>
        {COMPARE_COPY.chooseTarget}
      </Button>
    ),
  };
}
