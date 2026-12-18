# Status: what was compiled, run and tested

Written 2026-12-18. States: **Verified by execution** (recorded run), **Statically checked**, **Not run**.
Recorded outputs live in `build/reports/` (gitignored; regenerate by re-running the commands).

## Environment actually used (compatibility environment, not the historical one)

| Component | Used here | Historical profile |
| --- | --- | --- |
| JDK | Temurin 8u514-b01, Windows 11 x64 | JDK 1.4/5.0 for a server; Sun WTK 2.5.x for the client |
| Client compile | `-source 1.3 -target 1.3` against cldcapi11-2.0.4 and midpapi20-2.0.4 jars (class major version 47) | CLDC 1.1 + MIDP 2.0 |
| Preverifier | none available: **Not run** | WTK preverify |
| Emulator | MicroEmulator 2.0.4 (Java SE based) | WTK emulator or handsets |
| Database | HSQLDB 1.8.0.10, file mode | same era |
| Build / test | Ant 1.7.1, JUnit 3.8.2 | same era |
| Scripts | Windows `.bat`; Python 3.14.3 for helper scripts only | - |

## Verified by execution

| Check | Result | Record |
| --- | --- | --- |
| `scripts\build.bat tests` | BUILD SUCCESSFUL (two "bootstrap class path not set" warnings from `-source 1.6`) | console |
| `scripts\build.bat all` | BUILD SUCCESSFUL; jar 227293 bytes, equal to MIDlet-Jar-Size in the JAD | console |
| `scripts\build.bat test` | OK (143 tests), 0 failures, 0 errors, 36.276 s | build/reports/test-output.txt |
| `scripts\check-env.bat` | JDK and 8 jars found | console |
| `scripts\init-db.bat` | exit 0; schema, reference data, marker table, generated `config\db.local.properties` | build/reports/init-output.txt |
| `scripts\seed-db.bat` | exit 0, about 9 s; 72 simulated weeks, 2333 dispatcher calls, 576 job runs, 0 job failures | build/reports/seed-output.txt, data/seed-summary.txt |
| Seed counts read back | users 12, customers 125, properties 146, policies 206, coverages 1236, invoices 850, payments 550, claims 54, claim activities 498, documents 38, correspondence 84, tasks 150, notifications 116, audit rows 2225, job runs 576; related operational records 2751 | same |
| Seed targets | customers 125 (>=100), policies 206 (>=150), related records 2751 (>=500), users 12 (>=10) | same |
| `scripts\start-server.bat` | listens on 127.0.0.1:8085; `GET /health` returns `OK` | build/reports/server-console*.txt |
| `python -I scripts\smoke-test.py` | 17 of 17 passed; again 17 of 17 after a stop and restart | build/reports/smoke-output.txt, smoke-output-restart.txt |
| `scripts\stop-server.bat` | server logged shutdown and exited; lock file removed | server console |
| Seed into non-empty DB | refused ("database already holds data"), exit 1 | session run |
| Reset with wrong phrase | refused, exit 1, database intact | session run |
| `scripts\backup-db.bat` | cold copy written to `backups\db-20261218-150217` | console |
| MIDlet in MicroEmulator | launcher, start, login as agent1, main menu, dashboard values from the server (customers 125, active policies 125), refresh then back, customer search "a" and customer detail | docs/screenshots (5 images), emulator-console.txt |
| MIDlet end-to-end pass, hand-driven (2026-12-18) | as agent1: policy search and detail, bind with confirmation, billing view, endorsement (refused outside the term, then applied), underwriting moratoria, claim search and detail, task creation (refused for a non-user assignee, then created), task list, sign out. As adj1: wrong-password refusal, role menu, loss report (refused before the term and for a future date, then accepted as CL00000055), reserve change (estimate 18,000.00, reserve 15,000.00). Each ran once, by hand | screens/ (40 images and README), server-console5.txt |

The 143 tests cover: money and wire codec; rating, cession, claim and policy/underwriting rules; password hashing;
configuration and utilities; every service workflow end to end through the dispatcher; **rollback** at each
fault-injection seam (bind, endorse, cancel, reserve, pay, approve, recover, payment, refund, plan, FNOL), with
row counts compared before and after; **concurrency** (parallel payments against one invoice, parallel claim payments against one reserve, duplicate customer creation, parallel binds); **authorization denial** for each role and audited DENIED rows; **demo-datastore refusals** (non-demo
database, non-empty seed target, wrong reset phrase); HTTP gateway behaviour (GET refused, malformed body, oversize body, health endpoint, Unicode round trip); persistence
across reopen; and batch jobs, including overdue notice and non-payment cancellation.

## Statically checked only

* Client sources use only CLDC 1.1 / MIDP 2.0 APIs, enforced by compiling against those API jars.
* Wire package is shared between client and server and compiled under both settings.

## Not run

* Preverification and any run on Sun WTK or a handset.
* MIDlet screens not driven by hand in the emulator: claim payment and approval, billing payment entry and refunds,
  reports and CSV export, document upload and viewing, correspondence, user and configuration administration, audit
  search, running a job from Operations, change password, and session expiry. Their server operations are covered by
  the JUnit suite, but their screen wiring is untested at the UI level. The screens that were driven are listed in
  `screens/README.md`.
* Database-down behaviour in the MIDlet, and duplicate-submission prevention in the UI.
* Restoring a backup. Remote (non-loopback) access. Long-duration scheduled timers (jobs were run by the seed and by
  tests, not left on a schedule).
* Windows service wrapping, TLS (transport is plain HTTP on loopback by design).

## Known limitations and open review items

* HSQLDB 1.8 serialises writers; the dispatcher also serialises units of work with one lock. Throughput is
  deliberately low.
* Open code-review items that were not closed: AGING and LOSS RATIO report handling of NULL sums; ordering in
  CancellationNoticeJob; Timestamp binding in ClaimsAgingJob; `SET WRITE_DELAY` behaviour on 1.8 in
  `Connect.durable`; `BillingOps.changePlan` when no open invoice has a due date; `DocumentService.mergeValues`
  for POLICY targets; unused reference constants; installment choices (service accepts 1-12, plan operation
  1/2/4/12).
* The seed creates 12 users (target was 10).
* Defect seen in the emulator and not fixed: the policy Billing screen shows the plan's installment count under the
  label "Payments" (`BillingScreens.java` line 100), so a policy with no payments reads "Payments 1".
* A scratch folder `C:\AMM\scratch-j2me` (screenshots and helper scripts from the emulator session) exists outside the
  project and was not deleted.

## Corrected during verification

Test expectations (27 initial failures were all wrong tests); `SchemaTool.tablesExist` widened to any table in
PUBLIC so a foreign database is refused; `DashboardScreens` Refresh captured itself as the Back target; the JAD
MIDlet-Jar-Size was stale (Ant `copy` needed `overwrite="true"`).
