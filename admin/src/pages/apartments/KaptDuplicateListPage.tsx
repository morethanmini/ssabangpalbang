import { ArrowLeftOutlined } from '@ant-design/icons';
import { useQuery } from '@tanstack/react-query';
import { Button, Card, Empty, Flex, Table, Typography } from 'antd';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';

import { apartmentKeys, getKaptDuplicates, type KaptDuplicateItem } from '@/api/apartments';
import { SOFT_SHADOW } from '@/brand';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { EMPTY_LABEL, formatDateTime } from '@/utils/format';

import { KAPT_DUPLICATE_COPY } from './copy';
import { KaptConvertModal } from './KaptConvertModal';
import { KaptDistinctModal } from './KaptDistinctModal';

/** K-apt 동기화가 수동 단지와 같은 단지로 보고 보류한 항목: 수동 단지로 전환 / 별개 단지로 확정 */
export function KaptDuplicateListPage() {
  const navigate = useNavigate();
  const query = useQuery({ queryKey: apartmentKeys.kaptDuplicates(), queryFn: getKaptDuplicates });
  const [converting, setConverting] = useState<KaptDuplicateItem | null>(null);
  const [distinguishing, setDistinguishing] = useState<KaptDuplicateItem | null>(null);

  return (
    <>
      <PageHeader
        title="K-apt 보류 목록"
        description={KAPT_DUPLICATE_COPY.description}
        extra={
          <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/apartments')}>
            목록으로
          </Button>
        }
      />
      <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
        {query.isError ? (
          <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
        ) : (
          <Table<KaptDuplicateItem>
            rowKey="gapId"
            loading={query.isFetching}
            dataSource={query.data}
            pagination={false}
            locale={{
              emptyText: query.isLoading ? ' ' : <Empty description={KAPT_DUPLICATE_COPY.empty} />,
            }}
            columns={[
              { title: 'K-apt 단지코드', dataIndex: 'kaptCode', width: 140 },
              {
                title: 'K-apt 단지명',
                dataIndex: 'kaptName',
                render: (value: string | null) => value ?? EMPTY_LABEL,
              },
              {
                title: '주소',
                dataIndex: 'address',
                render: (value: string | null) => value ?? EMPTY_LABEL,
              },
              {
                title: '후보 수동 단지',
                dataIndex: 'candidateApartmentIds',
                render: (ids: number[]) =>
                  ids.length === 0 ? (
                    EMPTY_LABEL
                  ) : (
                    <Flex gap={6} wrap>
                      {ids.map((id) => (
                        <Link key={id} to={`/apartments/${id}`}>
                          #{id}
                        </Link>
                      ))}
                    </Flex>
                  ),
              },
              {
                title: '최근 관측',
                dataIndex: 'lastSeenAt',
                width: 150,
                render: (value: string) => formatDateTime(value),
              },
              {
                title: '',
                width: 250,
                render: (_, item) => (
                  <Flex gap={6}>
                    <Button size="small" type="primary" onClick={() => setConverting(item)}>
                      수동 단지로 전환
                    </Button>
                    <Button size="small" onClick={() => setDistinguishing(item)}>
                      별개 단지로 확정
                    </Button>
                  </Flex>
                ),
              },
            ]}
          />
        )}
        <Typography.Paragraph type="secondary" style={{ margin: '12px 0 0', fontSize: 12 }}>
          전환하면 수동 단지가 그 K-apt 단지코드로 바뀌고, 별개로 확정하면 다음 동기화가 그
          단지코드를 새 아파트로 저장해요.
        </Typography.Paragraph>
      </Card>
      {converting && (
        <KaptConvertModal open item={converting} onClose={() => setConverting(null)} />
      )}
      {distinguishing && (
        <KaptDistinctModal open item={distinguishing} onClose={() => setDistinguishing(null)} />
      )}
    </>
  );
}
