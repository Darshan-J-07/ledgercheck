import type {Finding} from './types';

export function amountLabels(finding:Finding) {
  const refundMismatch=finding.type==='REFUND_MISMATCH';
  const unmatchedRefund=finding.type==='UNKNOWN_ORDER' && finding.sources.some(s=>s.kind==='refunds');
  return {
    expected:finding.expectedMinor===null?'Expected amount':refundMismatch?'Recorded refunds':'Expected net',
    expectedCaption:finding.expectedMinor===null?'Unavailable':refundMismatch?'Recorded refunds':'Net payout',
    reported:unmatchedRefund?'Refund amount':refundMismatch?'Reported refunds':'Reported net',
    reportedCaption:unmatchedRefund?'Refund amount':refundMismatch?'Reported refunds':'Net payout',
  };
}
