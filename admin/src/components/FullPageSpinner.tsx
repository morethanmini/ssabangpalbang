import { Flex, Spin } from 'antd';

/** 세션 확인 중 등 화면 전체를 기다려야 할 때 */
export function FullPageSpinner() {
  return (
    <Flex align="center" justify="center" style={{ minHeight: '60vh' }}>
      <Spin size="large" />
    </Flex>
  );
}
