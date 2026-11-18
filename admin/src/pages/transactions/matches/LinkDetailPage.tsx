import { ArrowLeftOutlined, HistoryOutlined, SwapOutlined } from '@ant-design/icons';
import { useQuery } from '@tanstack/react-query';
import { Button, Card, Descriptions, Flex, List, Result, Skeleton, Typography } from 'antd';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';

import {
  getTransactionLinks,
  transactionLinkKeys,
  type TransactionLinkItem,
} from '@/api/transactionLinks';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { NotFoundPage } from '@/pages/NotFoundPage';
import { formatDateTime, formatNumber } from '@/utils/format';

import { DETAIL_COPY, SOURCE_COPY, sourceMissingTag } from './copy';
import { scopeLabel } from './labels';
import { LINK_LIST_PATH } from './linkFilters';
import {
  buildLinkDetailUrl,
  findLink,
  formatActor,
  linkKey,
  parseLinkDetailParams,
  toLinkRef,
  type LinkRef,
} from './linkReview';
import { LinkComparePanel } from './LinkComparePanel';
import { LinkReviewPanel } from './LinkReviewPanel';
import { MatchMethodTags, ReviewStatusTag, ToneTag } from './LinkTags';
import { LinkTransactionsTable } from './LinkTransactionsTable';
import { buildRelinkUrl } from './relinkLink';

/** 한 aptSeq 의 연결은 보통 몇 개라 첫 페이지(최대 100)에서 찾습니다. */
const LINKS_OF_APT_SEQ = 100;

/** 연결 상세: `/transactions/matches/links/:aptSeq?aptDong=&apartmentId=` */
export function LinkDetailPage() {
  const { aptSeq } = useParams();
  const location = useLocation();
  const ref = parseLinkDetailParams(aptSeq, location.search);
  if (ref === null) return <NotFoundPage />;
  return <LinkDetail key={`${ref.aptSeq}|${ref.aptDong}|${ref.apartmentId}`} linkRef={ref} />;
}

function LinkDetail({ linkRef }: { linkRef: LinkRef }) {
  const navigate = useNavigate();
  const filter = { aptSeq: linkRef.aptSeq, page: 0, size: LINKS_OF_APT_SEQ };
  const query = useQuery({
    queryKey: transactionLinkKeys.list(filter),
    queryFn: () => getTransactionLinks(filter),
  });

  const back = (
    <Button icon={<ArrowLeftOutlined />} onClick={() => navigate(LINK_LIST_PATH)}>
      목록으로
    </Button>
  );

  if (query.isLoading) {
    return (
      <>
        <PageHeader title={DETAIL_COPY.title} extra={back} />
        <Skeleton active />
      </>
    );
  }
  if (query.isError || !query.data) {
    return (
      <>
        <PageHeader title={DETAIL_COPY.title} extra={back} />
        <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
      </>
    );
  }

  const links = query.data.content;
  const link = findLink(links, linkRef);
  const relinkUrl = buildRelinkUrl({ aptSeq: linkRef.aptSeq }, { from: 'review' });
  const historyUrl = `/transactions/matches/relinks?aptSeq=${encodeURIComponent(linkRef.aptSeq)}`;

  if (!link) {
    return (
      <>
        <PageHeader title={DETAIL_COPY.title} description={linkRef.aptSeq} extra={back} />
        <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
          <Result
            status="info"
            title={DETAIL_COPY.linkGone}
            subTitle={`${linkRef.aptSeq} · ${scopeLabel(linkRef.aptDong)} · #${linkRef.apartmentId}`}
            extra={[
              <Link key="history" to={historyUrl}>
                <Button icon={<HistoryOutlined />}>재연결 이력 보기</Button>
              </Link>,
            ]}
          />
          <OtherLinks links={links} />
        </Card>
      </>
    );
  }

  return (
    <Flex vertical gap={16}>
      <PageHeader
        title={DETAIL_COPY.title}
        description={`${link.aptSeq} · ${scopeLabel(link.aptDong)} → ${link.apartment.name} #${link.apartment.id}`}
        extra={
          <Flex gap={8} style={{ flexShrink: 0 }}>
            {back}
            <Button icon={<HistoryOutlined />} onClick={() => navigate(historyUrl)}>
              이력 보기
            </Button>
            <Button type="primary" icon={<SwapOutlined />} onClick={() => navigate(relinkUrl)}>
              재연결
            </Button>
          </Flex>
        }
      />
      <LinkHeader link={link} />
      <LinkComparePanel link={link} />
      <LinkReviewPanel link={link} />
      <LinkTransactionsTable link={link} />
      {links.length > 1 && (
        <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
          <OtherLinks links={links.filter((item) => linkKey(item) !== linkKey(link))} />
        </Card>
      )}
    </Flex>
  );
}

function LinkHeader({ link }: { link: TransactionLinkItem }) {
  return (
    <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
      <Descriptions
        size="small"
        bordered
        column={{ xs: 1, md: 2, xl: 3 }}
        items={[
          {
            key: 'aptSeq',
            label: 'aptSeq',
            children: (
              <Typography.Text copyable={{ text: link.aptSeq }}>{link.aptSeq}</Typography.Text>
            ),
          },
          { key: 'scope', label: '연결 동', children: scopeLabel(link.aptDong) },
          {
            key: 'apartment',
            label: '연결 아파트',
            children: (
              <Link to={`/apartments/${link.apartment.id}`}>
                {link.apartment.name} #{link.apartment.id}
              </Link>
            ),
          },
          {
            key: 'methods',
            label: '매칭 방식',
            children: <MatchMethodTags methods={link.matchMethods} />,
          },
          { key: 'versions', label: '매처 버전', children: link.matcherVersions.join(', ') || '—' },
          {
            key: 'count',
            label: '거래 수',
            children: `${formatNumber(link.transactionCount)}건`,
          },
          {
            key: 'source',
            label: '원문 확보',
            children:
              link.sourceMissingCount > 0 ? (
                <ToneTag tone="warning">{sourceMissingTag(link.sourceMissingCount)}</ToneTag>
              ) : (
                SOURCE_COPY.allPresent
              ),
          },
          {
            key: 'rule',
            label: '살아 있는 규칙',
            children: link.activeRuleId !== null ? `#${link.activeRuleId}` : '없음',
          },
          {
            key: 'review',
            label: '검수 상태',
            children: (
              <Flex align="center" gap={8} wrap>
                <ReviewStatusTag status={link.reviewStatus} />
                {link.reviewedBy && (
                  <Typography.Text style={{ color: BRAND.muted, fontSize: 12 }}>
                    {formatActor(link.reviewedBy)} · {formatDateTime(link.reviewedAt)}
                  </Typography.Text>
                )}
              </Flex>
            ),
          },
        ]}
      />
    </Card>
  );
}

function OtherLinks({ links }: { links: TransactionLinkItem[] }) {
  return (
    <List
      size="small"
      header={<Typography.Text strong>{DETAIL_COPY.otherLinks}</Typography.Text>}
      locale={{ emptyText: DETAIL_COPY.noOtherLinks }}
      dataSource={links}
      renderItem={(item) => (
        <List.Item
          extra={<ReviewStatusTag status={item.reviewStatus} />}
          style={{ alignItems: 'center' }}
        >
          <Link to={buildLinkDetailUrl(toLinkRef(item))}>
            {scopeLabel(item.aptDong)} → {item.apartment.name} #{item.apartment.id} ·{' '}
            {formatNumber(item.transactionCount)}건
          </Link>
        </List.Item>
      )}
    />
  );
}
