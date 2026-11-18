import {
  ArrowLeftOutlined,
  EditOutlined,
  MergeCellsOutlined,
  SwapOutlined,
  SyncOutlined,
} from '@ant-design/icons';
import { useQuery } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Card,
  Descriptions,
  Flex,
  Result,
  Skeleton,
  Table,
  Tag,
  Typography,
} from 'antd';
import { useEffect, useState, type ReactNode } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';

import { getMergeHistory } from '@/api/apartmentMerge';
import {
  apartmentKeys,
  getApartment,
  getKaptDuplicates,
  type AdminApartmentDetail,
  type KaptAlias,
} from '@/api/apartments';
import { isNotFoundError } from '@/api/apiErrors';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { ApartmentSourceTag } from '@/components/apartment/ApartmentSourceTag';
import { KakaoCoordinateMap } from '@/components/apartment/KakaoCoordinateMap';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { NotFoundPage } from '@/pages/NotFoundPage';
import {
  EMPTY_LABEL,
  formatAdminId,
  formatCoordinate,
  formatDateTime,
  formatNumber,
  formatOptional,
} from '@/utils/format';

import { parseApartmentId } from './apartmentForm';
import { DETAIL_COPY } from './copy';
import { readDetailFlash, type ApartmentDetailLocationState } from './detailFlash';
import { KaptConvertModal } from './KaptConvertModal';
import { LinkedTransactionsSection } from './LinkedTransactionsSection';
import { MatchingWarningAlert } from './MatchingWarningAlert';
import { MergeHistorySection } from './MergeHistorySection';
import { findAbsorbingRepresentative } from './mergeForm';

export type { ApartmentDetailLocationState } from './detailFlash';

const NOTICE_COPY: Record<NonNullable<ApartmentDetailLocationState['notice']>, string> = {
  created: '등록했어요.',
  updated: '저장했어요.',
  converted: 'K-apt 단지로 전환했어요. 다음 동기화가 K-apt 값으로 갱신해요.',
};

const DECISION_LABELS = { CONVERTED: 'K-apt로 전환', DISTINCT: '별개 단지 확정' } as const;
const ALIAS_ROLE_LABELS = { PRIMARY: '대표', ABSORBED: '흡수' } as const;

/** 아파트 상세. 주소의 id 가 양의 정수가 아니면 API 를 부르지 않고 404 화면입니다. */
export function ApartmentDetailPage() {
  const { id: idParam } = useParams();
  const id = parseApartmentId(idParam);
  if (id === null) return <NotFoundPage />;
  return <ApartmentDetail key={id} id={id} />;
}

