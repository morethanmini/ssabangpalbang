-- Extra fixtures for participant-ended and recordCount checks.

BEGIN;

INSERT INTO study (
    apartment_id, leader_id, title, intro, goal, capacity, purpose, status
)
SELECT a.id, 1, 'AI002 E2E Study D ParticipantEnded', 'e2e', 'participant ended check', 4, 'RESIDENCE', 'IN_PROGRESS'
FROM apartment a
WHERE a.complex_code = 'AI002-E2E-COMPLEX'
  AND NOT EXISTS (
      SELECT 1 FROM study WHERE title = 'AI002 E2E Study D ParticipantEnded' AND deleted_at IS NULL
  );

INSERT INTO study_member (study_id, member_id, role, status)
SELECT s.id, 1, 'LEADER', 'ACTIVE'
FROM study s
WHERE s.title = 'AI002 E2E Study D ParticipantEnded' AND s.deleted_at IS NULL
ON CONFLICT (study_id, member_id) DO UPDATE SET status = 'ACTIVE', left_at = NULL;

INSERT INTO field_session (study_id, status, started_at)
SELECT s.id, 'IN_PROGRESS', now()
FROM study s
WHERE s.title = 'AI002 E2E Study D ParticipantEnded' AND s.deleted_at IS NULL
ON CONFLICT (study_id) DO UPDATE
SET status = 'IN_PROGRESS', ended_at = NULL, end_reason = NULL, ended_by_id = NULL;

INSERT INTO field_participant (session_id, member_id, status, started_at, ended_at, end_reason)
SELECT fs.id, 1, 'ENDED', now() - interval '1 hour', now(), 'SELF'
FROM field_session fs
JOIN study s ON s.id = fs.study_id
WHERE s.title = 'AI002 E2E Study D ParticipantEnded'
ON CONFLICT (session_id, member_id) DO UPDATE
SET status = 'ENDED', ended_at = now(), end_reason = 'SELF';

-- One field_record for checklist item of study A / member 1
INSERT INTO field_record (
    session_id, checklist_item_id, author_id, source_type, text_content, client_request_id
)
SELECT 1, ci.id, 1, 'TEXT', 'e2e record', 'ai002-e2e-record-1'
FROM checklist_item ci
WHERE ci.checklist_id = 1
ORDER BY ci.display_order
LIMIT 1
ON CONFLICT (client_request_id) DO NOTHING;

COMMIT;

SELECT s.id, s.title FROM study s WHERE s.title LIKE 'AI002 E2E Study D%';
