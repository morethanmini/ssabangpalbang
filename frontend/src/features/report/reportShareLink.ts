const REPORT_SHARE_ORIGIN = 'https://i15a701.p.ssafy.io';

export function createReportShareUrl(reportId: number): string {
  if (!Number.isSafeInteger(reportId) || reportId < 1) {
    throw new RangeError('A report share URL requires a positive safe integer report ID.');
  }

  return `${REPORT_SHARE_ORIGIN}/report/${reportId}`;
}
