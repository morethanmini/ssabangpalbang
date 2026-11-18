-- FE-014 / AI-017: keep answer-time provenance and freeze it at report creation.
-- Old answers/reports stay NULL: today's deployment cannot identify past models.
ALTER TABLE chatbot_message ADD COLUMN generation_json JSONB;
ALTER TABLE content_report ADD COLUMN generation_snapshot_json JSONB;

COMMENT ON COLUMN chatbot_message.generation_json IS 'AI server-owned generation metadata; null for untracked legacy answers';
COMMENT ON COLUMN content_report.generation_snapshot_json IS 'Immutable answer-generation metadata captured at initial report creation';
