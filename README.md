# Property Insurance Training System (J2ME MIDP 2.0 / CLDC 1.1)

A fictional, synthetic-data, **non-production** training application. A MIDlet client talks over HTTP to a
Java SE application server backed by an HSQLDB file database. Original source; no code copied from the
reference material.

## What has and has not been compiled, run and tested

State vocabulary: **Verified by execution** (a recorded run exists), **Statically checked**, **Not run**.
Full detail and the file each result is recorded in: [docs/STATUS.md](docs/STATUS.md).

| Item | State | Recorded in |
| --- | --- | --- |
| Server, shared wire package and tests compile (`build.bat tests`, JDK 8, `-source 1.6`) | Verified by execution | build/reports/test-output.txt |
| MIDlet client compiles against CLDC 1.1 / MIDP 2.0 API jars (`-source 1.3 -target 1.3`) and is packaged (`build.bat all`) | Verified by execution | console output of that run |
| JUnit 3.8.2 suite: 143 tests, 0 failures, 0 errors, 36.3 s | Verified by execution | build/reports/test-output.txt |
| Database init, seed (125 customers, 206 policies, 2751 related records, 12 users), restart persistence | Verified by execution | build/reports/init-output.txt, seed-output.txt |
| HTTP smoke test against the running server: 17 of 17 checks, run twice (before and after a restart) | Verified by execution | build/reports/smoke-output*.txt |
| Refusals: seed into a non-empty DB, reset without the typed phrase | Verified by execution | session log; also covered by DemoToolTest |
| Cold backup script | Verified by execution (backup only) | backups/ folder |
| MIDlet in MicroEmulator 2.0.4: launch, login, main menu, dashboard (refresh and back), customer search and detail | Verified by execution (manual, screenshots in docs/screenshots) | docs/screenshots |
| MIDlet end-to-end pass by hand (agent1 and adj1): policy search, bind, billing view, endorsement, underwriting moratoria, claim search and detail, tasks, loss report (FNOL), reserve change, sign out, with server-side refusals | Verified by execution (manual, once; 40 screenshots in screens/) | screens/README.md |
| MIDlet screens not driven: claim payment and approval, billing payment and refund, reports and CSV, documents, correspondence, administration, audit search, job run, change password, session expiry | **Not run** in the emulator (the server operations behind them are covered by the JUnit suite) | - |
| Preverification (MIDP class preverifier), Sun Wireless Toolkit, any real handset | **Not run** (not obtainable here) | - |
| Backup restore, remote (non-loopback) use, scheduled-job timers over a long period | **Not run** | - |

**Compatibility environment.** The historical profile (2000-2010, MIDP 2.0 / CLDC 1.1) normally pairs
Sun Wireless Toolkit 2.5.x with a JDK 1.4/5.0-era server. This machine builds and runs with Temurin JDK 8u514,
MicroEmulator 2.0.4, HSQLDB 1.8.0.10 (2009) and Ant 1.7.1. Results above are for that environment only.
Web search was unavailable in this session; release facts were fetched from authoritative pages directly
(see docs/ARCHITECTURE.md, "Research").

## Layout

| Path | Contents |
| --- | --- |
| `src/client/com/amm/pi/midlet` | MIDlet UI (LCDUI) and HTTP client, 24 files |
| `src/server/com/amm/pi/server` | gateway, dispatcher (86 operations), services, rules, security, batch jobs, DB, tools; `wire` package shared with the client |
| `database/01-schema.sql` | 36 tables, 27 indexes |
| `test/` | JUnit 3.8.2 tests (143) |
| `config/` | `server.properties`; `db.local.properties.example` (the real file is generated, never committed) |
| `scripts/` | build, init, seed, start/stop, backup, reset, tests, LOC, smoke test, usage extraction |
| `docs/` | STATUS, ARCHITECTURE, OPERATIONS, project-summary.html, token-usage-and-time.html |

## Prerequisites

Windows with a JDK (8 used), and the jars in one folder (default `C:\AMM\tools-j2me\lib`, override with
`TOOLS_LIB`; JDK override with `JAVA_HOME`): hsqldb-1.8.0.10, junit-3.8.2, ant 1.7.1 (three jars),
cldcapi11-2.0.4, midpapi20-2.0.4, microemulator-2.0.4. Python 3 is needed only for the smoke test, LOC and
usage scripts. Licences: HSQLDB (BSD-style), JUnit (CPL), Ant (Apache 2.0), MicroEmulator (Apache 2.0 / LGPL);
the jars are not bundled.

## Quick start (PowerShell, from the project folder)

```powershell
scripts\check-env.bat
```

```powershell
scripts\build.bat all
```

```powershell
scripts\init-db.bat
```

```powershell
scripts\seed-db.bat
```

```powershell
scripts\start-server.bat
```

In a second console, run the MIDlet (after `build.bat all`):

```powershell
scripts\run-client.bat
```

Sign-ins are synthetic. `seed-db.bat` writes them to `data\demo-credentials.txt` (untracked; passwords are
generated and are never logged or committed). Role users: admin1, agent1-3, uw1-2, adj1-2, cmgr1, bill1,
bmgr1, audit1. Stop the server with `scripts\stop-server.bat` (or Ctrl+C in its console).

Tests and checks:

```powershell
scripts\build.bat test
```

```powershell
python -I scripts\smoke-test.py
```

The smoke test needs the server running and the seeded database. More in [docs/OPERATIONS.md](docs/OPERATIONS.md).

## Safeguards

* Servers bind to 127.0.0.1 unless `server.allow.remote=true`.
* Init, seed and reset refuse any datastore that lacks the marker `PI-TRAINING-DEMO-DB` or is not a local
  `jdbc:hsqldb:file:` URL; seed refuses a database that already holds tables; reset needs the typed phrase
  `DELETE DEMO DATA`.
* No credentials are in source. `config/db.local.properties` is generated by `init-db.bat`.
* All data is synthetic. This is not for production use. Passwords are hashed with a per-user salt
  (PBKDF2 with HMAC-SHA1, 20000 iterations by default), but the transport is plain HTTP.

## Size

Measured by `python -I scripts/loc.py` (rules in the script header): application Java 10273 code lines,
test Java 2237, together 12510 (target about 10000, reference range 8500-11500: application code alone is in
range, application plus tests is above it). SQL, config, scripts and docs are reported separately in
docs/project-summary.html.
