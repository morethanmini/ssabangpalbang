import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  App as AntApp,
  Button,
  Card,
  Descriptions,
  Flex,
  Form,
  Input,
  InputNumber,
  Radio,
  Table,
  Tag,
  Typography,
} from 'antd';
import { useState } from 'react';

import { describeApiError, describeQueryError } from '@/api/apiErrors';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import {
  getVisitCertification,
  overrideVisitCertification,
  verificationKeys,
} from '@/features/verifications/api';
import {
  VERIFICATION_ERROR_COPY,
  VISIT_ACTION_LABEL,
  VISIT_SOURCE_LABEL,
} from '@/features/verifications/model';
import {
  VISIT_ACTIONS,
  type VisitAction,
  type VisitCertification,
  type VisitOverride,
  type VisitParticipation,
} from '@/features/verifications/types';
import { EMPTY_LABEL, formatDateTime } from '@/utils/format';

export interface VisitTarget {
  memberId: number;
  apartmentId: number;
}

/**
 * 스터디 임장 인증 확인·보정(BE-073, PM-025 #8). 계산값을 덮는 예외 이력만 남기고 원래 참여 기록은 바꾸지 않습니다.
 * 회원·단지 목록 API 가 없어 ID 로 찾습니다(거주 증빙 상세의 "임장 인증 보기"로 채워서 올 수 있음).
 */
export function VisitCertificationTab({ initial }: { initial: VisitTarget | null }) {
  const [target, setTarget] = useState<VisitTarget | null>(initial);
  const [form] = Form.useForm<{ memberId: number; apartmentId: number }>();

  return (
    <Flex vertical gap={16}>
      <Card size="small">
        <Form
          form={form}
          layout="inline"
          initialValues={initial ?? undefined}
          onFinish={(values) =>
            setTarget({ memberId: values.memberId, apartmentId: values.apartmentId })
          }
        >
          <Form.Item
            name="memberId"
            label="회원 ID"
            rules={[{ required: true, message: '회원 ID' }]}
          >
            <InputNumber min={1} precision={0} style={{ width: 140 }} />
          </Form.Item>
          <Form.Item
            name="apartmentId"
            label="아파트 ID"
            rules={[{ required: true, message: '아파트 ID' }]}
          >
            <InputNumber min={1} precision={0} style={{ width: 140 }} />
          </Form.Item>
          <Button type="primary" htmlType="submit">
            조회
          </Button>
        </Form>
      </Card>
      {target && (
        <VisitCertificationView key={`${target.memberId}-${target.apartmentId}`} target={target} />
      )}
    </Flex>
  );
}

function VisitCertificationView({ target }: { target: VisitTarget }) {
  const query = useQuery({
    queryKey: verificationKeys.visit(target.memberId, target.apartmentId),
    queryFn: ({ signal }) => getVisitCertification(target.memberId, target.apartmentId, signal),
    retry: false,
  });
  if (query.isLoading) return <Card size="small" loading />;
  if (query.isError || !query.data)
    return (
      <QueryErrorResult
        error={query.error}
        onRetry={() => void query.refetch()}
        notFoundTitle={describeQueryError(query.error, VERIFICATION_ERROR_COPY) ?? undefined}
      />
    );
  return <VisitCertificationDetail data={query.data} />;
}

