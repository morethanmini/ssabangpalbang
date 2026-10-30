-- FE-013: keep report-time generation provenance so AI report reports can freeze it.
-- Old reports stay NULL: today's deployment cannot identify past models.
ALTER TABLE report ADD COLUMN generation_json JSONB;

COMMENT ON COLUMN report.generation_json IS 'AI worker-owned generation metadata of result_json; null for untracked legacy reports';
