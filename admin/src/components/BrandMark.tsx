import { Flex } from 'antd';

import { BRAND } from '@/brand';

/** 앱 스플래시와 같은 영문 워드마크(frontend/assets/branding/logo.png 를 잘라 줄인 것) */
const LOGO_SRC = `${import.meta.env.BASE_URL}logo.png`;
const LOGO_RATIO = 730 / 120;

/** 싸방팔방 영문 로고 + "관리자" 배지. 왼쪽 메뉴 상단과 로그인 화면에서 같이 씁니다. */
export function BrandMark({ height = 26, center = false }: { height?: number; center?: boolean }) {
  return (
    <Flex vertical align={center ? 'center' : 'flex-start'} gap={Math.round(height * 0.3)}>
      <img
        src={LOGO_SRC}
        alt="ssabangpalbang"
        height={height}
        width={Math.round(height * LOGO_RATIO)}
        style={{ display: 'block' }}
      />
      <span
        style={{
          fontSize: height >= 40 ? 13 : 11,
          fontWeight: 700,
          color: BRAND.primary,
          background: BRAND.mint,
          borderRadius: 999,
          padding: '2px 10px',
          letterSpacing: 0,
        }}
      >
        관리자 콘솔
      </span>
    </Flex>
  );
}
