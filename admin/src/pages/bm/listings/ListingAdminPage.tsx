import { Card, Tabs } from 'antd';
import { useSearchParams } from 'react-router-dom';

import { SOFT_SHADOW } from '@/brand';
import { PageHeader } from '@/components/PageHeader';

import { BrokerOfficeTab } from './BrokerOfficeTab';
import { ListingTab } from './ListingTab';

const TABS = [
  { key: 'offices', label: '중개사무소', children: <BrokerOfficeTab /> },
  { key: 'listings', label: '매물', children: <ListingTab /> },
];

/** 중개사·매물(FE-036). 탭 이름은 주소(?tab=)에 남겨 새로고침해도 유지합니다. */
export function ListingAdminPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const tab = TABS.some((item) => item.key === searchParams.get('tab'))
    ? (searchParams.get('tab') as string)
    : TABS[0].key;

  return (
    <>
      <PageHeader
        title="중개사·매물"
        description="계약한 공인중개사의 사무소를 확인하고 매물을 검수해요. 앱 중개사·매물 노출 기능이 켜지기 전까지는 사용자에게 보이지 않아요."
      />
      <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
        <Tabs
          activeKey={tab}
          items={TABS}
          destroyOnHidden
          onChange={(key) => setSearchParams(key === TABS[0].key ? {} : { tab: key })}
        />
      </Card>
    </>
  );
}
