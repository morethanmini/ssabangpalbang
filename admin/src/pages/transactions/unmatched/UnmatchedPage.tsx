import { Button, Result } from 'antd';
import { Link, useLocation } from 'react-router-dom';

import { WORKSPACE_COPY } from './copy';
import { GroupListView } from './GroupListView';
import { listUrl, parseUnmatchedParams } from './unmatchedFilters';
import { WorkspaceView } from './WorkspaceView';

/**
 * 미매칭 실거래(ADMIN-FE-002) 라우트 진입점: 쿼리에 aptSeq 가 있으면 작업 화면, 없으면 묶음 목록.
 * aptSeq 가 1~20자가 아니면 API 를 부르지 않고 404 화면을 보여 줍니다.
 */
export function UnmatchedPage() {
  const location = useLocation();
  const params = parseUnmatchedParams(location.search);

  if (params.aptSeqInvalid) {
    return (
      <Result
        status="404"
        title={WORKSPACE_COPY.invalidAptSeq}
        extra={
          <Link to={listUrl(params.list)}>
            <Button type="primary">{WORKSPACE_COPY.backToList}</Button>
          </Link>
        }
      />
    );
  }
  if (params.aptSeq)
    return <WorkspaceView key={params.aptSeq} aptSeq={params.aptSeq} params={params} />;
  return <GroupListView list={params.list} />;
}
