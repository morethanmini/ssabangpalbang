-- AI-002 local E2E fixture (NOT production seed). ASCII-only to avoid shell encoding issues.

BEGIN;

UPDATE member
SET age_group = 'THIRTIES',
    updated_at = now()
WHERE id IN (1, 2, 3)
  AND deleted_at IS NULL;

INSERT INTO member_preference (
    member_id, purpose, marital_status, has_vehicle, has_children,
    household_type, interest_region_public_agreed, priorities
)
VALUES
    (1, 'RESIDENCE', 'SINGLE', TRUE, FALSE, 'SINGLE_PERSON', FALSE,
     '["TRANSPORT","SAFETY","NOISE"]'::jsonb),
    (2, 'INVESTMENT', 'MARRIED', TRUE, TRUE, NULL, FALSE,
     '["PARKING","COMMERCIAL"]'::jsonb),
    (3, 'STUDY', 'SINGLE', FALSE, FALSE, 'SINGLE_PERSON', FALSE,
     '["EDUCATION","WALKABILITY"]'::jsonb)
ON CONFLICT (member_id) DO UPDATE
SET purpose = EXCLUDED.purpose,
    marital_status = EXCLUDED.marital_status,
    has_vehicle = EXCLUDED.has_vehicle,
    has_children = EXCLUDED.has_children,
    household_type = EXCLUDED.household_type,
    priorities = EXCLUDED.priorities,
    updated_at = now();

INSERT INTO apartment (
    complex_code, name, address, district_code, district_name, dong_name,
    longitude, latitude, household_count, completion_year_month, parking_space_count
)
VALUES (
    'AI002-E2E-COMPLEX',
    'AI002 Test Complex',
    'Seoul Gangnam Teheran-ro 1',
    '11680',
    'Gangnam-gu',
    'Yeoksam-dong',
    127.0276,
    37.4979,
    1200,
    '2015-03',
    1500
)
ON CONFLICT (complex_code) DO UPDATE
SET name = EXCLUDED.name;

INSERT INTO study (
    apartment_id, leader_id, title, intro, goal, capacity, purpose, status
)
SELECT a.id, 1, 'AI002 E2E Study A', 'e2e', 'residence fitness check', 4, 'RESIDENCE', 'IN_PROGRESS'
FROM apartment a
WHERE a.complex_code = 'AI002-E2E-COMPLEX'
  AND NOT EXISTS (
      SELECT 1 FROM study WHERE title = 'AI002 E2E Study A' AND deleted_at IS NULL
  );

INSERT INTO study (
    apartment_id, leader_id, title, intro, goal, capacity, purpose, status
)
SELECT a.id, 2, 'AI002 E2E Study B Fallback', 'e2e', 'fallback verification', 4, 'INVESTMENT', 'IN_PROGRESS'
FROM apartment a
WHERE a.complex_code = 'AI002-E2E-COMPLEX'
  AND NOT EXISTS (
      SELECT 1 FROM study WHERE title = 'AI002 E2E Study B Fallback' AND deleted_at IS NULL
  );

INSERT INTO study (
    apartment_id, leader_id, title, intro, goal, capacity, purpose, status
)
SELECT a.id, 3, 'AI002 E2E Study C Ended', 'e2e', 'ended session verification', 4, 'STUDY', 'IN_PROGRESS'
FROM apartment a
WHERE a.complex_code = 'AI002-E2E-COMPLEX'
  AND NOT EXISTS (
      SELECT 1 FROM study WHERE title = 'AI002 E2E Study C Ended' AND deleted_at IS NULL
  );

INSERT INTO study_member (study_id, member_id, role, status)
SELECT s.id, 1, 'LEADER', 'ACTIVE'
FROM study s
WHERE s.title = 'AI002 E2E Study A' AND s.deleted_at IS NULL
ON CONFLICT (study_id, member_id) DO UPDATE SET status = 'ACTIVE', left_at = NULL;

INSERT INTO study_member (study_id, member_id, role, status)
SELECT s.id, 2, 'LEADER', 'ACTIVE'
FROM study s
WHERE s.title = 'AI002 E2E Study B Fallback' AND s.deleted_at IS NULL
ON CONFLICT (study_id, member_id) DO UPDATE SET status = 'ACTIVE', left_at = NULL;

INSERT INTO study_member (study_id, member_id, role, status)
SELECT s.id, 3, 'LEADER', 'ACTIVE'
FROM study s
WHERE s.title = 'AI002 E2E Study C Ended' AND s.deleted_at IS NULL
ON CONFLICT (study_id, member_id) DO UPDATE SET status = 'ACTIVE', left_at = NULL;

INSERT INTO field_session (study_id, status, started_at)
SELECT s.id, 'IN_PROGRESS', now()
FROM study s
WHERE s.title = 'AI002 E2E Study A' AND s.deleted_at IS NULL
ON CONFLICT (study_id) DO UPDATE
SET status = 'IN_PROGRESS', ended_at = NULL, end_reason = NULL, ended_by_id = NULL;

INSERT INTO field_participant (session_id, member_id, status, started_at)
SELECT fs.id, 1, 'IN_PROGRESS', now()
FROM field_session fs
JOIN study s ON s.id = fs.study_id
WHERE s.title = 'AI002 E2E Study A'
ON CONFLICT (session_id, member_id) DO UPDATE
SET status = 'IN_PROGRESS', ended_at = NULL, end_reason = NULL;

INSERT INTO field_session (study_id, status, started_at)
SELECT s.id, 'IN_PROGRESS', now()
FROM study s
WHERE s.title = 'AI002 E2E Study B Fallback' AND s.deleted_at IS NULL
ON CONFLICT (study_id) DO UPDATE
SET status = 'IN_PROGRESS', ended_at = NULL, end_reason = NULL, ended_by_id = NULL;

INSERT INTO field_participant (session_id, member_id, status, started_at)
SELECT fs.id, 2, 'IN_PROGRESS', now()
FROM field_session fs
JOIN study s ON s.id = fs.study_id
WHERE s.title = 'AI002 E2E Study B Fallback'
ON CONFLICT (session_id, member_id) DO UPDATE
SET status = 'IN_PROGRESS', ended_at = NULL, end_reason = NULL;

INSERT INTO field_session (study_id, status, started_at, ended_at, end_reason)
SELECT s.id, 'ENDED', now() - interval '2 hours', now() - interval '1 hour', 'LEADER_FORCED'
FROM study s
WHERE s.title = 'AI002 E2E Study C Ended' AND s.deleted_at IS NULL
ON CONFLICT (study_id) DO UPDATE
SET status = 'ENDED',
    ended_at = COALESCE(field_session.ended_at, now()),
    end_reason = 'LEADER_FORCED';

INSERT INTO field_participant (session_id, member_id, status, started_at, ended_at, end_reason)
SELECT fs.id, 3, 'ENDED', now() - interval '2 hours', now() - interval '1 hour', 'SELF'
FROM field_session fs
JOIN study s ON s.id = fs.study_id
WHERE s.title = 'AI002 E2E Study C Ended'
ON CONFLICT (session_id, member_id) DO UPDATE
SET status = 'ENDED',
    ended_at = COALESCE(field_participant.ended_at, now()),
    end_reason = 'SELF';

COMMIT;

SELECT s.id AS study_id, s.title, fs.id AS session_id, fs.status AS session_status,
       fp.member_id, fp.status AS participant_status
FROM study s
LEFT JOIN field_session fs ON fs.study_id = s.id
LEFT JOIN field_participant fp ON fp.session_id = fs.id
WHERE s.title LIKE 'AI002 E2E%'
ORDER BY s.id;
