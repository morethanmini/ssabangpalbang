package com.ssafy.ssabangpalbang.metrics;

/** One PostgreSQL snapshot for evidence validation and aggregation. No contact/source JSON leaves SQL. */
final class FinancialMetricsQuery {
    private FinancialMetricsQuery() {}
    static String sql(boolean businessScoped) {
        return """
            WITH raw AS (
              SELECT o.*,coalesce(c.kind,i.kind) AS kind,c.reference,
                CASE WHEN o.action='SIGN' THEN c.test_only ELSE i.test_only END AS test_only,
                CASE WHEN o.action='SIGN' THEN c.id ELSE i.id END AS linked_id,
                CASE WHEN o.action='SIGN' THEN c.signed_at ELSE i.issued_at END AS confirmed_at
              FROM bm_billing_operation o
              LEFT JOIN bm_billing_contract c ON o.action='SIGN' AND c.id=o.entity_id AND c.business_id=o.business_id
              LEFT JOIN bm_billing_invoice i ON o.action<>'SIGN' AND i.id=o.entity_id AND i.business_id=o.business_id
              WHERE o.action IN ('SIGN','ISSUE','ADJUST','PAYMENT','PAYMENT_REVERSAL')
                AND o.created_at<=? AND o.created_at<? AND (o.action='SIGN' OR o.created_at>=?)
            """ + (businessScoped ? " AND o.business_id=?\n" : "") + """
            ), amounts AS (
              SELECT raw.*,
                CASE WHEN jsonb_typeof(after_state->'net')='number' AND after_state->>'net' ~ '^[0-9]{1,19}$' THEN (after_state->>'net')::numeric END AS an,
                CASE WHEN jsonb_typeof(after_state->'tax')='number' AND after_state->>'tax' ~ '^[0-9]{1,19}$' THEN (after_state->>'tax')::numeric END AS atax,
                CASE WHEN jsonb_typeof(after_state->'total')='number' AND after_state->>'total' ~ '^[0-9]{1,19}$' THEN (after_state->>'total')::numeric END AS av,
                CASE WHEN jsonb_typeof(after_state->'paid')='number' AND after_state->>'paid' ~ '^[0-9]{1,19}$' THEN (after_state->>'paid')::numeric END AS ap,
                CASE WHEN jsonb_typeof(before_state->'net')='number' AND before_state->>'net' ~ '^[0-9]{1,19}$' THEN (before_state->>'net')::numeric END AS bn,
                CASE WHEN jsonb_typeof(before_state->'tax')='number' AND before_state->>'tax' ~ '^[0-9]{1,19}$' THEN (before_state->>'tax')::numeric END AS bt,
                CASE WHEN jsonb_typeof(before_state->'total')='number' AND before_state->>'total' ~ '^[0-9]{1,19}$' THEN (before_state->>'total')::numeric END AS bv,
                CASE WHEN jsonb_typeof(before_state->'paid')='number' AND before_state->>'paid' ~ '^[0-9]{1,19}$' THEN (before_state->>'paid')::numeric END AS bp
              FROM raw
            ), checked AS (
              SELECT amounts.*,coalesce(
                linked_id IS NOT NULL AND test_only AND after_state->'testOnly'='true'::jsonb
                AND after_state->>'id'=entity_id::text AND after_state->>'businessId'=business_id::text
                AND CASE WHEN action='SIGN' THEN confirmed_at IS NOT NULL AND after_state->>'signedAt' IS NOT NULL
                  ELSE an IS NOT NULL AND atax IS NOT NULL AND av=an+atax AND ap IS NOT NULL
                    AND before_state->'testOnly'='true'::jsonb AND before_state->>'id'=entity_id::text
                    AND before_state->>'businessId'=business_id::text
                    AND CASE action
                      WHEN 'ISSUE' THEN confirmed_at IS NOT NULL AND after_state->>'issuedAt' IS NOT NULL AND after_state->>'state'='ISSUED'
                      WHEN 'ADJUST' THEN bn IS NOT NULL AND bt IS NOT NULL AND bv=bn+bt AND an<>bn
                        AND ((after_state->>'issuedAt' IS NOT NULL AND before_state->>'issuedAt' IS NOT NULL AND confirmed_at IS NOT NULL)
                          OR (after_state->>'issuedAt' IS NULL AND before_state->>'issuedAt' IS NULL
                            AND after_state->>'state' IN ('DRAFT','HELD') AND before_state->>'state' IN ('DRAFT','HELD')))
                      WHEN 'PAYMENT' THEN bp IS NOT NULL AND ap>bp AND confirmed_at IS NOT NULL AND after_state->>'issuedAt' IS NOT NULL
                      WHEN 'PAYMENT_REVERSAL' THEN bp IS NOT NULL AND ap<bp AND confirmed_at IS NOT NULL AND after_state->>'issuedAt' IS NOT NULL
                      ELSE false END
                  END,false) AS evidence_ok
              FROM amounts
            ), bad AS (SELECT count(*) AS invalid FROM checked WHERE NOT evidence_ok),
            good AS (SELECT * FROM checked WHERE evidence_ok),
            signed AS (
              SELECT business_id,kind,reference,min(created_at) AS at FROM good WHERE action='SIGN'
              GROUP BY business_id,kind,reference
            ), issued AS (
              SELECT DISTINCT ON (business_id,entity_id) * FROM good WHERE action='ISSUE' ORDER BY business_id,entity_id,id
            ), facts AS (
              SELECT at,kind,'CONTRACT_SIGNED'::text AS event_type,NULL::numeric AS net,NULL::numeric AS tax,NULL::numeric AS total,NULL::numeric AS cash FROM signed
              UNION ALL SELECT created_at,kind,'INVOICE_ISSUED',an,atax,av,NULL::numeric FROM issued
              UNION ALL SELECT created_at,kind,'INVOICE_ADJUSTED',an-bn,atax-bt,av-bv,NULL::numeric FROM good WHERE action='ADJUST' AND after_state->>'issuedAt' IS NOT NULL
              UNION ALL SELECT created_at,kind,CASE WHEN action='PAYMENT' THEN 'PAYMENT_RECEIVED' ELSE 'PAYMENT_REVERSED' END,NULL::numeric,NULL::numeric,NULL::numeric,ap-bp FROM good WHERE action IN ('PAYMENT','PAYMENT_REVERSAL')
            ), grouped AS (
              SELECT (at AT TIME ZONE 'Asia/Seoul')::date AS day,kind,event_type,count(*) AS events,
                sum(net) AS net,sum(tax) AS tax,sum(total) AS total,sum(cash) AS cash
              FROM facts WHERE at>=? AND at<? GROUP BY day,kind,event_type
            )
            SELECT bad.invalid,g.* FROM bad LEFT JOIN grouped g ON true ORDER BY day,kind,event_type
            """;
    }
}
