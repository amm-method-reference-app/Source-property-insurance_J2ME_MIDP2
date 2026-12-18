# Operations guide

Commands run from the project folder in PowerShell. Which of these were executed is recorded in
[STATUS.md](STATUS.md); backup restore and remote access were **not run**.

## Start-up order

1. `scripts\check-env.bat` - confirms the JDK and the eight jars.
2. `scripts\build.bat all` - compiles server and client, builds `build\dist\PropertyInsurance.jar/.jad`.
3. `scripts\init-db.bat` - creates schema and reference data, writes `config\db.local.properties` (random password).
4. `scripts\seed-db.bat` - synthetic history; writes `data\demo-credentials.txt` and `data\seed-summary.txt`.
5. `scripts\start-server.bat` - server on 127.0.0.1:8085. Check `http://127.0.0.1:8085/health` returns `OK`.
6. `scripts\run-client.bat` - MicroEmulator opens the MIDlet (server URL comes from JAD property `PI-Server-URL`).

Shutdown: `scripts\stop-server.bat` (writes `data\stop.signal`; the server closes the database cleanly) or Ctrl+C.

## Configuration

`config\server.properties` holds endpoint, session timeout, paths and job schedules (`job.<name>.minutes`, 0 means
manual only). Any key may be overridden by system property `pi.<key>` or environment variable `PI_<KEY>`.
Business thresholds (auth lockout, refund approval, claim approval, fraud score, tax, commission, referral limits)
are database settings editable by an administrator (`config.set`).

| Key | Default |
| --- | --- |
| server.host / server.port / server.allow.remote | 127.0.0.1 / 8085 / false |
| session.idle.minutes | 20 |
| db.path / documents.dir | data/db/pi / data/documents |
| batch.payments.inbox / processed | data/inbox / data/processed |
| log.file | logs/server.log |

## Network matrix

| From | To | Port | Protocol | Default |
| --- | --- | --- | --- | --- |
| MIDlet / emulator | server | 8085 | HTTP | loopback only |
| Server | HSQLDB | none | in-process file mode | no listener |
| Any | internet | - | not used at run time | - |

A handset on a real network would need `server.host`/`allow.remote` changes and TLS in front; neither was tested.

## Jobs

Run on demand as an administrator (MIDlet: Operations, or wire op `job.run`): RENEWAL, EXPIRATION, PAYMENT_BATCH,
CANCEL_NOTICE, FRAUD_SCORING, RESERVE_RECALC, REINS_ALLOCATION, CLAIMS_AGING, PURGE. History is in
`job_run` (`job.history`). Failures are logged and recorded; a failing job does not stop the others.

## Logs

`logs\server.log*` records lifecycle, jobs and failures; passwords and tokens are never logged. Internal errors
return only `INTERNAL` to the client; details stay in the log and in `error_log`.

## Backup and restore

Backup (server stopped; the script refuses when `data\db\pi.lck` exists):

```powershell
scripts\backup-db.bat
```

Restore **(procedure only, not run)**: stop the server, rename `data\db` to `data\db.old`, copy the wanted
`backups\db-<stamp>` folder to `data\db`, start the server and run the smoke test.

## Reset

```powershell
scripts\reset-db.bat
```

It asks for the exact phrase `DELETE DEMO DATA`, and refuses a database without the demo marker or a non-local URL.
Afterwards run `init-db.bat` and `seed-db.bat` again.

## Troubleshooting

| Symptom | Likely cause and action |
| --- | --- |
| `JAVA_HOME does not point to a JDK` | set `JAVA_HOME` or edit `scripts\env.bat` |
| MISSING jar in check-env | set `TOOLS_LIB` to the jar folder |
| init says tables exist | database already created; use reset (typed phrase) |
| seed says "database already holds data" | by design; reset first |
| server will not start, lock error | another server is running or stopped uncleanly; stop it by process id, then retry |
| MIDlet shows a connection error | server not running, or wrong `PI-Server-URL` in the JAD |
| Account locked | five bad passwords; wait 15 minutes or an administrator uses `user.reset` |
| "Password change required" | after a reset, change the password in the MIDlet (10+ characters, a letter and a digit) |
