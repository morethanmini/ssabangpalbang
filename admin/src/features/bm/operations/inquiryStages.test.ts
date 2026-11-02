import { describe, expect, it } from 'vitest';
import { inquiryStageLabel } from './operationModel';

describe('inquiry performance stages', () => {
  it('distinguishes historical recipient response from current qualification and dispute', () => {
    expect(inquiryStageLabel('INQUIRY_ACCEPTED')).toBe('업체 수락');
    expect(inquiryStageLabel('INQUIRY_REJECTED')).toBe('업체 거절');
    expect(inquiryStageLabel('INQUIRY_VALID')).toBe('현재 유효 상담');
    expect(inquiryStageLabel('INQUIRY_INVALID')).toBe('무효 상담');
    expect(inquiryStageLabel('INQUIRY_DISPUTED')).toBe('이의제기 보류');
    expect(inquiryStageLabel('INQUIRY_COMPLETED')).toBe('상담 목적 달성');
  });
});
