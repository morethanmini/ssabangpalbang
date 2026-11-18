import { DeleteOutlined, SwapOutlined } from '@ant-design/icons';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { App as AntApp, Alert, Button, Empty, Flex, Modal, Table, Typography } from 'antd';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';

import { apartmentKeys } from '@/api/apartments';
import { hasErrorCode } from '@/api/apiErrors';
import {
  deleteMatchRule,
  matchRuleKeys,
  previewMatchRuleDelete,
  type MatchRuleItem,
} from '@/api/matchRules';
import { BRAND } from '@/brand';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { buildLinkListUrl } from '@/pages/transactions/matches/linkFilters';
import { isActiveRule } from '@/pages/transactions/matches/relinkForm';
import { buildRelinkUrl } from '@/pages/transactions/matches/relinkLink';
import { formatAdminId, formatDateTime } from '@/utils/format';

import {
  RULES_COPY,
  WORKSPACE_COPY,
  attachedCopy,
  deleteConfirmCopy,
  detachedAfterDeleteCopy,
  untouchedNotice,
} from './copy';
import { scopeLabel } from './labels';
import { deleteDetachedNotice, ruleRelinkPrefill } from './linkForm';
import type { RulesQueryState } from './LinkRulePanel';
import { LoadFailedAlert, SectionCard } from './parts';
import { describeUnmatchedError } from './unmatchedErrors';

type DeleteStep =
  | { kind: 'confirm'; rule: MatchRuleItem }
  | { kind: 'attached'; rule: MatchRuleItem; attached: number };

/**
 * 이 aptSeq 의 살아 있는 연결 규칙 + 삭제.
 * 삭제는 삭제 미리보기 → 붙은 저장 거래 0건이면 확인 후 DELETE, >0건이면 DELETE 없이 227 재연결(RULE_RELEASE)로 넘깁니다.
 * 미리보기 뒤 그 사이 거래가 붙어 삭제 응답 detachedTransactions >0 이면 미매칭으로 돌아간 건수를 경고하고 227 검수 링크를 줍니다.
 */
