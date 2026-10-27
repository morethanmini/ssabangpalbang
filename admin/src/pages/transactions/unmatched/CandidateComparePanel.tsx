import { AimOutlined, PlusOutlined } from '@ant-design/icons';
import { useQueries } from '@tanstack/react-query';
import { Alert, Button, Card, Checkbox, Col, Flex, Row, Skeleton, Typography } from 'antd';
import { useState } from 'react';
import { Link } from 'react-router-dom';

import { isNotFoundError } from '@/api/apiErrors';
import {
  apartmentKeys,
  getApartment,
  type AdminApartmentDetail,
  type DuplicateCandidate,
  type MatchKeySet,
} from '@/api/apartments';
import type { TransactionGapGroup } from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { ApartmentSearchSelect } from '@/components/apartment/ApartmentSearchSelect';
import { ApartmentSourceTag } from '@/components/apartment/ApartmentSourceTag';
import { CoordinateMap } from '@/components/apartment/CoordinateMap';
import { CompareCard } from '@/components/CompareCard';
import { MatchKeyText, toCompareCardRows } from '@/components/MatchKeyText';
import { ServerWarningList } from '@/components/ServerWarningList';
import {
  KEY_FIELDS,
  KEY_FIELD_LABELS,
  MATCH_KEY_COPY,
  candidateResultLine,
  sourceKeyCells,
  sourceVariantNote,
  verdictLine,
} from '@/pages/transactions/matchKeyCompare';
import { ToneTag } from '@/pages/transactions/matches/LinkTags';

import { COMPARE_COPY, kaptLoadFailedInline } from './copy';
import {
  candidateCompareRows,
  collectCandidates,
  summaryFromGroup,
  type CandidateEntry,
} from './groupSummary';
import {
  CANDIDATE_ORIGIN_LABELS,
  MATCHED_BY_LABELS,
  WARNING_DESCRIPTIONS,
  WARNING_LABELS,
  labelOf,
} from './labels';
import { SectionCard } from './parts';

/** 후보 상세는 최대 5개만 부르고 나머지는 #id 로 둡니다(227 과 같은 기준). */
const MAX_CANDIDATE_DETAILS = 5;

/**
 * 원문 요약 ↔ 후보 비교. 후보 = 매처 후보·같은 값 아파트·저장 거래 연결 단지·주소·이름으로 찾은 단지·검색 선택·방금 등록
 * (같은 id 는 카드 하나). 맨 위는 서버가 대표 원문을 지금 기준으로 다시 판정한 줄(matchKeyCompare.verdict)입니다.
 * 키 3행은 정제 값 글자색(초록/빨강)만, 배경 강조는 매처 후보의 건축연도 경고 행에만. 고른 대상만 지도를 보여 줍니다.
 */
