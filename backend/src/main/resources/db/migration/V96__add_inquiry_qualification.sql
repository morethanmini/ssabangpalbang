-- Additive only: V94 is already published and must remain immutable.
ALTER TABLE bm_inquiry
 ADD COLUMN acceptance_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
 ADD COLUMN accepted_at TIMESTAMPTZ,
 ADD COLUMN rejected_at TIMESTAMPTZ,
 ADD COLUMN validity_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
 ADD COLUMN validity_reason VARCHAR(40),
 ADD COLUMN qualification_policy_version VARCHAR(100),
 ADD COLUMN reviewed_at TIMESTAMPTZ,
 ADD COLUMN qualified_at TIMESTAMPTZ,
 ADD CONSTRAINT ck_inquiry_acceptance CHECK (
  (acceptance_status='PENDING' AND accepted_at IS NULL AND rejected_at IS NULL) OR
  (acceptance_status='ACCEPTED' AND accepted_at IS NOT NULL AND rejected_at IS NULL AND delivery_status='DELIVERED') OR
  (acceptance_status='REJECTED' AND rejected_at IS NOT NULL AND accepted_at IS NULL AND delivery_status='DELIVERED')),
 ADD CONSTRAINT ck_inquiry_validity CHECK (
  (validity_status='PENDING' AND validity_reason IS NULL) OR
  (validity_status='VALID' AND validity_reason IS NULL AND acceptance_status='ACCEPTED'
   AND contact_status='REACHABLE' AND qualified_at IS NOT NULL AND reviewed_at IS NOT NULL
   AND qualification_policy_version IS NOT NULL AND length(trim(qualification_policy_version))>0) OR
  (validity_status='INVALID' AND reviewed_at IS NOT NULL AND validity_reason IS NOT NULL AND validity_reason IN
   ('DUPLICATE','FRAUDULENT','INTERNAL_TEST','REGION_OR_KIND_MISMATCH','CONTACT_UNREACHABLE','RECIPIENT_REJECTED')) OR
  (validity_status='DISPUTED' AND reviewed_at IS NOT NULL AND validity_reason IS NOT NULL AND validity_reason='DISPUTED'));

ALTER TABLE bm_inquiry_action
 ADD COLUMN reason_code VARCHAR(40),
 ADD COLUMN policy_version VARCHAR(100),
 ADD COLUMN duplicate_checked BOOLEAN NOT NULL DEFAULT false,
 ADD COLUMN exclusions_checked BOOLEAN NOT NULL DEFAULT false;
