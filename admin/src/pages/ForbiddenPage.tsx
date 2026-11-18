import { Button, Result } from 'antd';
import { Link } from 'react-router-dom';

/** 403 — 로그인은 됐지만 이 메뉴 권한이 없을 때. 홈으로 몰래 보내지 않고 이유를 알립니다. */
export function ForbiddenPage() {
  return (
    <Result
      status="403"
      title="접근 권한이 없어요"
      subTitle="이 메뉴 권한이 필요하면 운영 담당자에게 요청해 주세요."
      extra={
        <Link to="/">
          <Button type="primary">홈으로</Button>
        </Link>
      }
    />
  );
}
