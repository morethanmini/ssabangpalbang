import type { ThemeConfig } from 'antd';

import { BRAND } from './brand';

/**
 * Ant Design 전체 테마. 기본 Ant 느낌 대신 앱과 같은 민트·그린 톤으로 맞춥니다.
 * 화면별로 style 을 덧칠하기보다 여기 토큰을 먼저 고치세요.
 */
export const theme: ThemeConfig = {
  token: {
    colorPrimary: BRAND.primary,
    colorLink: BRAND.primary,
    colorLinkHover: BRAND.primaryHover,
    colorSuccess: BRAND.primary,
    colorError: BRAND.error,
    colorWarning: BRAND.warning,
    colorInfo: BRAND.info,
    colorText: BRAND.text,
    colorTextSecondary: BRAND.muted,
    colorTextPlaceholder: BRAND.placeholder,
    colorBorder: BRAND.border,
    colorBorderSecondary: BRAND.divider,
    colorBgLayout: BRAND.screen,
    colorFillAlter: BRAND.softBackground,
    borderRadius: 12,
    borderRadiusLG: 16,
    controlHeight: 38,
    fontFamily:
      "'IBM Plex Sans KR', Pretendard, 'Apple SD Gothic Neo', 'Malgun Gothic', system-ui, sans-serif",
  },
  components: {
    Layout: {
      siderBg: BRAND.surface,
      headerBg: 'rgba(255, 255, 255, 0.82)',
      bodyBg: BRAND.screen,
      headerHeight: 64,
    },
    Menu: {
      itemColor: BRAND.label,
      itemHoverBg: BRAND.softBackground,
      itemHoverColor: BRAND.darkGreen,
      itemSelectedBg: BRAND.softGreen,
      itemSelectedColor: BRAND.primary,
      itemActiveBg: BRAND.mint,
      subMenuItemBg: 'transparent',
      itemBorderRadius: 12,
      itemMarginInline: 12,
      itemHeight: 42,
      iconSize: 16,
    },
    Button: {
      fontWeight: 600,
      primaryShadow: 'none',
      defaultShadow: 'none',
    },
    Card: {
      headerFontSize: 15,
    },
    Table: {
      headerBg: BRAND.softBackground,
      headerColor: BRAND.label,
      rowHoverBg: BRAND.softGreen,
      rowSelectedBg: BRAND.softGreen,
    },
    Tag: {
      defaultBg: BRAND.softGreen,
      defaultColor: BRAND.primary,
    },
  },
};
