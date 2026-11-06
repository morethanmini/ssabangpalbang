import { PlusOutlined, SearchOutlined, SwapOutlined } from '@ant-design/icons';
import { useQueries, useQuery } from '@tanstack/react-query';
import { Alert, Button, Card, Col, Flex, Row, Skeleton, Typography } from 'antd';
import { Link, useNavigate } from 'react-router-dom';

import { isNotFoundError } from '@/api/apiErrors';
import { apartmentKeys, getApartment, type AdminApartmentDetail } from '@/api/apartments';
import type { TransactionLinkItem } from '@/api/transactionLinks';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { ApartmentSourceTag } from '@/components/apartment/ApartmentSourceTag';
import { CompareCard } from '@/components/CompareCard';
import { toCompareCardRows } from '@/components/MatchKeyText';
import { ServerWarningList } from '@/components/ServerWarningList';
import { buildApartmentRegisterUrl } from '@/pages/apartments/registerLink';
import {
  MATCH_KEY_COPY,
  candidateResultLine,
  linkResultLines,
} from '@/pages/transactions/matchKeyCompare';
import { TransactionKakaoMap } from '@/pages/transactions/TransactionKakaoMap';
import { singlePointMarkers } from '@/pages/transactions/transactionMap';

import {
  DETAIL_COPY,
  RELINK_COPY,
  SOURCE_COPY,
  candidateGoneLabel,
  sourceMissingTag,
} from './copy';
import { WARNING_DESCRIPTIONS, WARNING_LABELS } from './labels';
import {
  compareRowsForCandidate,
  compareRowsForCurrent,
  otherCandidateIds,
  sourceSampleState,
} from './linkReview';
import { ToneTag } from './LinkTags';
import { buildRelinkUrl } from './relinkLink';

/** 후보 상세는 최대 5개만 부르고 나머지는 #id 링크로 둡니다. */
const MAX_CANDIDATE_DETAILS = 5;

/** 원문 ↔ 현재 연결 아파트 비교 + 서버 경고 + 같은 주소 후보 비교 */
export function LinkComparePanel({ link }: { link: TransactionLinkItem }) {
  const navigate = useNavigate();
  const state = sourceSampleState(link);
  const sample = link.sourceSample;
  const candidateIds = otherCandidateIds(link);
  const detailIds = candidateIds.slice(0, MAX_CANDIDATE_DETAILS);
  const restIds = candidateIds.slice(MAX_CANDIDATE_DETAILS);

  // 현재 아파트 상세는 항상 부릅니다(매칭 기준 값 matchKeys). 실패해도 link.apartment 값으로 색 없이 그립니다.
  const current = useQuery({
    queryKey: apartmentKeys.detail(link.apartment.id),
    queryFn: () => getApartment(link.apartment.id),
  });
  const resultLines = current.isLoading
    ? []
    : linkResultLines(link, current.data?.matchKeys, current.data?.kaptAliases);
  const candidates = useQueries({
    queries: detailIds.map((id) => ({
      queryKey: apartmentKeys.detail(id),
      queryFn: () => getApartment(id),
    })),
  });

  const relinkUrl = buildRelinkUrl({ aptSeq: link.aptSeq }, { from: 'review' });
  const registerUrl = buildApartmentRegisterUrl(
    sample
      ? {
          name: sample.aptNm ?? undefined,
          address: sample.roadAddress ?? undefined,
          legalDongCode: sample.legalDongCode ?? undefined,
          dongName: sample.umdNm ?? undefined,
          aptSeq: link.aptSeq,
        }
      : { aptSeq: link.aptSeq },
    relinkUrl,
  );

  return (
    <Card
      title="원문 비교"
      variant="borderless"
      style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}
      styles={{ body: { display: 'flex', flexDirection: 'column', gap: 16 } }}
    >
      {state !== 'present' && (
        <Alert
          type="warning"
          showIcon
          title={state === 'missing' ? SOURCE_COPY.missingNoWarnings : SOURCE_COPY.unreadable}
          description={
            <Flex vertical gap={4}>
              {link.sourceMissingCount > 0 && (
                <span>
                  <ToneTag tone="warning">{sourceMissingTag(link.sourceMissingCount)}</ToneTag>
                </span>
              )}
              <span>{SOURCE_COPY.rematchMayNotChange}</span>
            </Flex>
          }
        />
      )}
      {state === 'present' && link.sourceMissingCount > 0 && (
        <Alert
          type="info"
          showIcon
          title={sourceMissingTag(link.sourceMissingCount)}
          description={SOURCE_COPY.rematchMayNotChange}
        />
      )}

      {sample?.matchKeys && (
        <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
          {MATCH_KEY_COPY.colorNote}
        </Typography.Text>
      )}
      <CompareCard
        title="원문 표본 ↔ 현재 연결"
        leftTitle={
          <Flex vertical>
            <span>원문 표본</span>
            {sample?.dedupKey && (
              <Typography.Text style={{ fontSize: 11, color: BRAND.muted, fontWeight: 400 }}>
                {sample.dedupKey}
              </Typography.Text>
            )}
          </Flex>
        }
        rightTitle={
          <Link to={`/apartments/${link.apartment.id}`}>
            #{link.apartment.id} {link.apartment.name}
          </Link>
        }
        rows={toCompareCardRows(compareRowsForCurrent(link, current.data))}
      />
      {resultLines.length > 0 && <ResultLines lines={resultLines} />}

      {link.warnings.length > 0 ? (
        <Flex vertical gap={8}>
          <ServerWarningList
            warnings={link.warnings.map((code) => ({
              code,
              message: WARNING_DESCRIPTIONS[code] ?? code,
            }))}
            labels={WARNING_LABELS}
          />
          <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
            {DETAIL_COPY.warningNote}
          </Typography.Text>
        </Flex>
      ) : (
        state === 'present' && (
          <Typography.Text style={{ color: BRAND.muted }}>{DETAIL_COPY.noWarnings}</Typography.Text>
        )
      )}

      <Typography.Title level={5} style={{ margin: 0 }}>
        {DETAIL_COPY.candidatesTitle}
      </Typography.Title>
      {candidateIds.length === 0 ? (
        <Flex vertical gap={8}>
          <Typography.Text>{DETAIL_COPY.noCandidates}</Typography.Text>
          <Flex gap={8} wrap>
            <Button icon={<SearchOutlined />} onClick={() => navigate(relinkUrl)}>
              아파트 검색으로 재연결
            </Button>
            <Button icon={<PlusOutlined />} onClick={() => navigate(registerUrl)}>
              {RELINK_COPY.registerNew}
            </Button>
          </Flex>
        </Flex>
      ) : (
        <Flex vertical gap={12}>
          <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
            {DETAIL_COPY.candidateNote}
          </Typography.Text>
          <Row gutter={[12, 12]}>
            <Col xs={24} xl={12}>
              <CandidateCard
                link={link}
                id={link.apartment.id}
                label="현재 연결"
                detail={current.data}
                loading={current.isLoading}
                gone={isNotFoundError(current.error)}
              />
            </Col>
            {detailIds.map((id, index) => (
              <Col key={id} xs={24} xl={12}>
                <CandidateCard
                  link={link}
                  id={id}
                  label="후보"
                  detail={candidates[index]?.data}
                  loading={candidates[index]?.isLoading ?? false}
                  gone={isNotFoundError(candidates[index]?.error)}
                  onRelink={() =>
                    navigate(
                      buildRelinkUrl({ aptSeq: link.aptSeq, apartmentId: id }, { from: 'review' }),
                    )
                  }
                />
              </Col>
            ))}
          </Row>
          {restIds.length > 0 && (
            <Flex gap={8} wrap align="center">
              <Typography.Text style={{ color: BRAND.muted }}>
                {DETAIL_COPY.moreCandidates}
              </Typography.Text>
              {restIds.map((id) => (
                <Link key={id} to={`/apartments/${id}`}>
                  #{id}
                </Link>
              ))}
            </Flex>
          )}
        </Flex>
      )}
    </Card>
  );
}