function ApartmentDetail({ id }: { id: number }) {
  const navigate = useNavigate();
  const location = useLocation();
  // 등록·저장·전환 안내는 한 번만: 들어온 state 를 화면 상태로 옮기고(같은 id 로 다시 들어와도 갱신)
  // 주소 기록의 state 는 비워 새로고침·뒤로가기 뒤에 다시 뜨지 않게 합니다.
  const [flash, setFlash] = useState(() => ({
    key: location.key,
    value: readDetailFlash(location.state),
  }));
  const incomingFlash = readDetailFlash(location.state);
  if (incomingFlash && flash.key !== location.key) {
    setFlash({ key: location.key, value: incomingFlash });
  }
  const state: ApartmentDetailLocationState = flash.value ?? {};
  useEffect(() => {
    if (readDetailFlash(location.state) === null) return;
    navigate(
      { pathname: location.pathname, search: location.search, hash: location.hash },
      { replace: true, state: null },
    );
  }, [location, navigate]);
  const [convertOpen, setConvertOpen] = useState(false);

  const query = useQuery({ queryKey: apartmentKeys.detail(id), queryFn: () => getApartment(id) });
  const detail = query.data;
  const isManual = detail?.source === 'MANUAL';
  const kaptDuplicates = useQuery({
    queryKey: apartmentKeys.kaptDuplicates(),
    queryFn: getKaptDuplicates,
    enabled: isManual,
  });
  const pendingForThis = (kaptDuplicates.data ?? []).filter((item) =>
    item.candidateApartmentIds.includes(id),
  );

  const back = (
    <Button key="back" icon={<ArrowLeftOutlined />} onClick={() => navigate('/apartments')}>
      목록으로
    </Button>
  );

  if (query.isLoading) {
    return (
      <>
        <PageHeader title={`아파트 #${id}`} extra={back} />
        <Skeleton active paragraph={{ rows: 8 }} />
      </>
    );
  }
  if (query.isError || !detail) {
    return (
      <>
        <PageHeader title={`아파트 #${id}`} extra={back} />
        {isNotFoundError(query.error) ? (
          <DetailNotFound id={id} />
        ) : (
          <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
        )}
      </>
    );
  }

  const actions: ReactNode[] = [back];
  if (isManual) {
    actions.push(
      <Button
        key="edit"
        type="primary"
        icon={<EditOutlined />}
        onClick={() => navigate(`/apartments/${id}/edit`)}
      >
        수정
      </Button>,
    );
    if (pendingForThis.length > 0) {
      actions.push(
        <Button key="convert" icon={<SyncOutlined />} onClick={() => setConvertOpen(true)}>
          K-apt로 전환
        </Button>,
      );
    }
    actions.push(
      <Button
        key="transfer"
        danger
        icon={<SwapOutlined />}
        onClick={() => navigate(`/apartments/${id}/transfer`)}
      >
        삭제·이관
      </Button>,
    );
  } else {
    actions.push(
      <Button
        key="merge"
        icon={<MergeCellsOutlined />}
        onClick={() => navigate(`/apartments/merge?representativeId=${id}`)}
      >
        분할 단지 병합
      </Button>,
    );
  }

  return (
    <Flex vertical gap={16}>
      <PageHeader
        title={
          <Flex align="center" gap={10}>
            {detail.name}
            <ApartmentSourceTag source={detail.source} />
          </Flex>
        }
        description={`#${detail.id} · ${detail.complexCode}`}
        extra={
          <Flex gap={8} wrap>
            {actions}
          </Flex>
        }
      />

      {state.notice && <Alert type="success" showIcon title={NOTICE_COPY[state.notice]} />}
      <MatchingWarningAlert
        warning={state.matchingWarning}
        title="저장했어요. 다음 수집에서 매칭이 바뀔 수 있어요"
      />
      {!isManual && <Alert type="info" showIcon title={DETAIL_COPY.kaptReadOnly} />}
      {isManual && pendingForThis.length > 0 && (
        <Alert
          type="warning"
          showIcon
          title={`K-apt 동기화가 이 단지와 같은 단지로 보고 보류한 K-apt 단지코드가 있어요: ${pendingForThis
            .map((item) => item.kaptCode)
            .join(', ')}`}
          description="같은 단지면 K-apt로 전환하고, 다른 단지면 K-apt 보류 목록에서 별개 단지로 확정해 주세요."
          action={<Link to="/apartments/kapt-duplicates">보류 목록</Link>}
        />
      )}

      <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
        <Descriptions
          title="기본 정보"
          bordered
          size="small"
          column={{ xs: 1, md: 2 }}
          items={[
            { key: 'complexCode', label: '단지코드', children: detail.complexCode },
            {
              key: 'source',
              label: '출처',
              children: <ApartmentSourceTag source={detail.source} />,
            },
            {
              key: 'address',
              label: '주소',
              span: 'filled',
              children: detail.address ?? EMPTY_LABEL,
            },
            {
              key: 'district',
              label: '시군구',
              children: `${detail.districtName ?? EMPTY_LABEL}${detail.districtCode ? ` (${detail.districtCode})` : ''}`,
            },
            {
              key: 'dong',
              label: '법정동',
              children: `${detail.dongName ?? EMPTY_LABEL}${detail.legalDongCode ? ` (${detail.legalDongCode})` : ''}`,
            },
            {
              key: 'coordinate',
              label: '위도 / 경도',
              span: 'filled',
              children: `${formatCoordinate(detail.latitude)} / ${formatCoordinate(detail.longitude)}`,
            },
            { key: 'household', label: '세대수', children: formatNumber(detail.householdCount) },
            {
              key: 'completion',
              label: '준공 연월',
              children: formatOptional(detail.completionYearMonth),
            },
            {
              key: 'parking',
              label: '주차 대수',
              span: 'filled',
              children: formatNumber(detail.parkingSpaceCount),
            },
            {
              key: 'sourceNote',
              label: '등록 근거',
              span: 'filled',
              children: (
                <Typography.Paragraph style={{ whiteSpace: 'pre-wrap', margin: 0 }}>
                  {detail.sourceNote ?? EMPTY_LABEL}
                </Typography.Paragraph>
              ),
            },
            {
              key: 'created',
              label: '등록',
              children: `${formatAdminId(detail.createdBy)} · ${formatDateTime(detail.createdAt)}`,
            },
            {
              key: 'updated',
              label: '수정',
              children: `${formatAdminId(detail.updatedBy)} · ${formatDateTime(detail.updatedAt)}`,
            },
          ]}
        />
      </Card>

      <Card title="좌표" variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
        <KakaoCoordinateMap
          latitude={detail.latitude}
          longitude={detail.longitude}
          readOnly
          height={300}
        />
      </Card>

      {detail.kaptLinkDecision && <KaptDecisionCard detail={detail} />}

      {detail.kaptAliases.length > 0 && (
        <Card
          title="K-apt 단지코드 별칭(병합)"
          variant="borderless"
          style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}
        >
          <Table<KaptAlias>
            size="small"
            rowKey="kaptCode"
            pagination={false}
            dataSource={detail.kaptAliases}
            columns={[
              { title: 'K-apt 단지코드', dataIndex: 'kaptCode' },
              {
                title: '역할',
                dataIndex: 'role',
                render: (role: KaptAlias['role']) => <Tag>{ALIAS_ROLE_LABELS[role] ?? role}</Tag>,
              },
              { title: '단지명', dataIndex: 'name' },
              {
                title: '주소',
                dataIndex: 'address',
                render: (value: string | null) => value ?? EMPTY_LABEL,
              },
            ]}
          />
        </Card>
      )}

      <LinkedTransactionsSection apartmentId={id} />

      <MergeHistorySection apartmentId={id} />

      {isManual && convertOpen && (
        <KaptConvertModal
          open
          manual={detail}
          pendingItems={pendingForThis}
          onClose={() => setConvertOpen(false)}
        />
      )}
    </Flex>
  );
}

