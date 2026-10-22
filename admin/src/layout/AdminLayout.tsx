import { LogoutOutlined, UserOutlined } from '@ant-design/icons';
import { Button, Flex, Layout, Menu, Typography, type MenuProps } from 'antd';
import { useMemo } from 'react';
import { Link, Outlet, useLocation } from 'react-router-dom';

import { useAuth } from '@/auth/context';
import { buildVisibleMenu, findActiveMenuPath } from '@/menu';
import { ADMIN_ROUTES, HOME_MENU_ICON, MENU_GROUPS } from '@/routes';

const { Sider, Header, Content } = Layout;

/**
 * 관리자 공통 레이아웃: 왼쪽 메뉴(권한별) + 상단 바(관리자 이름·로그아웃) + 본문.
 * 각 화면은 <Outlet /> 자리에 그려집니다.
 */
export function AdminLayout() {
  const { session, logout } = useAuth();
  const location = useLocation();

  const items = useMemo<MenuProps['items']>(() => {
    const groups = buildVisibleMenu(MENU_GROUPS, ADMIN_ROUTES, session);
    return [
      { key: '/', icon: HOME_MENU_ICON, label: <Link to="/">홈</Link> },
      ...groups.map(({ group, items: routes }) => ({
        key: group.key,
        icon: group.icon,
        label: group.label,
        children: routes.map((route) => ({
          key: route.path,
          label: <Link to={route.path}>{route.title}</Link>,
        })),
      })),
    ];
  }, [session]);

  const activePath = findActiveMenuPath(location.pathname, ADMIN_ROUTES) ?? '/';
  const openGroup = ADMIN_ROUTES.find((route) => route.path === activePath)?.menu;

  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Sider width={232} theme="light" style={{ borderRight: '1px solid #f0f0f0' }}>
        <Flex align="center" style={{ height: 64, paddingInline: 20 }}>
          <Typography.Text strong style={{ fontSize: 17 }}>
            싸방팔방 관리자
          </Typography.Text>
        </Flex>
        <Menu
          mode="inline"
          items={items}
          selectedKeys={[activePath]}
          defaultOpenKeys={openGroup ? [openGroup] : MENU_GROUPS.map((group) => group.key)}
          style={{ borderInlineEnd: 'none' }}
        />
      </Sider>
      <Layout>
        <Header
          style={{
            background: '#fff',
            borderBottom: '1px solid #f0f0f0',
            paddingInline: 24,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'flex-end',
            gap: 12,
          }}
        >
          <Typography.Text type="secondary">
            <UserOutlined /> {session?.name}
          </Typography.Text>
          <Button icon={<LogoutOutlined />} onClick={() => void logout()}>
            로그아웃
          </Button>
        </Header>
        <Content style={{ padding: 24 }}>
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  );
}
