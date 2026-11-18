-- BE-047 additive progress evidence. V109 is reserved by residence verification.
-- Existing purpose-completed inquiries deliberately keep PENDING service progress.
ALTER TABLE bm_inquiry
 ADD COLUMN partner_stage VARCHAR(20) NOT NULL DEFAULT 'PENDING',
 ADD COLUMN partner_member_confirmation VARCHAR(20) NOT NULL DEFAULT 'PENDING',
 ADD COLUMN partner_recipient_confirmation VARCHAR(20) NOT NULL DEFAULT 'PENDING',
 ADD COLUMN partner_review_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
 ADD COLUMN partner_hold_reason VARCHAR(40),
 ADD COLUMN partner_service_date DATE,
 ADD COLUMN partner_evidence_reference UUID,
 ADD COLUMN partner_completed_at TIMESTAMPTZ,
 ADD CONSTRAINT ck_partner_progress_stage CHECK (partner_stage IN ('PENDING','CONSULTING','CONTRACTED','COMPLETED')),
 ADD CONSTRAINT ck_partner_progress_confirmation CHECK (
  partner_member_confirmation IN ('PENDING','CONFIRMED','REJECTED') AND
  partner_recipient_confirmation IN ('PENDING','CONFIRMED','REJECTED')),
 ADD CONSTRAINT ck_partner_progress_review CHECK (
  (partner_review_status IN ('PENDING','APPROVED') AND partner_hold_reason IS NULL) OR
  (partner_review_status IN ('ON_HOLD','DISPUTED') AND partner_hold_reason IS NOT NULL AND
   partner_hold_reason IN ('EVIDENCE_PENDING','DUPLICATE','CONTACT_UNREACHABLE','SCHEDULE_CHANGED',
    'COMPLETION_MISMATCH','CONTRACT_MISMATCH','SERVICE_CANCELLED'))),
 ADD CONSTRAINT ck_partner_progress_completion CHECK (
  (partner_stage<>'COMPLETED' OR (partner_member_confirmation='CONFIRMED' AND
   partner_recipient_confirmation='CONFIRMED' AND partner_completed_at IS NOT NULL AND
   partner_review_status IN ('APPROVED','ON_HOLD'))) AND
  (partner_review_status<>'APPROVED' OR partner_stage='COMPLETED')),
 ADD CONSTRAINT ck_partner_progress_kind CHECK (kind IN ('MOVING','INTERIOR') OR
  (partner_stage='PENDING' AND partner_member_confirmation='PENDING' AND
   partner_recipient_confirmation='PENDING' AND partner_review_status='PENDING' AND
   partner_service_date IS NULL AND partner_evidence_reference IS NULL AND partner_completed_at IS NULL));

ALTER TABLE bm_inquiry_action
 ADD COLUMN partner_subject VARCHAR(20),
 ADD COLUMN evidence_reference UUID,
 ADD COLUMN scheduled_date DATE,
 ADD CONSTRAINT ck_inquiry_action_partner_subject CHECK (partner_subject IS NULL OR partner_subject IN ('MEMBER','RECIPIENT','OPERATOR'));

CREATE INDEX idx_bm_inquiry_partner_history ON bm_inquiry_action(inquiry_id,id DESC)
 WHERE partner_subject IS NOT NULL;