function KaptDecisionCard({ detail }: { detail: AdminApartmentDetail }) {
  const decision = detail.kaptLinkDecision!;
  return (
    <Card
      title="K-apt 연결 결정"
      variant="borderless"
      style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}
    >
      <Descriptions
        bordered
        size="small"
        column={{ xs: 1, md: 2 }}
        items={[
          { key: 'code', label: 'K-apt 단지코드', children: decision.kaptCode },
          {
            key: 'decision',
            label: '결정',
            children: (
              <Tag style={{ color: BRAND.primary, background: BRAND.softGreen }}>
                {DECISION_LABELS[decision.decision] ?? decision.decision} ({decision.decision})
              </Tag>
            ),
          },
          { key: 'by', label: '결정자', children: formatAdminId(decision.decidedBy) },
          { key: 'at', label: '결정 시각', children: formatDateTime(decision.decidedAt) },
          { key: 'note', label: '메모', span: 'filled', children: decision.note ?? EMPTY_LABEL },
        ]}
      />
    </Card>
  );
}

/** 404: 병합 이력에서 이 id 를 흡수한 대표가 있으면 그쪽으로 안내 */
function DetailNotFound({ id }: { id: number }) {
  const history = useQuery({
    queryKey: apartmentKeys.mergeHistory(id),
    queryFn: () => getMergeHistory(id),
  });
  const representativeId = findAbsorbingRepresentative(history.data, id);

  if (history.isLoading) return <Skeleton active />;
  if (representativeId !== null) {
    return (
      <Result
        status="404"
        title={`#${id}는 #${representativeId}로 병합됐어요`}
        subTitle="흡수된 단지라 대표 단지에서 확인해 주세요."
        extra={
          <Link to={`/apartments/${representativeId}`}>
            <Button type="primary">대표 단지 #{representativeId} 보기</Button>
          </Link>
        }
      />
    );
  }
  return (
    <Result
      status="404"
      title={DETAIL_COPY.notFoundTitle}
      subTitle={DETAIL_COPY.notFoundDescription}
      extra={
        <Link to="/apartments">
          <Button type="primary">목록으로</Button>
        </Link>
      }
    />
  );
}
