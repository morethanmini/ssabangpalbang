import { PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { useQuery } from '@tanstack/react-query';
import { Alert, Button, Flex, Form, Input, Radio, Skeleton, Typography } from 'antd';
import { useNavigate } from 'react-router-dom';

import { apartmentKeys, getApartment } from '@/api/apartments';
import { describeQueryError, isForbiddenError } from '@/api/apiErrors';
import type { MatchRuleItem } from '@/api/matchRules';
import type { RelinkTargetType } from '@/api/relinks';
import type { TransactionLinkItem } from '@/api/transactionLinks';
import { BRAND } from '@/brand';
import { ApartmentSearchSelect } from '@/components/apartment/ApartmentSearchSelect';
import { ApartmentSourceTag } from '@/components/apartment/ApartmentSourceTag';
import { CompareCard } from '@/components/CompareCard';
import { toCompareCardRows } from '@/components/MatchKeyText';

import { ApartmentIdLabel } from './ApartmentIdLabel';
import { RELINK_COPY } from './copy';
import { RELINK_OPERATION_LABELS, RELINK_TARGET_DESCRIPTIONS } from './labels';
import { compareRowsForCandidate } from './linkReview';
import { needsApartment, validateYearMonthRange } from './relinkForm';

export type RulesState = 'idle' | 'loading' | 'error' | 'ready';

/** 목표 종류(규칙 유무로 좁힘)·대상 아파트·기간(재판정만) */
export function RelinkTargetFields({
  available,
  rulesState,
  rulesError,
  onRetryRules,
  scopeChosen,
  type,
  typeMismatch,
  onTypeChange,
  scopeRule,
  apartmentId,
  onApartmentChange,
  quickPickIds,
  sampleLink,
  registerUrl,
  fromYm,
  toYm,
  onPeriodChange,
  disabled,
  fieldErrors,
}: {
  available: RelinkTargetType[];
  rulesState: RulesState;
  rulesError: unknown;
  onRetryRules: () => void;
  scopeChosen: boolean;
  type: RelinkTargetType | null;
  typeMismatch: boolean;
  onTypeChange: (type: RelinkTargetType) => void;
  scopeRule: MatchRuleItem | null;
  apartmentId: number | null;
  onApartmentChange: (id: number | null) => void;
  quickPickIds: number[];
  sampleLink: TransactionLinkItem | null;
  registerUrl: string;
  fromYm: string;
  toYm: string;
  onPeriodChange: (period: { fromYm: string; toYm: string }) => void;
  disabled: boolean;
  fieldErrors: Partial<Record<'targetType' | 'apartmentId' | 'fromYm' | 'toYm', string>>;
}) {
  const navigate = useNavigate();

  if (!scopeChosen) {
    return (
      <Typography.Text style={{ color: BRAND.muted }}>{RELINK_COPY.chooseScope}</Typography.Text>
    );
  }
  if (rulesState === 'loading' || rulesState === 'idle')
    return <Skeleton active paragraph={{ rows: 2 }} />;
  if (rulesState === 'error') {
    return (
      <Alert
        type="warning"
        showIcon
        title={RELINK_COPY.rulesLoadFailed}
        description={describeQueryError(rulesError)}
        action={
          isForbiddenError(rulesError) ? undefined : (
            <Button size="small" icon={<ReloadOutlined />} onClick={onRetryRules}>
              다시 시도
            </Button>
          )
        }
      />
    );
  }

  const periodErrors = validateYearMonthRange(fromYm, toYm);
  const fromError = fieldErrors.fromYm ?? periodErrors.fromYm;
  const toError = fieldErrors.toYm ?? periodErrors.toYm;

  return (
    <Flex vertical gap={12}>
      {scopeRule ? (
        <Typography.Text>
          지금 범위 규칙: #{scopeRule.id} → <ApartmentIdLabel id={scopeRule.apartmentId} />
        </Typography.Text>
      ) : (
        <Typography.Text style={{ color: BRAND.muted }}>{RELINK_COPY.noActiveRule}</Typography.Text>
      )}
      {typeMismatch && <Alert type="warning" showIcon title={RELINK_COPY.typeMismatch} />}
      <Form.Item
        label="목표"
        required
        validateStatus={fieldErrors.targetType ? 'error' : undefined}
        help={fieldErrors.targetType}
        style={{ marginBottom: 0 }}
      >
        <Radio.Group
          value={type && available.includes(type) ? type : null}
          disabled={disabled}
          onChange={(event) => onTypeChange(event.target.value as RelinkTargetType)}
        >
          <Flex vertical gap={6}>
            {available.map((value) => (
              <Radio key={value} value={value}>
                <Typography.Text strong>
                  {RELINK_OPERATION_LABELS[value]}
                  {(value === 'RULE_UPDATE' || value === 'RULE_RELEASE') && scopeRule
                    ? ` #${scopeRule.id}`
                    : ''}
                </Typography.Text>
                <Typography.Text style={{ color: BRAND.muted, marginLeft: 8, fontSize: 12 }}>
                  {RELINK_TARGET_DESCRIPTIONS[value]}
                </Typography.Text>
              </Radio>
            ))}
          </Flex>
        </Radio.Group>
      </Form.Item>

      {type && needsApartment(type) && available.includes(type) && (
        <Form.Item
          label="대상 아파트"
          required
          validateStatus={fieldErrors.apartmentId ? 'error' : undefined}
          help={fieldErrors.apartmentId}
          style={{ marginBottom: 0 }}
        >
          <Flex vertical gap={8}>
            <ApartmentSearchSelect
              value={apartmentId}
              disabled={disabled}
              onChange={(id) => onApartmentChange(id)}
            />
            {quickPickIds.length > 0 && (
              <Flex gap={6} wrap align="center">
                <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
                  {RELINK_COPY.quickPickTitle}
                </Typography.Text>
                {quickPickIds.map((id) => (
                  <Button
                    key={id}
                    size="small"
                    type={apartmentId === id ? 'primary' : 'default'}
                    disabled={disabled}
                    onClick={() => onApartmentChange(id)}
                  >
                    <ApartmentIdLabel id={id} link={false} />
                  </Button>
                ))}
              </Flex>
            )}
            <Flex gap={8} align="center" wrap>
              <Button
                size="small"
                icon={<PlusOutlined />}
                disabled={disabled}
                onClick={() => navigate(registerUrl)}
              >
                {RELINK_COPY.registerNew}
              </Button>
              <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
                등록하면 이 화면으로 돌아와 대상으로 선택돼요(사유는 다시 입력해야 해요).
              </Typography.Text>
            </Flex>
            {type === 'RULE_UPDATE' && scopeRule && apartmentId === scopeRule.apartmentId && (
              <Alert type="warning" showIcon title={RELINK_COPY.sameTargetAsRule} />
            )}
            {apartmentId !== null && sampleLink && (
              <TargetCompare link={sampleLink} apartmentId={apartmentId} />
            )}
          </Flex>
        </Form.Item>
      )}

      {type === 'REMATCH' ? (
        <Form.Item label="기간(선택)" extra={RELINK_COPY.periodNote} style={{ marginBottom: 0 }}>
          <Flex gap={8} align="flex-start" wrap>
            <Form.Item
              validateStatus={fromError ? 'error' : undefined}
              help={fromError}
              style={{ marginBottom: 0 }}
            >
              <Input
                style={{ width: 140 }}
                value={fromYm}
                disabled={disabled}
                maxLength={6}
                placeholder="From 202401"
                onChange={(event) =>
                  onPeriodChange({ fromYm: event.target.value.replace(/\D/g, ''), toYm })
                }
              />
            </Form.Item>
            <span style={{ lineHeight: '32px' }}>~</span>
            <Form.Item
              validateStatus={toError ? 'error' : undefined}
              help={toError}
              style={{ marginBottom: 0 }}
            >
              <Input
                style={{ width: 140 }}
                value={toYm}
                disabled={disabled}
                maxLength={6}
                placeholder="To 202412"
                onChange={(event) =>
                  onPeriodChange({ fromYm, toYm: event.target.value.replace(/\D/g, '') })
                }
              />
            </Form.Item>
          </Flex>
        </Form.Item>
      ) : (
        type !== null && (
          <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
            {RELINK_COPY.ruleNoPeriod}
          </Typography.Text>
        )
      )}
    </Flex>
  );
}

/** 원문 표본 ↔ 고른 대상 아파트 */
function TargetCompare({ link, apartmentId }: { link: TransactionLinkItem; apartmentId: number }) {
  const query = useQuery({
    queryKey: apartmentKeys.detail(apartmentId),
    queryFn: () => getApartment(apartmentId),
  });
  if (query.isLoading) return <Skeleton active paragraph={{ rows: 3 }} />;
  if (!query.data) {
    return (
      <Typography.Text style={{ color: BRAND.muted }}>
        <ApartmentIdLabel id={apartmentId} />
      </Typography.Text>
    );
  }
  return (
    <CompareCard
      title={
        <Flex align="center" gap={6}>
          <span>원문 표본 ↔ 대상</span>
          <ApartmentSourceTag source={query.data.source} />
        </Flex>
      }
      leftTitle="원문 표본"
      rightTitle={`#${apartmentId} ${query.data.name}`}
      rows={toCompareCardRows(compareRowsForCandidate(link, query.data))}
    />
  );
}
