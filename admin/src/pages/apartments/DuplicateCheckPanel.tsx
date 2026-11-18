import { SafetyCertificateOutlined } from '@ant-design/icons';
import { Alert, Button, Card, Checkbox, Flex, Table, Tag, Typography } from 'antd';
import { Link } from 'react-router-dom';

import type { DuplicateCandidate, DuplicateCheckRequest, KaptLoadFailure } from '@/api/apartments';
import { describeApiError } from '@/api/apiErrors';
import { ApartmentSourceTag } from '@/components/apartment/ApartmentSourceTag';
import { CompareCard } from '@/components/CompareCard';
import { BRAND } from '@/brand';

import { normalizeAddress, type DuplicateCheckState, type RegistrationGate } from './apartmentForm';
import {
  DUPLICATE_CHECK_COPY,
  KAPT_LOAD_FAILED_GUIDE,
  KAPT_LOAD_FAILURE_REASON_LABELS,
  MATCHED_BY_LABELS,
  VERDICT_COPY,
} from './copy';
import { MatchingWarningAlert } from './MatchingWarningAlert';

/**
 * 서버 중복 확인 판정 패널. 판정 3종(후보 없음·중복 의심·적재 실패)을 서로 다른 색·제목·설명으로 보여 줍니다.
 * 확인한 입력(이름·주소·법정동코드)이 바뀌면 "다시 확인" 상태가 됩니다.
 */
export function DuplicateCheckPanel({
  gate,
  check,
  input,
  confirmedIds,
  onToggleConfirm,
  onUseExisting,
  onCheck,
  checking,
  checkError,
  candidatesChanged,
  disabled,
  notCheckedText,
}: {
  gate: RegistrationGate;
  check: DuplicateCheckState | null;
  input: DuplicateCheckRequest;
  confirmedIds: ReadonlySet<number>;
  onToggleConfirm: (apartmentId: number, checked: boolean) => void;
  onUseExisting: (apartmentId: number) => void;
  onCheck: () => void;
  checking: boolean;
  checkError: unknown;
  candidatesChanged: boolean;
  disabled?: boolean;
  /** 확인 전 안내(기본: DUPLICATE_CHECK_COPY.notChecked). 지도 검색 배치는 자동 확인 안내 */
  notCheckedText?: string;
}) {
  const result = check?.result ?? null;
  const stale = gate === 'STALE';

  return (
    <Card
      title={
        <Flex align="center" gap={8}>
          <SafetyCertificateOutlined />
          서버 중복 확인
        </Flex>
      }
      extra={
        <Button
          type={result && !stale ? 'default' : 'primary'}
          loading={checking}
          disabled={disabled}
          onClick={onCheck}
        >
          {result ? '다시 확인' : '중복 확인'}
        </Button>
      }
      variant="borderless"
      style={{ border: `1px solid ${BRAND.border}` }}
      styles={{ body: { display: 'flex', flexDirection: 'column', gap: 12 } }}
    >
      {checkError ? <Alert type="error" showIcon title={describeApiError(checkError)} /> : null}
      {!result && (
        <Typography.Text style={{ color: BRAND.muted }}>
          {notCheckedText ?? DUPLICATE_CHECK_COPY.notChecked}
        </Typography.Text>
      )}
      {result && stale && (
        <Alert
          type="warning"
          showIcon
          title={DUPLICATE_CHECK_COPY.stale}
          description="아래는 이전 입력으로 확인한 결과예요."
        />
      )}
      {result && candidatesChanged && !stale && (
        <Alert type="warning" showIcon title={DUPLICATE_CHECK_COPY.candidatesChanged} />
      )}

      {result && (
        <div style={stale ? { opacity: 0.5 } : undefined}>
          <Flex vertical gap={12}>
            <VerdictAlert verdict={result.verdict} />
            {result.kaptLoadFailures.length > 0 && (
              <KaptLoadFailureTable failures={result.kaptLoadFailures} />
            )}
            {result.candidates.length > 0 && (
              <Flex vertical gap={12}>
                {result.candidates.map((candidate) => (
                  <CandidateCard
                    key={candidate.apartmentId}
                    candidate={candidate}
                    input={input}
                    confirmable={result.verdict === 'DUPLICATE_SUSPECTED' && !stale}
                    confirmed={confirmedIds.has(candidate.apartmentId)}
                    onToggle={(checked) => onToggleConfirm(candidate.apartmentId, checked)}
                    onUse={() => onUseExisting(candidate.apartmentId)}
                    disabled={disabled}
                  />
                ))}
                {result.verdict === 'DUPLICATE_SUSPECTED' && gate === 'NEEDS_CONFIRMATION' && (
                  <Typography.Text style={{ color: BRAND.warning }}>
                    {DUPLICATE_CHECK_COPY.confirmAll}
                  </Typography.Text>
                )}
              </Flex>
            )}
            <MatchingWarningAlert
              warning={result.matchingWarning}
              title="등록하면 기존 거래 매칭이 바뀔 수 있어요"
            />
          </Flex>
        </div>
      )}
    </Card>
  );
}

