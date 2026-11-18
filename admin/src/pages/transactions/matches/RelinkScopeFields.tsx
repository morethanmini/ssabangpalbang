import { ReloadOutlined } from '@ant-design/icons';
import { Alert, AutoComplete, Button, Flex, Form, Radio, Table, Typography } from 'antd';
import { Link } from 'react-router-dom';

import { describeQueryError, isForbiddenError } from '@/api/apiErrors';
import type { MatchRuleItem } from '@/api/matchRules';
import type { TransactionLinkItem } from '@/api/transactionLinks';
import { BRAND } from '@/brand';
import { formatAdminId, formatDateTime, formatNumber } from '@/utils/format';

import { ApartmentIdLabel } from './ApartmentIdLabel';
import { RELINK_COPY, dongRulePrecedenceCopy } from './copy';
import { scopeLabel } from './labels';
import { buildLinkDetailUrl, linkKey, toLinkRef } from './linkReview';
import { MatchMethodTags, ReviewStatusTag, ToneTag } from './LinkTags';
import { APT_DONG_MAX, dongRulesOf, isActiveRule, type FetchedTableState } from './relinkForm';
import type { RelinkScopeChoice } from './relinkLink';

/** 조회 실패 안내(빈 결과로 보이지 않게). 403 이면 다시 시도 버튼 없음 */
function LoadFailed({
  title,
  error,
  onRetry,
}: {
  title: string;
  error: unknown;
  onRetry: () => void;
}) {
  return (
    <Alert
      type="warning"
      showIcon
      title={title}
      description={describeQueryError(error)}
      action={
        isForbiddenError(error) ? undefined : (
          <Button size="small" icon={<ReloadOutlined />} onClick={onRetry}>
            다시 시도
          </Button>
        )
      }
    />
  );
}

/**
 * 이 aptSeq 의 현재 상태: 연결된 아파트(저장 거래 묶음)와 살아 있는 규칙.
 * 조회가 실패하면(받은 값 없음) "없어요" 대신 실패 안내를 보여 줍니다.
 */
export function RelinkCurrentState({
  links,
  linksState,
  linksError,
  onRetryLinks,
  rules,
  rulesState,
  rulesError,
  onRetryRules,
}: {
  links: TransactionLinkItem[] | undefined;
  linksState: FetchedTableState;
  linksError: unknown;
  onRetryLinks: () => void;
  rules: MatchRuleItem[] | undefined;
  rulesState: FetchedTableState;
  rulesError: unknown;
  onRetryRules: () => void;
}) {
  const activeRules = (rules ?? []).filter(isActiveRule);
  const linksLoading = linksState === 'loading';
  const rulesLoading = rulesState === 'loading';
  return (
    <Flex vertical gap={12}>
      {linksState === 'error' ? (
        <LoadFailed title={RELINK_COPY.linksLoadFailed} error={linksError} onRetry={onRetryLinks} />
      ) : (
        <Table<TransactionLinkItem>
          size="small"
          rowKey={linkKey}
          loading={linksLoading}
          pagination={false}
          title={() => '지금 연결된 아파트(저장 거래 묶음)'}
          locale={{ emptyText: linksLoading ? ' ' : RELINK_COPY.noLinks }}
          dataSource={links}
          scroll={{ x: 760 }}
          columns={[
            {
              title: '연결 동',
              dataIndex: 'aptDong',
              width: 100,
              render: (v: string) => scopeLabel(v),
            },
            {
              title: '아파트',
              render: (_, item) => (
                <Link to={`/apartments/${item.apartment.id}`}>
                  {item.apartment.name} #{item.apartment.id}
                </Link>
              ),
            },
            {
              title: '거래 수',
              dataIndex: 'transactionCount',
              width: 80,
              align: 'right',
              render: (v: number) => formatNumber(v),
            },
            {
              title: '방식',
              width: 160,
              render: (_, item) => <MatchMethodTags methods={item.matchMethods} />,
            },
            {
              title: '검수',
              width: 110,
              render: (_, item) => <ReviewStatusTag status={item.reviewStatus} />,
            },
            {
              title: '',
              width: 70,
              render: (_, item) => <Link to={buildLinkDetailUrl(toLinkRef(item))}>자세히</Link>,
            },
          ]}
        />
      )}
      {rulesState === 'error' ? (
        <LoadFailed
          title={RELINK_COPY.rulesTableLoadFailed}
          error={rulesError}
          onRetry={onRetryRules}
        />
      ) : (
        <Table<MatchRuleItem>
          size="small"
          rowKey="id"
          loading={rulesLoading}
          pagination={false}
          title={() => '살아 있는 수동 규칙'}
          locale={{ emptyText: rulesLoading ? ' ' : RELINK_COPY.noRules }}
          dataSource={activeRules}
          columns={[
            { title: '규칙', dataIndex: 'id', width: 80, render: (id: number) => `#${id}` },
            {
              title: '범위',
              dataIndex: 'aptDong',
              width: 100,
              render: (v: string) => scopeLabel(v),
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
              title: '만든 이',
              dataIndex: 'createdBy',
              width: 110,
              render: (v: number | null) => formatAdminId(v),
            },
            {
              title: '수정 시각',
              dataIndex: 'updatedAt',
              width: 150,
              render: (v: string) => formatDateTime(v),
            },
          ]}
        />
      )}
    </Flex>
  );
}