export function ActiveRulesTable({
  rules,
  returnTo,
}: {
  rules: RulesQueryState;
  returnTo: string | null;
}) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [step, setStep] = useState<DeleteStep | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [detached, setDetached] = useState<{ rule: MatchRuleItem; count: number } | null>(null);
  const previewMutation = useMutation({ mutationFn: (id: number) => previewMatchRuleDelete(id) });
  const deleteMutation = useMutation({ mutationFn: (id: number) => deleteMatchRule(id) });
  const busy = previewMutation.isPending || deleteMutation.isPending;
  const active = (rules.data ?? []).filter(isActiveRule);

  const refresh = () => void queryClient.invalidateQueries({ queryKey: apartmentKeys.all });

  const handleError = (caught: unknown) => {
    if (hasErrorCode(caught, 'MATCH_RULE_NOT_FOUND'))
      void queryClient.invalidateQueries({ queryKey: matchRuleKeys.all });
    setError(describeUnmatchedError(caught));
  };

  const startDelete = (rule: MatchRuleItem) =>
    singleFlight(async () => {
      if (busy) return;
      setError(null);
      setDetached(null);
      try {
        const preview = await previewMutation.mutateAsync(rule.id);
        if (preview.deleted) {
          message.info(RULES_COPY.alreadyDeleted);
          refresh();
          return;
        }
        setStep(
          preview.attachedTransactions > 0
            ? { kind: 'attached', rule, attached: preview.attachedTransactions }
            : { kind: 'confirm', rule },
        );
      } catch (caught) {
        handleError(caught);
      }
    });

  const confirmDelete = () =>
    singleFlight(async () => {
      if (busy || step?.kind !== 'confirm') return;
      try {
        const result = await deleteMutation.mutateAsync(step.rule.id);
        const notice = deleteDetachedNotice(result);
        if (notice === 'already') message.info(RULES_COPY.alreadyDeleted);
        else if (notice === 'deleted') message.success(RULES_COPY.deleted);
        else setDetached({ rule: step.rule, count: notice.detached });
        setStep(null);
        refresh();
      } catch (caught) {
        setStep(null);
        handleError(caught);
      }
    });

  return (
    <SectionCard title={WORKSPACE_COPY.rulesTitle}>
      {error && <Alert type="error" showIcon title={error} />}
      {detached && (
        <Alert
          type="warning"
          showIcon
          closable={{ onClose: () => setDetached(null) }}
          title={detachedAfterDeleteCopy(detached.rule.id, detached.count)}
          action={
            <Link to={buildLinkListUrl({ aptSeq: detached.rule.aptSeq })}>
              {WORKSPACE_COPY.linkReview}
            </Link>
          }
        />
      )}
      {rules.isError ? (
        <LoadFailedAlert
          title={WORKSPACE_COPY.rulesError}
          error={rules.error}
          onRetry={rules.refetch}
        />
      ) : (
        <Table<MatchRuleItem>
          size="small"
          rowKey="id"
          loading={rules.isLoading}
          dataSource={active}
          pagination={false}
          locale={{
            emptyText: rules.isLoading ? (
              ' '
            ) : (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={WORKSPACE_COPY.rulesEmpty} />
            ),
          }}
          columns={[
            { title: '규칙', dataIndex: 'id', width: 80, render: (id: number) => `#${id}` },
            {
              title: '범위',
              dataIndex: 'aptDong',
              width: 110,
              render: (value: string) => scopeLabel(value),
            },
            {
              title: '대상 아파트',
              render: (_, rule) => (
                <Link to={`/apartments/${rule.apartmentId}`}>
                  {rule.apartmentName ?? ''} #{rule.apartmentId}
                </Link>
              ),
            },
            {
              title: '만든 관리자',
              dataIndex: 'createdBy',
              width: 120,
              render: (value: number | null) => formatAdminId(value),
            },
            {
              title: '만든 시각',
              dataIndex: 'createdAt',
              width: 150,
              render: (value: string) => formatDateTime(value),
            },
            {
              title: '',
              width: 120,
              render: (_, rule) => (
                <Button
                  size="small"
                  danger
                  icon={<DeleteOutlined />}
                  loading={previewMutation.isPending && previewMutation.variables === rule.id}
                  disabled={busy}
                  onClick={() => void startDelete(rule)}
                >
                  {RULES_COPY.delete}
                </Button>
              ),
            },
          ]}
        />
      )}

      <Modal
        open={step !== null}
        title={step?.kind === 'attached' ? `규칙 #${step.rule.id}` : RULES_COPY.deleteConfirmTitle}
        onCancel={() => {
          if (!deleteMutation.isPending) setStep(null);
        }}
        destroyOnHidden
        mask={{ closable: !deleteMutation.isPending }}
        footer={
          step?.kind === 'confirm' ? (
            <Flex justify="flex-end" gap={8}>
              <Button disabled={deleteMutation.isPending} onClick={() => setStep(null)}>
                취소
              </Button>
              <Button
                type="primary"
                danger
                loading={deleteMutation.isPending}
                disabled={deleteMutation.isPending}
                onClick={() => void confirmDelete()}
              >
                {RULES_COPY.delete}
              </Button>
            </Flex>
          ) : step?.kind === 'attached' ? (
            <Flex justify="flex-end" gap={8}>
              <Button onClick={() => setStep(null)}>닫기</Button>
              <Button
                type="primary"
                icon={<SwapOutlined />}
                onClick={() =>
                  navigate(
                    buildRelinkUrl(ruleRelinkPrefill(step.rule, 'RULE_RELEASE'), {
                      from: 'unmatched',
                      returnTo: returnTo ?? undefined,
                    }),
                  )
                }
              >
                재연결 화면으로
              </Button>
            </Flex>
          ) : null
        }
      >
        {step && (
          <Flex vertical gap={8}>
            <Typography.Text>
              #{step.rule.id} · {scopeLabel(step.rule.aptDong)} → {step.rule.apartmentName ?? ''} #
              {step.rule.apartmentId}
            </Typography.Text>
            {step.kind === 'confirm' ? (
              <Typography.Text style={{ color: BRAND.label }}>
                {deleteConfirmCopy(step.rule.apartmentId)}
              </Typography.Text>
            ) : (
              <Alert
                type="warning"
                showIcon
                title={attachedCopy(step.attached)}
                description={untouchedNotice(step.attached)}
              />
            )}
          </Flex>
        )}
      </Modal>
    </SectionCard>
  );
}
