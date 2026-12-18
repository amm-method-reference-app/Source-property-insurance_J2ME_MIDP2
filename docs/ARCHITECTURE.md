# Architecture, research and component map

Build and run status for everything below is in [STATUS.md](STATUS.md).

## Research (fetched pages; web search was unavailable in this session)

| Fact | Source fetched |
| --- | --- |
| CLDC 1.1 (JSR 139) final 2003-03-27; MIDP 2.0 (JSR 118) final 2002-11-20 | jcp.org JSR detail pages 118 and 139 |
| J2ME announced 1999-06-15; MIDP 3 final 2009-12-09 (so the 2000-2010 era spans CLDC 1.0/1.1 and MIDP 1.0/2.0) | Wikipedia "Java Platform, Micro Edition" |
| HSQLDB 1.8.0.10 jar dated 2009-05-19; file mode, SQL via JDBC | Maven Central listing; Wikipedia "HSQLDB" |
| MicroEmulator 2.0.4 runs MIDP 2.0 / CLDC 1.1 MIDlets on a desktop JVM | Maven Central (org.microemu); Wikipedia "MicroEmulator" |
| Apache Ant 1.7.1 binaries | archive.apache.org/dist/ant/binaries |
| Oracle Java ME archive and the Sun Wireless Toolkit were not retrievable (HTTP 403) | - |

Compatibility choices and their limits are in STATUS.md. The historical profile (Sun WTK 2.5.x, a JDK 1.4/5.0-era
server) was **not** reproduced.

## Topology

```
 MIDlet (CLDC 1.1 / MIDP 2.0, LCDUI, HttpConnection)
        |  HTTP POST /pi, tab-separated text  (127.0.0.1:8085)
        v
 HttpGateway (com.sun.net.httpserver, 8 threads, 64 KB body cap, GET /health)
        v
 Dispatcher (86 operations; session check, permission check, audit of denials)
        v
 Services (customer, policy, claim, billing, underwriting, document, workflow, admin, report, system)
        v                          v
 Rules (rating, premium,       Database.tx (one lock, JDBC commit/rollback)
 cession, claim, policy states)       v
                                 HSQLDB 1.8.0.10 file database  data/db/pi
 JobRunner: 9 batch jobs (run on demand through job.run or on config schedule)
```

## Wire protocol

Request lines: `OP<TAB>name`, `TOKEN<TAB>token`, `P<TAB>key<TAB>value`. Response lines: `S OK|ERR`, `C code`,
`M message`, `F key value`, `R set cell...`. Values escape backslash, tab, CR and LF. Application errors travel
as HTTP 200 with `S ERR`; transport errors use 405, 400, 413 and 500 only. Money is integer cents (`Money`).

## Security model

PBKDF2-HMAC-SHA1 with a random per-user salt; five failures lock an account for 15 minutes; sessions expire after
20 idle minutes; every operation maps to a permission; eight roles map to permission sets in `Perms`. Denials are
written to the audit log. The client hides menu items by role but enforcement is on the server only.
Limitations: plain HTTP, no TLS; application checks cannot stop anyone with direct access to the database files.

## Transactions

`Database.tx` runs one unit of work under a re-entrant lock and commits or rolls back. `Faults` provides named
failure points used by the rollback tests to prove no partial rows remain.

## Mapping of required areas to code

| Area | Main classes |
| --- | --- |
| Authentication, sessions, lockout | `security.Authenticator`, `Sessions`, `PasswordHasher`, `Perms` |
| Customers and properties | `service.CustomerService` |
| Policies | `PolicyService`, `PolicyOps`, `rules.RatingEngine`, `PolicyStates`, `UwRules` |
| Claims | `ClaimService`, `ClaimOps`, `rules.ClaimRules` |
| Underwriting, reinsurance | `UnderwritingService`, `rules.CessionCalculator`, `RatingStore` |
| Billing | `BillingService`, `BillingOps` |
| Documents, correspondence, tasks | `DocumentService`, `WorkflowService` |
| Reports | `ReportService`, `util.Csv` |
| Admin, audit, system | `AdminService`, `SystemService`, `security.Audit` |
| Batch | `batch.*` (Renewal, Expiration, PaymentBatch, CancellationNotice, FraudScoring, ReserveRecalc, ReinsuranceAllocation, ClaimsAging, Purge) |
| Demo tooling | `tools.DemoTool`, `Seed`, `ReferenceData`, `db.SchemaTool` |
| MIDlet | `midlet.*` (24 files; one `*Screens` class per area) |

## Not implemented or simplified

* No preverified build, no JAR signing, no push, no SMS. The MIDlet needs a network profile with HttpConnection.
* Report "print/preview" is the on-screen result list and CSV text; there is no printing on a phone.
* Documents are small synthetic text (limit `doc.max.bytes`, default 20000), stored under `data/documents`.
* Payment batch reads a local inbox folder (a simulated bank file), not a bank.
