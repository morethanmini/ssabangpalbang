import { Card, Col, Empty, Row, Typography } from 'antd';
import { Link } from 'react-router-dom';

import { useAuth } from '@/auth/context';
import { buildVisibleMenu } from '@/menu';
import { ADMIN_ROUTES, MENU_GROUPS } from '@/routes';

/** 로그인 직후 첫 화면: 내 권한으로 쓸 수 있는 메뉴 바로가기 */
export function HomePage() {
  const { session } = useAuth();
  const groups = buildVisibleMenu(MENU_GROUPS, ADMIN_ROUTES, session);

  return (
    <>
      <Typography.Title level={3}>안녕하세요, {session?.name}님</Typography.Title>
      <Typography.Paragraph type="secondary">
        권한이 있는 메뉴만 보여요. 필요한 메뉴가 없으면 운영 담당자에게 권한을 요청해 주세요.
      </Typography.Paragraph>
      {groups.length === 0 ? (
        <Empty description="사용할 수 있는 메뉴가 없어요" />
      ) : (
        <Row gutter={[16, 16]}>
          {groups.map(({ group, items }) => (
            <Col key={group.key} xs={24} md={12} xl={8}>
              <Card
                title={
                  <span>
                    {group.icon} {group.label}
                  </span>
                }
              >
                {items.map((route) => (
                  <div key={route.path} style={{ paddingBlock: 4 }}>
                    <Link to={route.path}>{route.title}</Link>
                  </div>
                ))}
              </Card>
            </Col>
          ))}
        </Row>
      )}
    </>
  );
}
