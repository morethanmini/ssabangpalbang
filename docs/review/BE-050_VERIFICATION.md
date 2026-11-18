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
- Final independent review of7d4ae41..16f5990 (fresh read-only reviewer, gpt-6-astra): **Critical0/Important1/Minor1**. Saved XML counts independently read without rerunning tests. Important: ID/count then detail under READ COMMITTED could mix filters and newer mapping/status/deletion. The one TDD fix pass is recorded below; no re-review is dispatched.

## Data/migration safety

Final migration is only new `V60__add_property_listing.sql`. Initial local V59 was never pushed/deployed and was moved after teammate MR53 merged member_block V59. Existing51/52/57/58 and teammate59 SQL remain unchanged, with51 checksum415702483 and52 checksum1869457710 asserted by the new real PostgreSQL test. The coexistence test now asserts59=member_block and60=property_listing. No productionDB/SSH/Jenkins/deployment/repair/history updates.
Before publication/deployment recheck current develop and pending MR migration reservations. New unpublished SQL can move if necessary; applied migrations must never be renumbered.
Earlier re-fetches during regression showed develop7d4ae41 and no other59/60. The final re-fetch found new develop3b5f3a670096bdd4c67af133199a620905bdb95f / MR53 with member_block59. Remote BE050 branch still pointed at kickofffed57b3, proving this task's listing SQL was unpublished. Integration preserves teammate block code and both API document sections; it never renumbers teammate59.

## Implementation rulings

1. Proceed directly under the user's existing implementation/final-review preference within Jira BE-050. Cost if wrong: adjust the API contract before FE integration.
2. Separate listing JSONB detail with immutable audit-based revision snapshots instead of actual transactions/business profile fields. Cost if wrong: later normalize a dedicated revision schema.
3. Duplicate means same office/sourceReference only, not inferred physical identity from area/floor/price. Cost if wrong: add verified unit identity and reconciliation later.
4. Preserve bounded provider floor/move-in/advertising text and explicit manual checks; do not claim legal certification or public release. Cost if wrong: extend structured fields/official validation workflow later.
5. Reserve only new V59 after current MR refs showed no59/60 beyond HEAD; preserve all applied SQL. Cost if wrong: recheck before publication and move only this unpublished migration.

## Final review dispositions

6. Public feed/inquiries/billing/adminFE/scraping remain follow-ups, not silently added. Cost if wrong: implement those integrations before launch.
7. Physical duplicate detection across offices/refs remains unresolved (same as ruling3). Cost if wrong: add verified unit identity/reconciliation policy.
8. Automatic expiry/reconfirmation/completion and PM018 commercial policy remain unresolved. Cost if wrong: stale listings require manual handling until policy and implementation exist.
9. Legal compliance/evidence truth/rights remain operator checks, not certification. Cost if wrong: formal verification is required before public release.
10. Material retrieval/public storage/de-identification/purge remain excluded because only private references are stored and retention is unresolved. Cost if wrong: secure media/retention integration is required before public release.
11. Different offset-page requests are not a frozen list/session. Cost if wrong: concurrent edits may cause cross-page skips/duplicates and require a future cursor contract.
12. Privileged direct SQL tamper resistance is not claimed; immutability is application/transaction level. Cost if wrong: separate DB privilege and tamper-evident audit hardening is needed.
13. Narrow REPEATABLE_READ for list, with a guard rejecting joined lower-isolation callers, preserves ID/count/scalar detail consistency and existing BM grant locks without a second connection. Cost if wrong: concurrent account changes may require retry and internal callers must maintain sufficient isolation.
14. Integrate new develop3b5f3a6/MR53 and move only the unpublished listing59 to60. Cost if wrong: integrated compatibility must be reverified; all existing/applied SQL including teammate59 must remain byte-identical. This is a mechanical unpublished migration reservation change, not a production history edit.
15. Refresh the explicit global FK/UNIQUE/CHECK manifest for SQL V49-60 rather than exclude the stale test or weaken exact comparisons. Cost if wrong: bad expectations could hide a schema regression; definitions were cross-checked against source SQL and actual PostgreSQL checks rerun.

### Important finding, single fix pass

- A first test scheduling spy timed out before the SQL boundary; not counted as feature RED. Replaced with a test-only proxy that invokes the real repository before pausing. No production hook or test-only behavior flag was added.
- Actual PostgreSQL RED4: concurrent remap returned another apartment; status returned PENDING_REVIEW instead of DRAFT; deletion returned0items with total3; a joined READ_COMMITTED caller did not fail. Three different-admin latch scenarios also observed that BM grant revocation waits on the existing row lock (`lock_timeout`).
- Fix: only list uses REPEATABLE_READ; lower isolation join is rejected. Mutations/readiness.assess and all existing authorization checks/locks remain unchanged. No migration changes.
- Final GREEN: `postgresTest --tests '*PropertyListingPostgresTest' --tests '*ListingAdminHttpPostgresTest'`: **2suites/26tests, 0 failures/errors/skips**, including all4 new snapshot tests and real grant lock/revocation assertions (1m51s).
- Post-fix expanded PostgreSQL (same13 class patterns as above, temporary2GB init for class progress): **13suites/124tests, 0 failures/errors/skips**, 3m42s. Previous120 count is the pre-fix baseline, not the final count.
- Post-fix full regression: **416suites/3,019tests:2,982 passed/37conditional skips/0failures/errors**, 8m5s. The important finding is fixed by4 observed RED→GREEN cases and a green suite; no re-review.
- First integrated develop3b5f3a6/V60 run:132tests/131passed/1failure. The sole failure was the newly included Be033 global schema manifest, missing pre-existing BM49-58/STT52 plus new60 metadata. New listing and teammate member-block runtime tests passed. The manifest kept exact set comparisons, grouped softly for complete diagnostics, then was extended with explicit reviewed FK/UNIQUE/CHECK expectations. Source migrations were not altered.
- Strict manifest RED→GREEN: `postgresTest --tests '*Be033ErdV7ConstraintPostgresTest'`: **3tests/0failures/errors/skips** after updating the manifest.
- Fresh final integrated PostgreSQL run: previous13 patterns plus `*MemberBlockPostgresTest` and `*Be033ErdV7ConstraintPostgresTest`: **15suites/132tests, 0failures/errors/skips**,5m7s. V59/V60 coexist, exact global schema metadata matches source and listing/auth guards remain green.
- Fresh final integrated full run: **418suites/3,027tests:2,990passed/37conditional skips/0failures/errors**,13m29s, temporary2GB/one worker. This is the final integrated count; earlier counts are historical snapshots. `git diff --check` and staged equivalent passed. No production deployment is claimed.

### Deferred minors

- Invalid-price tests are SALE-heavy. Parameterized JEONSE zero/fractional deposit, monthly zero/fractional rent, negative deposit and mixed-type invalid cases can be added later. Validation code exists and valid JEONSE/monthly cases are covered; this polish was not mixed into the correctness fix.

No final code push/MR/merge/deployment is authorized by the current implementation request; the branch remains local beyond its kickoff push. Final read-only Jira status refresh timed out; no manual status change was performed. Kickoff In Progress was verified before implementation.