export function CandidateComparePanel({
  group,
  targetId,
  onSelectTarget,
  searchedId,
  onSearchSelect,
  registeredId,
  duplicateCandidates,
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
  duplicateCandidates: readonly DuplicateCandidate[];
  kaptLoadFailed: boolean;
  onRegister: () => void;
  disabled: boolean;
}) {
  const [allDistricts, setAllDistricts] = useState(false);
  const summary = summaryFromGroup(group);
  const entries = collectCandidates({ group, duplicateCandidates, searchedId, registeredId });
  // 고른 대상·방금 등록·검색 선택은 상세를 꼭 불러오도록 앞쪽에 둡니다(카드 순서는 그대로).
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
  const shown = entries.filter((entry) => detailIds.includes(entry.apartmentId));
  const rest = entries.filter((entry) => !detailIds.includes(entry.apartmentId));
  const compare = group.matchKeyCompare;
  const verdict = verdictLine(compare);
  const variantNote = sourceVariantNote(compare);

  return (
    <SectionCard title={COMPARE_COPY.title}>
      {verdict && (
        <Flex vertical gap={2}>
          <Typography.Text strong style={{ color: BRAND.label }}>
            {verdict}
          </Typography.Text>
          {compare && (
            <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
              {MATCH_KEY_COPY.verdictCaption}
            </Typography.Text>
          )}
          {variantNote && (
            <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
              {variantNote}
            </Typography.Text>
          )}
        </Flex>
      )}
      {entries.length === 0 ? (
        <Typography.Text style={{ color: BRAND.muted }}>
          {COMPARE_COPY.noCandidates}
        </Typography.Text>
      ) : (
        <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
          {COMPARE_COPY.candidateNote}
        </Typography.Text>
      )}
      {compare && (
        <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
          {MATCH_KEY_COPY.colorNote}
        </Typography.Text>
      )}
      {entries.length === 0 && compare && <SourceKeyCard source={compare.source} />}

      <Row gutter={[12, 12]}>
        {shown.map((entry) => {
          const query = detailOf(entry.apartmentId);
          return (
            <Col key={entry.apartmentId} xs={24} xl={12}>
              <CandidateCard
                group={group}
                entry={entry}
                detail={query?.data}
                loading={query?.isLoading ?? false}
                gone={
                  isNotFoundError(query?.error) ||
                  (entry.origins.includes('MATCHER') && entry.matcherWarning?.exists === false)
                }
                selected={targetId === entry.apartmentId}
                onSelect={() => onSelectTarget(entry.apartmentId)}
                disabled={disabled}
              />
            </Col>
          );
        })}
      </Row>
      {rest.length > 0 && (
        <Flex gap={8} wrap align="center">
          <Typography.Text style={{ color: BRAND.muted }}>
            {COMPARE_COPY.moreCandidates}
          </Typography.Text>
          {rest.map((entry) => (
            <Flex key={entry.apartmentId} gap={4} align="center">
              <Link to={`/apartments/${entry.apartmentId}`}>#{entry.apartmentId}</Link>
              {entry.matcherWarning?.exists !== false && (
                <Button
                  size="small"
                  type="link"
                  disabled={disabled || targetId === entry.apartmentId}
                  onClick={() => onSelectTarget(entry.apartmentId)}
                >
                  {COMPARE_COPY.chooseTarget}
                </Button>
              )}
            </Flex>
          ))}
        </Flex>
      )}

      <Flex vertical gap={8}>
        <Typography.Text strong style={{ color: BRAND.label }}>
          {COMPARE_COPY.searchTitle}
        </Typography.Text>
        <Flex gap={12} wrap align="center">
          <div style={{ flex: 1, minWidth: 320 }}>
            <ApartmentSearchSelect
              value={searchedId}
              onChange={(id) => onSearchSelect(id)}
              districtCode={allDistricts ? null : summary.districtCode}
              disabled={disabled}
            />
          </div>
          <Checkbox
            checked={allDistricts}
            disabled={disabled}
            onChange={(event) => setAllDistricts(event.target.checked)}
          >
            {COMPARE_COPY.otherDistricts}
          </Checkbox>
        </Flex>
      </Flex>

      <Flex vertical gap={8}>
        <Flex gap={8} align="center" wrap>
          <Button icon={<PlusOutlined />} disabled={disabled} onClick={onRegister}>
            {COMPARE_COPY.registerNew}
          </Button>
          {kaptLoadFailed && (
            <Typography.Text style={{ color: BRAND.error }}>
              {kaptLoadFailedInline()}
            </Typography.Text>
          )}
        </Flex>
      </Flex>
    </SectionCard>
  );
}