function VisitCertificationDetail({ data }: { data: VisitCertification }) {
  const { message, modal } = AntApp.useApp();
  const queryClient = useQueryClient();
  const [form] = Form.useForm<{ action: VisitAction; reason: string }>();

  const save = useMutation({
    mutationFn: overrideVisitCertification,
    onSuccess: (next) => {
      queryClient.setQueryData(verificationKeys.visit(next.memberId, next.apartmentId), next);
      form.resetFields();
      if (next.changed) message.success('보정을 저장했어요. 앱의 리뷰 표시에 바로 반영돼요.');
      else message.info('이미 같은 상태라 새 이력은 남지 않았어요.');
    },
    onError: (error) => {
      const text = describeApiError(error, VERIFICATION_ERROR_COPY);
      if (text) message.error(text);
    },
  });

  const submit = (values: { action: VisitAction; reason: string }) =>
    modal.confirm({
      title: `임장 인증 ${VISIT_ACTION_LABEL[values.action]}`,
      content: '사유와 처리자가 이력에 남고, 원래 참여 기록은 바뀌지 않아요. 저장할까요?',
      okText: '저장',
      cancelText: '취소',
      onOk: () =>
        save
          .mutateAsync({
            memberId: data.memberId,
            apartmentId: data.apartmentId,
            action: values.action,
            reason: values.reason.trim(),
          })
          // 실패 안내는 onError 가 한다. 확인 창은 닫고 처리되지 않은 rejection 을 남기지 않는다.
          .catch(() => undefined),
    });

  return (
    <Flex vertical gap={16}>
      <Descriptions size="small" column={1} bordered>
        <Descriptions.Item label="지금 상태">
          <Tag color={data.certified ? 'green' : 'default'}>
            {data.certified ? '임장 인증됨' : '인증 아님'}
          </Tag>
          {VISIT_SOURCE_LABEL[data.source]} 기준
        </Descriptions.Item>
        <Descriptions.Item label="참여 기록만 보면">
          {data.participated ? '인증 조건 충족' : '조건 미충족'}
        </Descriptions.Item>
        <Descriptions.Item label="회원·아파트">
          #{data.memberId} · 아파트 #{data.apartmentId}
        </Descriptions.Item>
      </Descriptions>

      <div>
        <Typography.Title level={5}>실제 참여(위치 확인 통과 후 끝까지 마친 임장)</Typography.Title>
        <Table<VisitParticipation>
          size="small"
          rowKey="fieldSessionId"
          pagination={false}
          dataSource={data.participations}
          locale={{ emptyText: '참여 기록 없음' }}
          columns={[
            { title: '임장', render: (_, p) => `#${p.fieldSessionId} (스터디 #${p.studyId})` },
            { title: '시작', render: (_, p) => formatDateTime(p.startedAt) },
            { title: '종료', render: (_, p) => formatDateTime(p.endedAt) },
            {
              title: '머문 시간',
              render: (_, p) =>
                p.stayDurationSec == null ? EMPTY_LABEL : `${Math.round(p.stayDurationSec / 60)}분`,
            },
          ]}
        />
      </div>

      <div>
        <Typography.Title level={5}>보정 이력</Typography.Title>
        <Table<VisitOverride>
          size="small"
          rowKey="overrideId"
          pagination={false}
          dataSource={data.overrides}
          locale={{ emptyText: '보정 이력 없음' }}
          columns={[
            { title: '시각', render: (_, h) => formatDateTime(h.createdAt) },
            { title: '보정', render: (_, h) => VISIT_ACTION_LABEL[h.action] },
            { title: '처리자', render: (_, h) => h.adminLoginId ?? EMPTY_LABEL },
            { title: '사유', dataIndex: 'reason' },
          ]}
        />
      </div>

      <Card size="small" title="보정하기">
        <Alert
          style={{ marginBottom: 12 }}
          type="info"
          showIcon
          title="GPS 오차·기기 문제처럼 사람이 확인한 경우에만 보정해요. 사유에 개인정보를 쓰지 마세요."
        />
        <Form form={form} layout="vertical" onFinish={submit}>
          <Form.Item
            name="action"
            label="보정"
            rules={[{ required: true, message: '보정을 골라 주세요' }]}
          >
            <Radio.Group
              options={VISIT_ACTIONS.map((value) => ({ value, label: VISIT_ACTION_LABEL[value] }))}
            />
          </Form.Item>
          <Form.Item
            name="reason"
            label="사유"
            rules={[
              { required: true, whitespace: true, message: '사유를 적어 주세요' },
              { max: 500, message: '500자까지 쓸 수 있어요' },
            ]}
          >
            <Input.TextArea rows={3} maxLength={500} showCount />
          </Form.Item>
          <Button type="primary" htmlType="submit" loading={save.isPending}>
            저장
          </Button>
        </Form>
      </Card>
    </Flex>
  );
}
