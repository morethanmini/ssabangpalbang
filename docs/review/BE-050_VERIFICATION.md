# BE-050 verification

Jira S15P31F104-187, 박재명, 8SP/S03 unchanged. Base develop `7d4ae41b6fe82aafdaaf407ec3fddecd3b87d39d`, kickoff `fed57b3`, core `f809e31`.
The kickoff branch push and actual Jira In Progress were verified before product implementation. BE-049/BE-071 were Done. No other issue/status/sprint/assignee was changed.

## Scope

Private administrator asking-price listing CRUD, immutable office/source reference, existing Seoul apartment mapping, versioned review/status/soft-delete, audit and historical detail snapshots. Uses the real BE-071 BM session and CSRF; no member-as-admin identity.
Current candidate evaluation uses scalar DB values (including business, office verification/deadline/region and apartment identity), not managed entity cache. All external display/inquiry flags remain false. Public FE/API, scraping, storage access, inquiries, billing and unresolved policies are not activated.

## Tests observed

- Task1 RED: corrected a test-only syntax typo, then `compileTestJava` failed for absent listing types (15 errors). The syntax error was not counted as the feature RED.
- Task1 first GREEN attempt: test context omitted `member.entity.FcmToken` while scanning its repository. Broadened only the isolated test entity scan to the same member root used by existing BM HTTP tests.
- `postgresTest --tests '*PropertyListingPostgresTest'`: **14 tests, 0 failures/errors/skips** with real Flyway migration and Hibernate validate.
- Task2 RED: **8 tests** failed with expected201/400 vs actual404, because the listing route did not exist; real login/business/office setup succeeded.
- `test --tests '*ListingAdminHttpTest' --tests '*BrokerAdminHttpTest' --tests '*PartnerAdminHttpTest'`: **22 tests, 0 failures/errors/skips**. A harmless unmatched extra pattern was omitted here for clarity.
- Expanded PostgreSQL: `postgresTest --tests '*Bm*PostgresTest' --tests '*AdminBusinessPostgresTest' --tests '*PresaleCampaignPostgresTest' --tests '*CampaignFeedPostgresTest' --tests '*Broker*PostgresTest' --tests '*Partner*PostgresTest' --tests '*Listing*PostgresTest' --tests '*ContentReport*PostgresTest'`: **13 suites/120 tests, 0 failures/errors/skips**, 3m36s. Covers existing business/campaign/feed/admin actor migration/session/authorization/broker/partner/content-report and new listing core/HTTP.
- Full regression: `gradlew.bat -I C:/Users/SSAFY/Documents/싸방팔방/tmp/mr48-fix-test-2g.gradle test --console=plain`: **416 suites/3,019 tests: 2,982 passed, 37 conditional skips, 0 failures/errors**, 7m33s. Temporary init uses2GB/one fork; repository/production JVM settings unchanged. Skips are not counted as passes or production verification.
- Final independent review: pending.

## Data/migration safety

Only new `V59__add_property_listing.sql`. Existing51/52/57/58 SQL unchanged, with51 checksum415702483 and52 checksum1869457710 asserted by the new real PostgreSQL test. No productionDB/SSH/Jenkins/deployment/repair/history updates.
Before publication/deployment recheck current develop and pending MR migration reservations. New unpublished SQL can move if necessary; applied migrations must never be renumbered.
Remote develop and all currently advertised F104 MR heads were re-fetched during regression; develop remained7d4ae41 and no other V59/V60 was present (only this branch's new V59).

## Implementation rulings

1. Proceed directly under the user's existing implementation/final-review preference within Jira BE-050. Cost if wrong: adjust the API contract before FE integration.
2. Separate listing JSONB detail with immutable audit-based revision snapshots instead of actual transactions/business profile fields. Cost if wrong: later normalize a dedicated revision schema.
3. Duplicate means same office/sourceReference only, not inferred physical identity from area/floor/price. Cost if wrong: add verified unit identity and reconciliation later.
4. Preserve bounded provider floor/move-in/advertising text and explicit manual checks; do not claim legal certification or public release. Cost if wrong: extend structured fields/official validation workflow later.
5. Reserve only new V59 after current MR refs showed no59/60 beyond HEAD; preserve all applied SQL. Cost if wrong: recheck before publication and move only this unpublished migration.

Deferred minors and final review decisions will be recorded after the review. No final code push/MR/merge/deployment is authorized by the current implementation request; the branch remains local beyond its kickoff push.