function CandidateCard({
  group,
  entry,
  detail,
  loading,
  gone,
  selected,
  onSelect,
  disabled,
}: {
  group: TransactionGapGroup;
  entry: CandidateEntry;
  detail: AdminApartmentDetail | undefined;
  loading: boolean;
  gone: boolean;
  selected: boolean;
  onSelect: () => void;
  disabled: boolean;
}) {
  const id = entry.apartmentId;
  const originTags = (
    <Flex gap={4} wrap>
      {entry.origins.map((origin) => (
        <ToneTag
          key={origin}
          tone={origin === 'MATCHER' || origin === 'SAME_KEY' ? 'info' : 'neutral'}
        >
          {CANDIDATE_ORIGIN_LABELS[origin]}
          {origin === 'STORED' && entry.storedCount !== null ? ` ${entry.storedCount}건` : ''}
          {origin === 'DUPLICATE' && entry.matchedBy
            ? ` · ${labelOf(MATCHED_BY_LABELS, entry.matchedBy)}`
            : ''}
        </ToneTag>
      ))}
    </Flex>
  );

  if (gone) {
    return (
      <Card size="small" style={{ border: `1px solid ${BRAND.border}` }}>
        <Flex vertical gap={8}>
          {originTags}
          <Typography.Text style={{ color: BRAND.muted }}>
            {entry.origins.includes('REGISTERED') && entry.origins.length === 1
              ? COMPARE_COPY.registeredMissing(id)
              : COMPARE_COPY.candidateGone(id)}
          </Typography.Text>
        </Flex>
      </Card>
    );
  }
  if (loading) {
    return (
      <Card size="small" style={{ border: `1px solid ${BRAND.border}` }}>
        <Skeleton active />
      </Card>
    );
  }

  const warnings = entry.origins.includes('MATCHER') ? (entry.matcherWarning?.warnings ?? []) : [];
  const resultLine = candidateResultLine(
    group.matchKeyCompare?.source,
    detail?.matchKeys,
    detail?.kaptAliases,
  );
  return (
    <Flex vertical gap={8}>
      <CompareCard
        title={
          <Flex vertical gap={4}>
            <Flex align="center" gap={6} wrap>
              <Link to={`/apartments/${id}`}>
                #{id} {detail?.name ?? entry.matcherWarning?.apartmentName ?? ''}
              </Link>
              {detail && <ApartmentSourceTag source={detail.source} />}
            </Flex>
            {originTags}
          </Flex>
        }
        extra={
          selected ? (
            <ToneTag tone="success">{COMPARE_COPY.chosenTarget}</ToneTag>
          ) : (
            <Button
              size="small"
              type="primary"
              icon={<AimOutlined />}
              disabled={disabled}
              onClick={onSelect}
            >
              {COMPARE_COPY.chooseTarget}
            </Button>
          )
        }
        leftTitle="원문 요약"
        rightTitle={`#${id}`}
        rows={toCompareCardRows(candidateCompareRows(group, entry, detail))}
      />
      {resultLine && (
        <Typography.Text strong style={{ color: BRAND.label }}>
          {resultLine}
        </Typography.Text>
      )}
      {warnings.length > 0 && (
        <ServerWarningList
          warnings={warnings.map((code) => ({
            code,
            message: `${WARNING_DESCRIPTIONS[code] ?? code} (${COMPARE_COPY.warningCheck})`,
          }))}
          labels={WARNING_LABELS}
        />
      )}
      {selected && detail && (
        <CoordinateMap
          latitude={detail.latitude}
          longitude={detail.longitude}
          readOnly
          height={200}
        />
      )}
      {selected && !detail && (
        <Alert type="info" showIcon title={`#${id} 상세를 불러오지 못했어요`} />
      )}
    </Flex>
  );
}

/** 후보 카드가 하나도 없을 때: 원문 기준 값(빨강) ↔ "같은 값의 아파트 없음" */
function SourceKeyCard({ source }: { source: MatchKeySet }) {
  const cells = sourceKeyCells(source);
  return (
    <CompareCard
      leftTitle={MATCH_KEY_COPY.sourceOnlyLeft}
      rightTitle={MATCH_KEY_COPY.sourceOnlyRight}
      rows={KEY_FIELDS.map((field) => ({
        label: KEY_FIELD_LABELS[field],
        left: (
          <MatchKeyText tone="different" tooltip={cells[field].tooltip}>
            {cells[field].text}
          </MatchKeyText>
        ),
        right: (
          <Typography.Text style={{ color: BRAND.muted }}>
            {MATCH_KEY_COPY.noSameApartment}
          </Typography.Text>
        ),
      }))}
    />
  );
}
