import { Result, Typography } from 'antd';

/**
 * 담당자가 아직 화면을 만들기 전 메뉴 자리. 실제 화면으로 바꿀 때 routes.tsx 의 element 만 교체합니다.
 * 운영 데이터를 보여 주는 척하지 않도록 "준비 중"임을 분명히 표시합니다.
 */
export function PlaceholderPage({
  title,
  owner,
  issue,
}: {
  title: string;
  owner: string;
  issue: string;
}) {
  return (
    <Result
      status="info"
      title={`${title} 화면은 준비 중이에요`}
      subTitle={
        <Typography.Text type="secondary">
          담당 {owner} · {issue}
        </Typography.Text>
      }
    />
  );
}
