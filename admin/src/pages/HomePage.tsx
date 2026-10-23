import { RightOutlined } from '@ant-design/icons';
import { Card, Col, Empty, Flex, Row, Typography } from 'antd';
import { Link } from 'react-router-dom';

import { useAuth } from '@/auth/context';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { buildVisibleMenu } from '@/menu';
import { ADMIN_ROUTES, MENU_GROUPS } from '@/routes';

const SYMBOL_SRC = `${import.meta.env.BASE_URL}symbol.png`;

/** 로그인 직후 첫 화면: 내 권한으로 쓸 수 있는 메뉴 바로가기 */
export function HomePage() {
  const { session } = useAuth();
  const groups = buildVisibleMenu(MENU_GROUPS, ADMIN_ROUTES, session);

  return (
    <Flex vertical gap={24}>
      <Flex
        align="center"
        justify="space-between"
        gap={16}
        style={{
          borderRadius: 24,
          padding: '28px 32px',
          background: `linear-gradient(120deg, ${BRAND.mint} 0%, ${BRAND.softGreen} 55%, #FFFFFF 100%)`,
          overflow: 'hidden',
        }}
      >
        <div>
          <h1 className="display-title" style={{ margin: 0, fontSize: 28, lineHeight: '36px' }}>
            안녕하세요, {session?.name}님
          </h1>
          <Typography.Paragraph style={{ margin: '8px 0 0', color: BRAND.label }}>
            권한이 있는 메뉴만 보여요. 필요한 메뉴가 없으면 운영 담당자에게 권한을 요청해 주세요.
          </Typography.Paragraph>
        </div>
        <img src={SYMBOL_SRC} alt="" width={72} height={72} style={{ opacity: 0.9 }} />
      </Flex>

      {groups.length === 0 ? (
        <Empty description="사용할 수 있는 메뉴가 없어요" />
      ) : (
        <Row gutter={[20, 20]}>
          {groups.map(({ group, items }) => (
            <Col key={group.key} xs={24} md={12} xl={8}>
              <Card
                variant="borderless"
                style={{ height: '100%', borderRadius: 20, boxShadow: SOFT_SHADOW }}
                styles={{ body: { padding: 20 } }}
              >
                <Flex align="center" gap={12} style={{ marginBottom: 12 }}>
                  <Flex
                    align="center"
                    justify="center"
                    style={{
                      width: 40,
                      height: 40,
                      borderRadius: 12,
                      background: BRAND.softGreen,
                      color: BRAND.primary,
                      fontSize: 18,
                    }}
                  >
                    {group.icon}
                  </Flex>
                  <Typography.Text
                    style={{ fontSize: 17, fontWeight: 700, color: BRAND.darkGreen }}
                  >
                    {group.label}
                  </Typography.Text>
                </Flex>
                <Flex vertical>
                  {items.map((route) => (
                    <Link
                      key={route.path}
                      to={route.path}
                      className="home-menu-link"
                      style={{
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'space-between',
                        padding: '10px 12px',
                        borderRadius: 12,
                      }}
                    >
                      <span>{route.title}</span>
                      <RightOutlined style={{ fontSize: 11, color: BRAND.placeholder }} />
                    </Link>
                  ))}
                </Flex>
              </Card>
            </Col>
          ))}
        </Row>
      )}
    </Flex>
  );
}
