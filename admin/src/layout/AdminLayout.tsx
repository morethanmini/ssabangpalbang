import { LogoutOutlined, RightOutlined } from '@ant-design/icons';
import { Avatar, Button, Flex, Layout, Menu, Typography, type MenuProps } from 'antd';
import { useMemo } from 'react';
import { Link, Outlet, useLocation } from 'react-router-dom';

import { useAuth } from '@/auth/context';
import { BRAND } from '@/brand';
import { BrandMark } from '@/components/BrandMark';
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
  const activeRoute = ADMIN_ROUTES.find((route) => route.path === activePath);
  const openGroup = activeRoute?.menu;
  const activeGroup = MENU_GROUPS.find((group) => group.key === openGroup);

  return (
    <Layout style={{ minHeight: '100vh' }}>
      <Sider
        width={240}
        style={{
          borderRight: `1px solid ${BRAND.divider}`,
          position: 'sticky',
          top: 0,
          height: '100vh',
          overflow: 'auto',
        }}
      >
        <Link to="/" style={{ display: 'block', padding: '24px 24px 20px' }}>
          <BrandMark />
        </Link>
        <Menu
          mode="inline"
          items={items}
          selectedKeys={[activePath]}
          defaultOpenKeys={openGroup ? [openGroup] : MENU_GROUPS.map((group) => group.key)}
          style={{ borderInlineEnd: 'none', paddingBottom: 24 }}
        />
      </Sider>
      <Layout>
        <Header
          style={{
            position: 'sticky',
            top: 0,
            zIndex: 10,
            backdropFilter: 'blur(12px)',
            borderBottom: `1px solid ${BRAND.divider}`,
            paddingInline: 28,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 12,
          }}
        >
          {/* 현재 위치(메뉴 묶음 › 화면). 큰 제목은 각 화면의 PageHeader 가 그립니다. */}
          <Flex align="center" gap={8} style={{ fontSize: 14 }}>
            {activeGroup && (
              <>
                <span style={{ color: BRAND.muted }}>{activeGroup.label}</span>
                <RightOutlined style={{ fontSize: 10, color: BRAND.placeholder }} />
              </>
            )}
            <span style={{ color: BRAND.darkGreen, fontWeight: 700 }}>
              {activeRoute?.title ?? '홈'}
            </span>
          </Flex>
          <Flex align="center" gap={12}>
            <Flex
              align="center"
              gap={8}
              style={{
                background: BRAND.softBackground,
                borderRadius: 999,
                padding: '4px 12px 4px 4px',
              }}
            >
              <Avatar size={28} style={{ background: BRAND.primary, fontWeight: 700 }}>
                {session?.name.slice(0, 1)}
              </Avatar>
              <Typography.Text style={{ color: BRAND.label, fontWeight: 600 }}>
                {session?.name}
              </Typography.Text>
            </Flex>
            <Button type="text" icon={<LogoutOutlined />} onClick={() => void logout()}>
              로그아웃
            </Button>
          </Flex>
        </Header>
        <Content style={{ padding: 28 }}>
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  );
}