/** 범위: 단지 전체 / 특정 동(명시적으로 고름). 동 제안 = 살아 있는 동 규칙의 동 + 연결 동 */
export function RelinkScopeFields({
  aptSeq,
  scope,
  onChange,
  links,
  rules,
  disabled,
  fromUnmatched,
  aptDongError,
}: {
  aptSeq: string;
  scope: RelinkScopeChoice | null;
  onChange: (scope: RelinkScopeChoice | null) => void;
  links: TransactionLinkItem[] | undefined;
  rules: MatchRuleItem[] | undefined;
  disabled: boolean;
  fromUnmatched: boolean;
  aptDongError: string | null;
}) {
  const dongRules = dongRulesOf(rules ?? [], aptSeq);
  const suggestions = [
    ...new Set([
      ...dongRules.map((rule) => rule.aptDong.trim()),
      ...(links ?? []).map((link) => link.aptDong.trim()).filter(Boolean),
    ]),
  ];

  return (
    <Flex vertical gap={8}>
      <Typography.Text style={{ color: BRAND.muted }}>{RELINK_COPY.scopeNote}</Typography.Text>
      {fromUnmatched && scope && (
        <span>
          <ToneTag tone="info">{RELINK_COPY.prefilledScopeTag}</ToneTag>
        </span>
      )}
      <Radio.Group
        value={scope?.kind ?? null}
        disabled={disabled}
        onChange={(event) =>
          onChange(
            event.target.value === 'COMPLEX'
              ? { kind: 'COMPLEX' }
              : { kind: 'DONG', aptDong: scope?.kind === 'DONG' ? scope.aptDong : '' },
          )
        }
        options={[
          { value: 'COMPLEX', label: '단지 전체' },
          { value: 'DONG', label: '특정 동' },
        ]}
      />
      {scope?.kind === 'DONG' && (
        <Form.Item
          label="동"
          required
          validateStatus={aptDongError ? 'error' : undefined}
          help={aptDongError ?? RELINK_COPY.dongScopeNote}
          style={{ marginBottom: 0, maxWidth: 320 }}
        >
          <AutoComplete
            value={scope.aptDong}
            disabled={disabled}
            maxLength={APT_DONG_MAX}
            placeholder="예: 101"
            options={suggestions.map((value) => ({ value, label: scopeLabel(value) }))}
            onChange={(value: string) => onChange({ kind: 'DONG', aptDong: value })}
            allowClear
          />
        </Form.Item>
      )}
      {scope?.kind === 'COMPLEX' && (
        <Flex vertical gap={4}>
          <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
            {RELINK_COPY.complexScopeNote}
          </Typography.Text>
          {dongRules.map((rule) => (
            <Typography.Text key={rule.id} style={{ fontSize: 12, color: BRAND.warning }}>
              {dongRulePrecedenceCopy(rule.aptDong.trim(), rule.id, rule.apartmentId)}
              {' ('}
              <ApartmentIdLabel id={rule.apartmentId} link={false} />)
            </Typography.Text>
          ))}
        </Flex>
      )}
      {scope && (
        <Button
          type="link"
          size="small"
          style={{ alignSelf: 'flex-start', padding: 0 }}
          disabled={disabled}
          onClick={() => onChange(null)}
        >
          범위 선택 지우기
        </Button>
      )}
    </Flex>
  );
}
