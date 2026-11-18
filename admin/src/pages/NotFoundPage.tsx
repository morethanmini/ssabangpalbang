import { Button, Result } from 'antd';
import { Link } from 'react-router-dom';

export function NotFoundPage() {
  return (
    <Result
      status="404"
      title="없는 화면이에요"
      subTitle="주소를 다시 확인하거나 왼쪽 메뉴에서 이동해 주세요."
      extra={
        <Link to="/">
          <Button type="primary">홈으로</Button>
        </Link>
      }
    />
  );
}