function CandidateCard({
  link,
  id,
  label,
  detail,
  loading,
  gone,
  onRelink,
}: {
  link: TransactionLinkItem;
  id: number;
  label: string;
  detail: AdminApartmentDetail | undefined;
  loading: boolean;
  gone: boolean;
  onRelink?: () => void;
}) {
  if (gone) {
    return (
      <Card size="small" style={{ border: `1px solid ${BRAND.border}` }}>
        <Typography.Text style={{ color: BRAND.muted }}>{candidateGoneLabel(id)}</Typography.Text>
      </Card>
    );
  }
  if (loading || !detail) {
    return (
      <Card size="small" style={{ border: `1px solid ${BRAND.border}` }}>
        {loading ? <Skeleton active /> : <Link to={`/apartments/${id}`}>#{id}</Link>}
      </Card>
    );
  }
  return (
    <Flex vertical gap={8}>
      <CompareCard
        title={
          <Flex align="center" gap={6} wrap>
            <span>{label}</span>
            <Link to={`/apartments/${id}`}>
              #{id} {detail.name}
            </Link>
            <ApartmentSourceTag source={detail.source} />
          </Flex>
        }
        extra={
          onRelink && (
            <Button size="small" type="primary" icon={<SwapOutlined />} onClick={onRelink}>
              이 단지로 재연결
            </Button>
          )
        }
        leftTitle="원문 표본"
        rightTitle={`#${id}`}
        rows={toCompareCardRows(compareRowsForCandidate(link, detail))}
      />
      <ResultLines
        lines={[
          candidateResultLine(link.sourceSample?.matchKeys, detail.matchKeys, detail.kaptAliases),
        ]}
      />
      <TransactionKakaoMap
        markers={singlePointMarkers(detail.latitude, detail.longitude)}
        height={200}
      />
    </Flex>
  );
}

/** 비교 카드 아래 결과 줄(비교 불가로 null 인 줄은 빼고, 남는 줄이 없으면 그리지 않음) */
function ResultLines({ lines }: { lines: readonly (string | null)[] }) {
  const shown = lines.filter((line): line is string => Boolean(line));
  if (shown.length === 0) return null;
  return (
    <Flex vertical gap={2}>
      {shown.map((line) => (
        <Typography.Text key={line} strong style={{ color: BRAND.label }}>
          {line}
        </Typography.Text>
      ))}
    </Flex>
  );
}