function VerdictAlert({ verdict }: { verdict: DuplicateCheckState['result']['verdict'] }) {
  const copy = VERDICT_COPY[verdict];
  return (
    <Alert
      type={copy.tone}
      showIcon
      title={<Typography.Text strong>{copy.title}</Typography.Text>}
      description={
        <>
          {copy.description}
          {verdict === 'KAPT_LOAD_FAILED' && (
            <Typography.Paragraph style={{ margin: '6px 0 0' }}>
              {KAPT_LOAD_FAILED_GUIDE}
            </Typography.Paragraph>
          )}
        </>
      }
    />
  );
}

function KaptLoadFailureTable({ failures }: { failures: KaptLoadFailure[] }) {
  return (
    <Table<KaptLoadFailure>
      size="small"
      rowKey="gapId"
      pagination={false}
      dataSource={failures}
      columns={[
        { title: 'K-apt 단지코드', dataIndex: 'kaptCode' },
        {
          title: 'K-apt 단지명',
          dataIndex: 'kaptName',
          render: (value: string | null) => value ?? '—',
        },
        {
          title: '사유',
          dataIndex: 'reasonCode',
          render: (value: KaptLoadFailure['reasonCode']) => (
            <Tag style={{ color: BRAND.error, background: BRAND.errorBackground }}>
              {KAPT_LOAD_FAILURE_REASON_LABELS[value] ?? value}
            </Tag>
          ),
        },
        { title: '결손 id(gapId)', dataIndex: 'gapId' },
      ]}
    />
  );
}

function CandidateCard({
  candidate,
  input,
  confirmable,
  confirmed,
  onToggle,
  onUse,
  disabled,
}: {
  candidate: DuplicateCandidate;
  input: DuplicateCheckRequest;
  confirmable: boolean;
  confirmed: boolean;
  onToggle: (checked: boolean) => void;
  onUse: () => void;
  disabled?: boolean;
}) {
  return (
    <CompareCard
      title={
        <Flex align="center" gap={8} wrap>
          <Link to={`/apartments/${candidate.apartmentId}`} target="_blank" rel="noreferrer">
            #{candidate.apartmentId} {candidate.name}
          </Link>
          <ApartmentSourceTag source={candidate.source} />
          <Tag>{MATCHED_BY_LABELS[candidate.matchedBy] ?? candidate.matchedBy}</Tag>
        </Flex>
      }
      extra={
        <Flex align="center" gap={12}>
          <Button size="small" type="primary" ghost disabled={disabled} onClick={onUse}>
            이 단지 사용
          </Button>
          {confirmable && (
            <Checkbox
              checked={confirmed}
              disabled={disabled}
              onChange={(event) => onToggle(event.target.checked)}
            >
              별개 단지임을 확인
            </Checkbox>
          )}
        </Flex>
      }
      leftTitle="입력값"
      rightTitle="기존 단지 후보"
      rows={[
        {
          label: '단지명',
          left: input.name || '—',
          right: candidate.name,
          differs: input.name !== candidate.name,
        },
        {
          label: '주소',
          left: input.address || '—',
          right: candidate.address ?? '—',
          differs: normalizeAddress(input.address) !== normalizeAddress(candidate.address),
        },
        {
          label: '출처',
          left: '수동 등록(새로)',
          right: <ApartmentSourceTag source={candidate.source} />,
        },
      ]}
    />
  );
}
