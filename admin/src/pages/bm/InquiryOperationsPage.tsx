import { useEffect, useMemo, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Card,
  Checkbox,
  Descriptions,
  Drawer,
  Empty,
  Modal,
  Space,
  Table,
  Tag,
  Typography,
} from 'antd';
import { useAuth } from '@/auth/context';
import { ApiError } from '@/api/client';
import {
  actInquiry,
  getInquiries,
  getInquiry,
  readInquiryContact,
  type InquiryRow,
  type InquiryContact,
  type InquiryAction,
} from '@/api/bmOperations';
import {
  ACTION_LABELS,
  KIND_LABELS,
  LIFECYCLE_LABELS,
  availableActions,
  createActionRunner,
  createContactSession,
  publishIfCurrent,
} from '@/features/bm/operations/operationModel';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { SOFT_SHADOW } from '@/brand';
import { formatDateTime } from '@/utils/format';

export function InquiryOperationsPage() {
  const { session } = useAuth(),
    auth = useRef(session);
  auth.current = session;
  const [page, setPage] = useState(0),
    [selected, setSelected] = useState<InquiryRow | null>(null),
    [contact, setContact] = useState<InquiryContact | null>(null);
  const [action, setAction] = useState<InquiryAction | null>(null),
    [confirmed, setConfirmed] = useState(false),
    [pending, setPending] = useState(false),
    [reading, setReading] = useState(false),
    [error, setError] = useState<unknown>(null);
  const selection = useRef(0),
    busy = useRef(false),
    readBusy = useRef(false);
  const contacts = useMemo(
    () =>
      createContactSession({
        read: readInquiryContact,
        publish: setContact,
        isCurrent: () =>
          session !== null && auth.current === session && document.visibilityState === 'visible',
      }),
    [session],
  );
  const runner = useMemo(
    () => createActionRunner(actInquiry, () => crypto.randomUUID()),
    [session],
  );
  const query = useQuery({
    queryKey: ['bm-inquiries', session?.adminId, page],
    queryFn: ({ signal }) => getInquiries(page, signal),
    retry: false,
  });
  useEffect(() => {
    contacts.activate();
    const hide = () => contacts.clear();
    document.addEventListener('visibilitychange', hide);
    window.addEventListener('blur', hide);
    return () => {
      document.removeEventListener('visibilitychange', hide);
      window.removeEventListener('blur', hide);
      contacts.dispose();
    };
  }, [contacts]);
  useEffect(() => {
    selection.current++;
    setContact(null);
    setSelected(null);
    setAction(null);
    setError(null);
  }, [session]);
  const close = () => {
    selection.current++;
    contacts.clear();
    setSelected(null);
    setAction(null);
    setError(null);
    setReading(false);
    readBusy.current = false;
  };
  useEffect(() => {
    if (query.isError) contacts.clear();
  }, [query.isError, contacts]);
  const select = async (row: InquiryRow) => {
    const revision = ++selection.current;
    contacts.clear();
    setSelected(row);
    setAction(null);
    setError(null);
    setReading(false);
    readBusy.current = false;
    try {
      await publishIfCurrent(
        () => getInquiry(row.id),
        () => revision === selection.current && auth.current === session,
        setSelected,
      );
    } catch (e) {
      if (revision === selection.current) {
        contacts.clear();
        setError(e);
      }
    }
  };
  const read = async () => {
    if (!selected || readBusy.current) return;
    const revision = selection.current;
    readBusy.current = true;
    setReading(true);
    setError(null);
    try {
      await contacts.show(selected.id);
    } catch (e) {
      if (revision === selection.current && (e as Error).name !== 'AbortError') setError(e);
    } finally {
      if (revision === selection.current) {
        setReading(false);
        readBusy.current = false;
      }
    }
  };
  const execute = async () => {
    if (!selected || !action || !confirmed || busy.current) return;
    const revision = selection.current,
      row = selected,
      kind = action;
    busy.current = true;
    setPending(true);
    setError(null);
    contacts.clear();
    try {
      const result = await runner.run(row, kind);
      if (revision === selection.current && auth.current === session) {
        setSelected(result);
        setAction(null);
        setConfirmed(false);
      }
      await query.refetch();
    } catch (e) {
      if (revision === selection.current) {
        contacts.clear();
        setError(e);
        if (e instanceof ApiError && e.status === 409) {
          try {
            await publishIfCurrent(
              () => getInquiry(row.id),
              () => revision === selection.current && auth.current === session,
              setSelected,
            );
          } catch {
            if (revision === selection.current && auth.current === session) setSelected(null);
          }
          setAction(null);
        }
      }
    } finally {
      busy.current = false;
      setPending(false);
    }
  };
  return (
    <>
      <PageHeader
        title="상담 문의"
        description="선택 업체에 대한 동의·연락 확인·수동 전달 이력을 관리해요. 실제 외부 발송이나 자동 과금은 하지 않아요."
      />
      <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
        {query.isError ? (
          <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
        ) : (
          <>
            <Table<InquiryRow>
              scroll={{ x: 700 }}
              rowKey="id"
              loading={query.isFetching}
              dataSource={query.data}
              pagination={false}
              locale={{ emptyText: <Empty description="접수된 문의가 없어요." /> }}
              onRow={(row) => ({ onClick: () => void select(row), style: { cursor: 'pointer' } })}
              columns={[
                {
                  title: '문의',
                  render: (_, r) => (
                    <Typography.Link>
                      {KIND_LABELS[r.kind] ?? r.kind} · {r.id.slice(0, 8)}
                    </Typography.Link>
                  ),
                },
                { title: '수신 업체', render: (_, r) => `업체 #${r.businessId}` },
                {
                  title: '상태',
                  render: (_, r) => (
                    <Tag color={r.lifecycle === 'ACTIVE' ? 'green' : undefined}>
                      {LIFECYCLE_LABELS[r.lifecycle] ?? r.lifecycle}
                    </Tag>
                  ),
                },
                {
                  title: '전달',
                  render: (_, r) =>
                    r.deliveryStatus === 'DELIVERED' ? '수동 전달 기록' : '미전달',
                },
                { title: '접수 시각', render: (_, r) => formatDateTime(r.receivedAt) },
              ]}
            />
            <Space style={{ display: 'flex', justifyContent: 'flex-end', marginTop: 16 }}>
              <Button
                disabled={page === 0 || query.isFetching}
                onClick={() => setPage((p) => p - 1)}
              >
                이전
              </Button>
              <Typography.Text>{page + 1}페이지</Typography.Text>
              <Button
                disabled={(query.data?.length ?? 0) < 20 || query.isFetching}
                onClick={() => setPage((p) => p + 1)}
              >
                다음
              </Button>
            </Space>
          </>
        )}
      </Card>
      <Drawer title="문의 처리" open={!!selected} onClose={close} width={600} destroyOnHidden>
        {selected ? (
          <Space orientation="vertical" size={20} style={{ width: '100%' }}>
            <Descriptions
              column={1}
              items={[
                {
                  key: 'kind',
                  label: '종류',
                  children: KIND_LABELS[selected.kind] ?? selected.kind,
                },
                { key: 'business', label: '수신 업체', children: `업체 #${selected.businessId}` },
                {
                  key: 'status',
                  label: '상태',
                  children: LIFECYCLE_LABELS[selected.lifecycle] ?? selected.lifecycle,
                },
                {
                  key: 'contact',
                  label: '연락 확인',
                  children:
                    (
                      {
                        UNVERIFIED: '미확인',
                        REACHABLE: '연락 가능',
                        UNREACHABLE: '연락 불가',
                      } as Record<string, string>
                    )[selected.contactStatus] ?? selected.contactStatus,
                },
                {
                  key: 'delivery',
                  label: '전달',
                  children: selected.deliveredAt ? formatDateTime(selected.deliveredAt) : '미전달',
                },
                {
                  key: 'deletion',
                  label: '업체 사본 삭제',
                  children:
                    (
                      {
                        NONE: '대상 없음',
                        REQUIRED: '요청 필요',
                        REQUESTED: '요청 기록됨',
                        CONFIRMED: '삭제 확인됨',
                      } as Record<string, string>
                    )[selected.deletionFollowUp] ?? selected.deletionFollowUp,
                },
              ]}
            />
            {error ? (
              <QueryErrorResult error={error} onRetry={() => void select(selected)} />
            ) : null}
            <Card size="small" title="담당자 연락처">
              {contact ? (
                <>
                  <Descriptions
                    column={1}
                    items={[
                      { key: 'name', label: '표시 이름', children: contact.displayName },
                      { key: 'phone', label: '휴대전화', children: contact.phone },
                      {
                        key: 'district',
                        label: '희망 지역',
                        children: contact.desiredDistrict ?? '미지정',
                      },
                      {
                        key: 'date',
                        label: '희망 일정',
                        children: contact.desiredDate ?? '미지정',
                      },
                    ]}
                  />
                  <Button onClick={() => contacts.clear()}>연락처 닫기</Button>
                </>
              ) : (
                <>
                  <Typography.Paragraph type="secondary">
                    확인 시 접근 이력이 남아요. 화면을 떠나면 연락처를 지워요.
                  </Typography.Paragraph>
                  <Button
                    loading={reading}
                    disabled={selected.lifecycle !== 'ACTIVE'}
                    onClick={() => void read()}
                  >
                    연락처 확인
                  </Button>
                </>
              )}
            </Card>
            <Space wrap>
              {availableActions(selected).map((kind) => (
                <Button
                  key={kind}
                  disabled={pending}
                  type={kind === 'DELIVER' ? 'primary' : 'default'}
                  onClick={() => {
                    setConfirmed(false);
                    setAction(kind);
                  }}
                >
                  {ACTION_LABELS[kind]}
                </Button>
              ))}
            </Space>
            <Alert
              type="info"
              showIcon
              title="상담 목적 달성은 거래 성사나 입금 확인이 아니에요. 업체 수락·유효 판정·과금 정책은 아직 적용하지 않아요."
            />
          </Space>
        ) : null}
      </Drawer>
      <Modal
        title={action ? ACTION_LABELS[action] : ''}
        open={!!action && !!selected}
        onCancel={() => {
          if (!pending) setAction(null);
        }}
        onOk={() => void execute()}
        confirmLoading={pending}
        okButtonProps={{ disabled: !confirmed || pending }}
        okText="사실 기록"
        cancelText="취소"
      >
        <Typography.Paragraph>
          {action === 'DELIVER'
            ? '이 버튼은 메시지를 보내지 않아요. 동의한 업체에 직접 전달한 뒤에만 기록해 주세요.'
            : action?.startsWith('DELETION_')
              ? '삭제가 필요한 상태와 실제 요청·확인한 상태는 달라요. 실제 수행한 사실만 기록해 주세요.'
              : '실제로 확인한 결과만 기록해 주세요.'}
        </Typography.Paragraph>
        <Checkbox checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)}>
          선택 업체 #{selected?.businessId}에 대한 해당 사실을 확인했어요.
        </Checkbox>
      </Modal>
    </>
  );
}
