import { Tabs } from 'antd';
import { useState } from 'react';

import { PageHeader } from '@/components/PageHeader';

import { ResidenceApplicationsTab } from './ResidenceApplicationsTab';
import { VisitCertificationTab, type VisitTarget } from './VisitCertificationTab';

type TabKey = 'residence' | 'visit';

/**
 * 거주 증빙 심사·임장 인증 보정(FE-039). REVIEW 메뉴.
 * 거주 증빙은 지정 심사자만(서버 403), 임장 인증 보정은 REVIEW 권한이면 됩니다(BE-073).
 */
export function VerificationsPage() {
  const [tab, setTab] = useState<TabKey>('residence');
  const [visitTarget, setVisitTarget] = useState<VisitTarget | null>(null);

  const openVisit = (target: VisitTarget) => {
    setVisitTarget(target);
    setTab('visit');
  };

  return (
    <>
      <PageHeader
        title="거주 증빙 심사·임장 인증 보정"
        description="리뷰의 점수·본문은 고치지 않아요. 원본·확인된 이름은 열 때마다 열람 기록이 남고, 다운로드는 제공하지 않아요."
      />
      <Tabs
        activeKey={tab}
        onChange={(key) => setTab(key as TabKey)}
        items={[
          {
            key: 'residence',
            label: '거주 증빙 심사',
            children: <ResidenceApplicationsTab onOpenVisit={openVisit} />,
          },
          {
            key: 'visit',
            label: '임장 인증 보정',
            children: (
              <VisitCertificationTab
                key={visitTarget ? `${visitTarget.memberId}-${visitTarget.apartmentId}` : 'empty'}
                initial={visitTarget}
              />
            ),
          },
        ]}
      />
    </>
  );
}
