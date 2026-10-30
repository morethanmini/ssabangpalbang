import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Card,
  Col,
  Empty,
  Input,
  InputNumber,
  Row,
  Space,
  Statistic,
  Table,
  Typography,
} from 'antd';
import { useAuth } from '@/auth/context';
import {
  getPerformance,
  type AdPerformanceRow,
  type InquiryPerformanceRow,
} from '@/api/bmOperations';
import {
  KIND_LABELS,
  performanceTotals,
  validatePeriod,
} from '@/features/bm/operations/operationModel';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { SOFT_SHADOW } from '@/brand';
import { formatDateTime } from '@/utils/format';
const today = () =>
  new Intl.DateTimeFormat('sv-SE', {
    timeZone: 'Asia/Seoul',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).format(new Date());
export function PerformancePage() {
  const { session } = useAuth();
  const [from, setFrom] = useState(today),
    [to, setTo] = useState(() =>
      new Date(Date.parse(today()) + 86400000).toISOString().slice(0, 10),
    ),
    [business, setBusiness] = useState<number | undefined>();
  const [params, setParams] = useState({ from, to, businessId: business });
  const valid =
    validatePeriod(from, to) && (!business || (Number.isSafeInteger(business) && business > 0));
  const query = useQuery({
    queryKey: ['bm-performance', session?.adminId, params],
    queryFn: ({ signal }) => getPerformance(params.from, params.to, params.businessId, signal),
    retry: false,
  });
  const totals = query.data ? performanceTotals(query.data) : null;
  const card = { borderRadius: 20, boxShadow: SOFT_SHADOW };
  return (
    <>
      <PageHeader
        title="광고·제휴 성과"
        description="유효 노출과 귀속 클릭, 실제 문의 단계를 구분해서 확인해요. 매출·정산 리포트는 아니에요."
      />
      <Space orientation="vertical" size={20} style={{ width: '100%' }}>
        <Card variant="borderless" style={card}>
          <Space wrap align="end">
            <label>
              시작일
              <Input
                aria-label="성과 시작일"
                type="date"
                value={from}
                onChange={(e) => setFrom(e.target.value)}
              />
            </label>
            <label>
              종료일 · 미포함
              <Input
                aria-label="성과 종료일"
                type="date"
                value={to}
                onChange={(e) => setTo(e.target.value)}
              />
            </label>
            <label>
              수신 업체
              <InputNumber
                aria-label="성과 업체 ID"
                placeholder="전체 업체"
                min={1}
                precision={0}
                value={business}
                onChange={(v) => setBusiness(typeof v === 'number' ? v : undefined)}
              />
            </label>
            <Button
              type="primary"
              disabled={!valid || query.isFetching}
              loading={query.isFetching}
              onClick={() => setParams({ from, to, businessId: business })}
            >
              조회
            </Button>
          </Space>
          <Typography.Paragraph type="secondary" style={{ marginBottom: 0, marginTop: 12 }}>
            서울 시간 기준 · 종료일은 포함하지 않아요 · 한 번에 최대 93일
          </Typography.Paragraph>
          {!valid ? (
            <Alert
              style={{ marginTop: 12 }}
              type="warning"
              title="날짜와 업체 번호를 확인해 주세요. 종료일은 시작일 이후여야 해요."
            />
          ) : null}
        </Card>
        {query.isError ? (
          <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
        ) : null}
        {totals ? (
          <>
            <Row gutter={[16, 16]}>
              {[
                ['유효 노출', totals.impressions],
                ['노출 귀속 클릭', totals.clicks],
                ['상세 조회', totals.details],
                ['CTR', totals.ctr === null ? '미산출' : `${totals.ctr}%`],
              ].map(([label, value]) => (
                <Col xs={12} lg={6} key={label}>
                  <Card variant="borderless" style={card}>
                    <Statistic title={label} value={value} />
                  </Card>
                </Col>
              ))}
            </Row>
            <Alert
              type="info"
              showIcon
              title="CTR은 조회 기간의 유효 노출에 귀속된 클릭 기준이에요."
              description="동의 철회·파기·늦게 도착한 이벤트가 반영되므로 과거 수치도 달라질 수 있어요. 앱 관찰값 기반이며 확정 과금 자료가 아니에요."
            />
            <Card title="광고 성과" variant="borderless" style={card}>
              <Table<AdPerformanceRow>
                rowKey={(r) => `${r.date}:${r.businessId}:${r.kind}:${r.resourceId}:${r.placement}`}
                dataSource={query.data?.ads}
                scroll={{ x: 850 }}
                locale={{ emptyText: <Empty description="선택 기간의 광고 성과가 없어요." /> }}
                columns={[
                  { title: '날짜', dataIndex: 'date' },
                  { title: '업체', dataIndex: 'businessId', render: (id) => `#${id}` },
                  { title: '유형', dataIndex: 'kind', render: (v) => KIND_LABELS[v] ?? v },
                  {
                    title: '위치',
                    dataIndex: 'placement',
                    render: (v) =>
                      (({ MAP: '지도', LIST: '목록', DETAIL: '상세' }) as Record<string, string>)[
                        v
                      ] ?? v,
                  },
                  { title: '관찰 노출', dataIndex: 'observedImpressions' },
                  { title: '유효 노출', dataIndex: 'qualifiedImpressions' },
                  { title: '귀속 클릭', dataIndex: 'attributedClicks' },
                  { title: '기간 내 클릭', dataIndex: 'qualifiedClicksInPeriod' },
                  { title: '제외', dataIndex: 'excludedEvents' },
                  {
                    title: 'CTR',
                    dataIndex: 'ctrPercent',
                    render: (v) => (v === null ? '미산출' : `${v}%`),
                  },
                ]}
              />
            </Card>
            <Card title="문의 단계" variant="borderless" style={card}>
              <Table<InquiryPerformanceRow>
                rowKey={(r) => `${r.date}:${r.businessId}:${r.kind}:${r.stage}`}
                dataSource={query.data?.inquiries}
                locale={{ emptyText: <Empty description="선택 기간의 문의가 없어요." /> }}
                columns={[
                  { title: '날짜', dataIndex: 'date' },
                  { title: '업체', dataIndex: 'businessId', render: (id) => `#${id}` },
                  { title: '유형', dataIndex: 'kind', render: (v) => KIND_LABELS[v] ?? v },
                  {
                    title: '단계',
                    dataIndex: 'stage',
                    render: (v) =>
                      (
                        ({
                          INQUIRY_RECEIVED: '접수',
                          INQUIRY_DELIVERED: '수동 전달 기록',
                          INQUIRY_COMPLETED: '상담 목적 달성',
                        }) as Record<string, string>
                      )[v] ?? v,
                  },
                  { title: '건수', dataIndex: 'count' },
                ]}
              />
            </Card>
            <Card title="아직 산출하지 않는 단계" variant="borderless" style={card}>
              <Space orientation="vertical">
                {Object.entries(query.data?.unavailableStages ?? {}).map(([stage, status]) => (
                  <Typography.Text key={stage}>
                    {(
                      {
                        INQUIRY_ACCEPTED: '업체 수락',
                        INQUIRY_VALID: '유효 상담',
                        CONTRACT_SIGNED: '계약',
                        INVOICE_ISSUED: '청구',
                        PAYMENT_RECEIVED: '입금',
                      } as Record<string, string>
                    )[stage] ?? stage}{' '}
                    · {status === 'POLICY_PENDING' ? '정책 합의 필요' : '데이터 연결 전'}
                  </Typography.Text>
                ))}
              </Space>
            </Card>
            <Typography.Text type="secondary">
              기준 시각 {query.data ? formatDateTime(query.data.asOf) : ''}
            </Typography.Text>
          </>
        ) : query.isPending ? (
          <Card loading style={card} />
        ) : null}
      </Space>
    </>
  );
}
