"""S15P31F104-278: pick the next GitLab MR to verify and record its commit status. Standard library only.

The token comes from GITLAB_STATUS_TOKEN (a Jenkins credential) and is sent only in the PRIVATE-TOKEN header.
It is never printed: errors report the HTTP status code, method and API path only. Redirects are not followed,
so the header cannot be re-sent to another host.

usage:
  mr_verify.py select [--force <iid>]
      prints "<iid> <sha> <source_branch> <reason>" for the one MR to verify next, or nothing.
      reason: NEW (no status yet), RETRY (last run canceled by an infrastructure error, fewer than
      MAX_ATTEMPTS runs), STALE (a running/pending status older than STALE_MINUTES) or FORCED (--force:
      verify that develop MR again whatever its status, e.g. after a flaky failure).
  mr_verify.py status <sha> <ref> <state> [description]
      state: pending | running | success | failed | canceled
  mr_verify.py mark-others
      gives open MRs that do not target develop a "success" status saying they are not verified here, so a
      project-wide "Pipelines must succeed" does not block them. Prints how many were marked.

env: GITLAB_API (default https://lab.ssafy.com/api/v4), GITLAB_PROJECT_ID (default 1456075),
     MR_VERIFY_STATUS_NAME (default f104-mr-verify), MR_VERIFY_TARGET_BRANCH (default develop),
     MR_VERIFY_STALE_MINUTES (default 60), MR_VERIFY_MAX_ATTEMPTS (default 3)
"""
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone

API = os.environ.get('GITLAB_API', 'https://lab.ssafy.com/api/v4').rstrip('/')
PROJECT = os.environ.get('GITLAB_PROJECT_ID', '1456075')
NAME = os.environ.get('MR_VERIFY_STATUS_NAME', 'f104-mr-verify')
TARGET = os.environ.get('MR_VERIFY_TARGET_BRANCH', 'develop')
STALE = timedelta(minutes=int(os.environ.get('MR_VERIFY_STALE_MINUTES', '60')))
MAX_ATTEMPTS = int(os.environ.get('MR_VERIFY_MAX_ATTEMPTS', '3'))
STATES = ('pending', 'running', 'success', 'failed', 'canceled')
NOT_VERIFIED_HERE = f'{TARGET} 대상이 아니라 이 검증을 적용하지 않음'


class GitLabError(Exception):
    pass


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None  # urllib then raises HTTPError(3xx) instead of re-sending the token elsewhere


_open = urllib.request.build_opener(_NoRedirect).open


def _token():
    token = os.environ.get('GITLAB_STATUS_TOKEN', '')
    if not token:
        raise GitLabError('GITLAB_STATUS_TOKEN is not set')
    return token


def _request(method, path, query=None, form=None):
    url = f'{API}/projects/{urllib.parse.quote(PROJECT, safe="")}{path}'
    if query:
        url += '?' + urllib.parse.urlencode(query)
    data = urllib.parse.urlencode(form).encode() if form is not None else None
    req = urllib.request.Request(url, data=data, method=method, headers={'PRIVATE-TOKEN': _token()})
    try:
        with _open(req, timeout=30) as res:
            return json.loads(res.read().decode('utf-8')), res.headers.get('X-Next-Page', '')
    except urllib.error.HTTPError as e:
        raise GitLabError(f'GITLAB_HTTP_{e.code} {method} {path}') from None
    except (urllib.error.URLError, OSError) as e:
        raise GitLabError(f'GITLAB_UNREACHABLE {method} {path} ({type(e).__name__})') from None


def _get_all(path, query):
    items, page = [], '1'
    while page:
        batch, page = _request('GET', path, dict(query, per_page=100, page=page))
        items.extend(batch)
    return items


def _parse_time(value):
    return datetime.fromisoformat(value.replace('Z', '+00:00')) if value else None


def _ours(mr):
    """Same-project, non-draft MR with a head commit. Forks are never built on our host."""
    return (not mr.get('draft') and not mr.get('work_in_progress') and mr.get('sha')
            and mr.get('source_project_id') == mr.get('target_project_id'))


def _statuses(mr):
    # Filtered by the MR's own branch: two MRs sharing a head commit each need their own status.
    return _get_all(f'/repository/commits/{mr["sha"]}/statuses',
                    {'name': NAME, 'ref': mr['source_branch'], 'all': 'true'})


def pick(mrs, statuses_of, now, force_iid=None):
    """Return (mr, reason) for the develop MR that has waited longest without a usable status, or None."""
    candidates = []
    for mr in mrs:
        if mr.get('target_branch') != TARGET or not _ours(mr):
            continue
        if force_iid is not None:
            if str(mr.get('iid')) == str(force_iid):
                return mr, 'FORCED'
            continue
        ours = [s for s in statuses_of(mr) if s.get('name') == NAME]
        if not ours:
            reason = 'NEW'
        else:
            # success and failed are final for this sha (a new push gets a new sha; --force re-runs one);
            # canceled means an infrastructure error and is retried a few times; running/pending only when stuck.
            latest = max(ours, key=lambda s: s.get('id', 0))
            started = _parse_time(latest.get('started_at') or latest.get('created_at'))
            if latest.get('status') in ('running', 'pending') and started and now - started > STALE:
                reason = 'STALE'
            elif latest.get('status') == 'canceled' and len(ours) < MAX_ATTEMPTS:
                reason = 'RETRY'
            else:
                continue
        candidates.append((mr.get('updated_at') or '', mr, reason))
    if not candidates:
        return None
    _, mr, reason = min(candidates, key=lambda c: c[0])
    return mr, reason


def select(force_iid=None):
    mrs = _get_all('/merge_requests', {'state': 'opened', 'target_branch': TARGET})
    found = pick(mrs, _statuses, datetime.now(timezone.utc), force_iid)
    if found:
        mr, reason = found
        print(mr['iid'], mr['sha'], mr['source_branch'], reason)


def status(sha, ref, state, description=''):
    if state not in STATES:
        raise GitLabError(f'unknown state {state}')
    _request('POST', f'/statuses/{sha}',
             form={'state': state, 'ref': ref, 'name': NAME, 'description': description[:255]})
    print(f'STATUS {NAME} {state} {sha[:12]}')


def mark_others():
    marked = 0
    for mr in _get_all('/merge_requests', {'state': 'opened'}):
        if mr.get('target_branch') == TARGET or not _ours(mr) or _statuses(mr):
            continue
        status(mr['sha'], mr['source_branch'], 'success', NOT_VERIFIED_HERE)
        marked += 1
    print(f'MARKED_OTHERS={marked}')


def main(argv):
    try:
        if argv == ['select']:
            select()
        elif len(argv) == 3 and argv[:2] == ['select', '--force'] and argv[2].isdigit():
            select(argv[2])
        elif argv[:1] == ['status'] and len(argv) in (4, 5):
            status(*argv[1:])
        elif argv == ['mark-others']:
            mark_others()
        else:
            print(__doc__.strip().split('\n\n')[1], file=sys.stderr)
            return 2
    except GitLabError as e:
        print(e, file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
