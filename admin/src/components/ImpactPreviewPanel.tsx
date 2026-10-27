import { Alert, Button, Card, Checkbox, Flex, Typography } from 'antd';
import { useState, type ReactNode } from 'react';

import { BRAND } from '@/brand';

import { ServerWarningList, type ServerWarning } from './ServerWarningList';

/**
 * 되돌릴 수 없는 작업(전환·별개 확정·병합·이관)의 확인 단계.
 * 변경 대상·보존 참조·결과(children)와 경고를 보여 준 뒤, 확인 체크(acknowledgeLabel 이 있으면 필수)를 해야 실행할 수 있습니다.
 * 실행 버튼은 confirming 동안 loading+비활성이고, 처리기도 confirming 이면 바로 반환합니다(중복 제출 방지).
 * 확인 체크를 처음부터 다시 받으려면 부모가 key 를 바꿔 다시 그립니다.
 */
export function ImpactPreviewPanel({
  title,
  children,
  warnings,
  warningLabels,
  emphasize,
  acknowledgeLabel,
  confirmLabel,
  onConfirm,
  confirming,
  disabled,
  disabledReason,
  danger = true,
}: {
  title: ReactNode;
  children?: ReactNode;
  warnings?: readonly ServerWarning[];
  warningLabels?: Record<string, string>;
  emphasize?: readonly string[];
  acknowledgeLabel?: ReactNode;
  confirmLabel: ReactNode;
  onConfirm: () => void;
  confirming: boolean;
  disabled?: boolean;
  disabledReason?: ReactNode;
  danger?: boolean;
}) {
  const [acknowledged, setAcknowledged] = useState(false);
  const needsAck = acknowledgeLabel !== undefined && acknowledgeLabel !== null;
  const blocked = Boolean(disabled) || (needsAck && !acknowledged);

  const handleConfirm = () => {
    if (confirming || blocked) return;
    onConfirm();
  };

  return (
    <Card
      variant="borderless"
      title={title}
      style={{ border: `1px solid ${BRAND.border}` }}
      styles={{ body: { display: 'flex', flexDirection: 'column', gap: 16 } }}
    >
      {children}
      {warnings && warnings.length > 0 && (
        <ServerWarningList warnings={warnings} labels={warningLabels} emphasize={emphasize} />
      )}
      {disabled && disabledReason && <Alert type="warning" showIcon title={disabledReason} />}
      <Flex align="center" justify="space-between" gap={16} wrap>
        {needsAck ? (
          <Checkbox
            checked={acknowledged}
            disabled={confirming}
            onChange={(event) => setAcknowledged(event.target.checked)}
          >
            <Typography.Text strong>{acknowledgeLabel}</Typography.Text>
          </Checkbox>
        ) : (
          <span />
        )}
        <Button
          type="primary"
          danger={danger}
          loading={confirming}
          disabled={blocked || confirming}
          onClick={handleConfirm}
        >
          {confirmLabel}
        </Button>
      </Flex>
    </Card>
  );
}
