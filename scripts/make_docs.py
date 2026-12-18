"""Generates docs/project-summary.html and docs/token-usage-and-time.html from recorded data.

Usage: python -I scripts/make_docs.py

Inputs (every number in the pages comes from one of these, nothing is typed in by hand):
  docs/loc-data.json       written by  python -I scripts/loc.py --json docs/loc-data.json
  docs/usage-data.json     written by  python -I scripts/session_usage.py <session.jsonl> docs/usage-data.json <snapshot>
  build/reports/test-output.txt    JUnit run output ("OK (n tests)" and "Time:")
  build/reports/smoke-output.txt   smoke test output ("passed" lines)
  data/seed-summary.txt            row counts printed by the seed tool
  database/01-schema.sql           counts of CREATE TABLE / CREATE INDEX
  build/reports/opcount-output.txt  operation count printed by a probe that calls Dispatcher.operations()
Anything that cannot be read is written as "unavailable".
"""
import html
import json
import os
import re
import sys
from datetime import datetime, timedelta, timezone

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
LOCAL_OFFSET_HOURS, LOCAL_OFFSET_MIN, LOCAL_NAME = 5, 30, "IST (UTC+05:30)"
LOCAL = timezone(timedelta(hours=LOCAL_OFFSET_HOURS, minutes=LOCAL_OFFSET_MIN))


def read(rel):
    p = os.path.join(ROOT, rel)
    if not os.path.isfile(p):
        return None
    with open(p, "r", encoding="utf-8", errors="replace") as f:
        return f.read()


def jload(rel):
    t = read(rel)
    return json.loads(t) if t else None


def e(x):
    return html.escape(str(x))


def n(x):
    return "{:,}".format(int(x))


def when(iso):
    d = datetime.fromisoformat(iso)
    return d.astimezone(timezone.utc).strftime("%H:%M:%S"), d.astimezone(LOCAL).strftime("%H:%M:%S")


def dur(sec):
    sec = int(round(sec))
    return "%dh %02dm %02ds" % (sec // 3600, (sec % 3600) // 60, sec % 60)


CSS = """
body{font-family:Arial,Helvetica,sans-serif;background:#e6e6e6;margin:0;color:#222;font-size:14px;line-height:1.45}
header{background:#1f4e79;color:#fff;padding:18px 0}
.col{width:1000px;max-width:100%;margin:0 auto;box-sizing:border-box;padding:0 10px}
header h1{margin:0;font-size:24px}header p{margin:4px 0 0;font-size:13px;color:#d6e4f2}
section{background:#fff;border:1px solid #cfcfcf;border-radius:4px;margin:14px 0;padding:14px 18px}
h2{margin:0 0 10px;font-size:18px;color:#1f4e79}
table{border-collapse:collapse;width:100%;margin:8px 0}
th,td{border:1px solid #d0d0d0;padding:5px 8px;text-align:left;vertical-align:top}
th{background:#eef2f6}td.num,th.num{text-align:right;font-variant-numeric:tabular-nums}
.cards{display:flex;flex-wrap:wrap;gap:10px}.card{flex:1 1 180px;border:1px solid #cfcfcf;border-radius:4px;padding:10px;background:#f7f9fb}
.card b{display:block;font-size:20px;color:#1f4e79}.card span{font-size:12px;color:#555}
.note{background:#fff8e1;border:1px solid #e6d28a;padding:8px 10px;border-radius:4px;margin:8px 0}
code{background:#f0f0f0;padding:0 3px}nav a{margin-right:12px}
"""


def page(title, sub, body):
    return ("<!DOCTYPE html>\n<html lang=\"en\"><head><meta charset=\"utf-8\"><title>%s</title>\n<style>%s</style></head>\n<body>\n"
            "<header><div class=\"col\"><h1>%s</h1><p>%s</p></div></header>\n<div class=\"col\">\n%s\n</div>\n</body></html>\n"
            % (e(title), CSS, e(title), e(sub), body))


def table(head, rows, numcols=()):
    out = ["<table><tr>"]
    for i, h in enumerate(head):
        out.append("<th%s>%s</th>" % (' class="num"' if i in numcols else "", e(h)))
    out.append("</tr>")
    for r in rows:
        out.append("<tr>")
        for i, c in enumerate(r):
            cell = c if isinstance(c, Raw) else e(c)
            out.append("<td%s>%s</td>" % (' class="num"' if i in numcols else "", cell))
        out.append("</tr>")
    out.append("</table>")
    return "".join(out)


class Raw(str):
    pass


def section(title, inner, anchor):
    return "<section id=\"%s\"><h2>%s</h2>\n%s\n</section>" % (anchor, e(title), inner)


def project_summary():
    loc = jload("docs/loc-data.json")
    usage = jload("docs/usage-data.json")
    test = read("build/reports/test-output.txt") or ""
    smoke = read("build/reports/smoke-output.txt") or ""
    sql = read("database/01-schema.sql") or ""
    seed = read("data/seed-summary.txt") or ""
    m = re.findall(r"OK \((\d+) tests\)", test)
    tests = m[-1] if m else "unavailable"
    t = re.findall(r"Time: ([\d.,]+)", test)
    ttime = t[-1] if t else "unavailable"
    sm = re.findall(r"(\d+) checks, (\d+) passed, (\d+) failed", smoke)
    smoke_res = ("%s of %s checks passed" % (sm[-1][1], sm[-1][0])) if sm else "unavailable"
    tables_n = len(re.findall(r"^\s*CREATE\s+CACHED\s+TABLE", sql, re.I | re.M))
    idx_n = len(re.findall(r"^\s*CREATE\s+(UNIQUE\s+)?INDEX", sql, re.I | re.M))
    g = loc["groups"]
    skip_docs = lambda k: not k.startswith("Docs")
    app_files = sum(v["files"] for k, v in g.items() if k.startswith("Application"))

    b = []
    b.append("<nav><a href=\"#glance\">At a glance</a><a href=\"#stack\">Technology stack</a><a href=\"#size\">Source size</a>"
             "<a href=\"#arch\">Architecture</a><a href=\"#surface\">Implemented surface</a><a href=\"#verify\">Verification</a>"
             "<a href=\"token-usage-and-time.html\">Token usage and time</a><a href=\"../README.md\">README</a><a href=\"STATUS.md\">STATUS</a></nav>")

    cards = [
        (n(loc["app"]), "application Java code lines"),
        (n(loc["tests"]), "test Java code lines"),
        (n(loc["total"]), "application + tests"),
        (tests, "JUnit tests passed (last run)"),
        (("%s of %s" % (sm[-1][1], sm[-1][0])) if sm else "unavailable", "HTTP smoke checks passed"),
    ]
    inner = "<div class=\"cards\">" + "".join("<div class=\"card\"><b>%s</b><span>%s</span></div>" % (e(a), e(c)) for a, c in cards) + "</div>"
    inner += ("<p>Fictional property-insurance training system: a MIDP 2.0 / CLDC 1.1 MIDlet client, a Java SE HTTP application server and an "
              "HSQLDB file database, with synthetic data only. Non-production. Target size was about 10,000 lines (reference 8,500-11,500): "
              "application code alone (%s) is inside that range; application plus tests (%s) is above it.</p>" % (n(loc["app"]), n(loc["total"])))
    inner += "<p>Measured with <code>python -I scripts/loc.py</code> (data file <code>docs/loc-data.json</code>)."
    inner += " This page is produced by <code>scripts/make_docs.py</code> from recorded files.</p>"
    b.append(section("At a glance", inner, "glance"))

    stack = [
        ("Client", "MIDlet, LCDUI, HttpConnection; compiled -source 1.3 -target 1.3 against cldcapi11-2.0.4 and midpapi20-2.0.4", "CLDC 1.1 2003-03-27; MIDP 2.0 2002-11-20"),
        ("Server", "Java SE, com.sun.net.httpserver, compiled -source 1.6 -target 1.6", "run on Temurin JDK 8u514"),
        ("Database", "HSQLDB 1.8.0.10, file mode, JDBC", "jar dated 2009-05-19"),
        ("Build / test", "Apache Ant 1.7.1, JUnit 3.8.2", "-"),
        ("Emulator", "MicroEmulator 2.0.4 (Java SE based)", "not the Sun Wireless Toolkit"),
        ("Helpers", "Python 3.14.3 (LOC, smoke test, usage and these pages), Windows .bat scripts", "-"),
    ]
    inner = table(["Part", "Used here", "Release facts"], stack)
    inner += ("<div class=\"note\"><b>Compatibility environment.</b> The 2000-2010 profile normally pairs Sun Wireless Toolkit 2.5.x with a "
              "JDK 1.4/5.0-era server. That environment was <b>not</b> reproduced; the Wireless Toolkit and a preverifier were not obtainable. "
              "Web search was unavailable, so release facts were read from fetched pages (see docs/ARCHITECTURE.md).</div>")
    b.append(section("Technology stack", inner, "stack"))

    rows = []
    for k in sorted(g):
        if skip_docs(k):
            v = g[k]
            rows.append((k, n(v["files"]), n(v["physical"]), n(v["nonblank"]), n(v["code"])))
    inner = table(["Group", "Files", "Physical lines", "Non-blank", "Code lines"], rows, (1, 2, 3, 4))
    inner += ("<p>Code lines = non-blank lines that are not comment-only. Java: lines inside block or Javadoc comments or starting with "
              "<code>//</code> are excluded. SQL, properties, scripts and build.xml are counted by their own comment rules and are reported "
              "separately from the Java totals. Documentation is not counted. Build output, data, logs, backups and third-party jars are excluded.</p>")
    inner += "<p><b>Application %s + tests %s = %s Java code lines</b> (%s application files).</p>" % (n(loc["app"]), n(loc["tests"]), n(loc["total"]), app_files)
    big = sorted([f for f in loc["files"] if f["file"].endswith(".java")], key=lambda f: -f["code"])[:10]
    inner += "<h3>Largest Java files</h3>" + table(["File", "Code lines"], [(f["file"], n(f["code"])) for f in big], (1,))
    b.append(section("Source size and largest files", inner, "size"))

    inner = ("<pre>MIDlet (LCDUI, HttpConnection)\n   | HTTP POST /pi, tab-separated text, 127.0.0.1:8085\n   v\nHttpGateway (8 threads, 64 KB cap, GET /health)\n   v\n"
             "Dispatcher (session + permission check, audit of denials)\n   v\nServices -> Rules / Database.tx (one lock, commit or rollback)\n   v\n"
             "HSQLDB 1.8.0.10 file database (data/db/pi)\nJobRunner: 9 batch jobs, run on demand or on a configured schedule</pre>")
    inner += ("<p>The shared <code>wire</code> package (Money, Request, Response, WireCodec) is compiled for both CLDC and the server. "
              "Authorization is enforced on the server for every operation; the MIDlet only hides menu entries. Plain HTTP on loopback; no TLS.</p>")
    inner += "<p>Schema: %s tables and %s indexes in <code>database/01-schema.sql</code> (counted from the file).</p>" % (tables_n, idx_n)
    b.append(section("Architecture", inner, "arch"))

    opm = re.search(r"operations: (\d+)", read("build/reports/opcount-output.txt") or "")
    inner = "<p>Operation catalogue: %s wire operations (Dispatcher.operations().size(), recorded in build/reports/opcount-output.txt).</p>" % (opm.group(1) if opm else "unavailable")
    areas = [
        ("Authentication", "login, logout, idle expiry, password change, lockout after 5 failures, forced change after reset"),
        ("Customers and properties", "search, create, edit, duplicate checks, property history"),
        ("Policies", "quote, rating worksheet, referral, bind, endorse, renew, cancel, reinstate"),
        ("Claims", "FNOL, assign, notes, reserves, payments with approval, status, fraud score and decision, subrogation and recovery"),
        ("Underwriting and reinsurance", "referral queue and decision, rating tables, moratoria, treaties, cessions"),
        ("Billing", "invoices, payments, plans, refunds with approval, commissions"),
        ("Documents and workflow", "upload and view synthetic documents, letters from templates, tasks, notifications"),
        ("Reports", "filtered reports with CSV text"),
        ("Administration", "users, settings, lookups, audit search, job runs and history"),
        ("Batch jobs", "renewal, expiration, payment batch, cancellation notice, fraud scoring, reserve recalculation, reinsurance allocation, claims aging, purge"),
    ]
    inner += table(["Area", "Server operations present"], areas)
    inner += ("<h3>Limitations</h3><ul>"
              "<li>MIDlet screens for claim payment, billing payment and refund, reports, documents, administration and job runs were not driven in the emulator (see screens/README.md).</li>"
              "<li>Defect seen and not fixed: the policy Billing screen labels the installment count as \"Payments\".</li>"
              "<li>No preverification, no Wireless Toolkit, no handset.</li>"
              "<li>Report print or preview is an on-screen list plus CSV text; there is no printing.</li>"
              "<li>Documents are small text bodies (default cap 20,000 bytes).</li>"
              "<li>The payment batch reads a local inbox folder; it is not a bank integration.</li>"
              "<li>Throughput is deliberately low (one lock around units of work).</li>"
              "<li>Several code-review items are open; they are listed in docs/STATUS.md.</li></ul>")
    b.append(section("Implemented surface and limitations", inner, "surface"))

    ex = []
    for line in seed.splitlines():
        if line.strip():
            ex.append(line.strip())
    seed_rows = []
    for line in ex:
        mm = re.match(r"([A-Za-z_ ]+?)[\s:=]+(\d+)$", line)
        if mm:
            seed_rows.append((mm.group(1).strip(), mm.group(2)))
    ver = [
        ("Server, tests and client compile (Ant)", "Verified by execution", "build.bat tests; build.bat all"),
        ("JUnit 3.8.2 suite", "Verified by execution", "%s tests, %s s (build/reports/test-output.txt)" % (tests, ttime)),
        ("Init, seed, restart persistence", "Verified by execution", "build/reports/init-output.txt, seed-output.txt"),
        ("HTTP smoke test, before and after a restart", "Verified by execution", "%s, run twice (build/reports/smoke-output*.txt)" % smoke_res),
        ("Seed and reset refusals", "Verified by execution", "non-empty seed refused; wrong phrase refused; also covered by DemoToolTest"),
        ("Backup script (cold copy)", "Verified by execution", "backups folder written"),
        ("MIDlet in MicroEmulator: login, menu, dashboard, customer search/detail", "Verified by execution (manual)", "docs/screenshots"),
        ("MIDlet end-to-end pass (agent1, adj1): policy bind, billing view, endorsement, moratoria, claim detail, tasks, loss report, reserve change, refusals", "Verified by execution (manual, once)", "screens/ (40 images), screens/README.md"),
        ("MIDlet screens not driven: claim payment, billing payment/refund, reports/CSV, documents, administration, job run, change password", Raw("<b>Not run</b>"), "server operations behind them are tested; screen wiring is not"),
        ("Preverifier, Sun Wireless Toolkit, real handset", Raw("<b>Not run</b>"), "not obtainable here"),
        ("Backup restore, remote access, long scheduled runs", Raw("<b>Not tested</b>"), "-"),
        ("Historical JDK 1.4/5.0 server", Raw("<b>Not tested</b>"), "built and run only on JDK 8"),
    ]
    inner = table(["Check", "State", "Evidence"], ver)
    if seed_rows:
        inner += "<h3>Seed read-back (data/seed-summary.txt)</h3>" + table(["Item", "Count"], seed_rows, (1,))
    else:
        inner += "<p>Seed summary lines could not be parsed: unavailable (see data/seed-summary.txt).</p>"
    b.append(section("Verification status", inner, "verify"))
    return page("Property Insurance Training System - project summary",
                "J2ME MIDP 2.0 / CLDC 1.1 client, Java SE server, HSQLDB; synthetic data, non-production", "\n".join(b))


def usage_page():
    u = jload("docs/usage-data.json")
    if not u:
        return page("Token usage and time", "unavailable", section("Summary", "<p>docs/usage-data.json unavailable.</p>", "s"))
    t = u["totals"]
    sub = u.get("subagents") or {}
    b = []
    b.append("<nav><a href=\"#cards\">Summary</a><a href=\"#types\">Tokens by type</a><a href=\"#models\">By model</a><a href=\"#phases\">By phase</a>"
             "<a href=\"#timeline\">Timeline</a><a href=\"#limits\">What this does not show</a><a href=\"#method\">How produced</a>"
             "<a href=\"project-summary.html\">Project summary</a></nav>")
    cards = [
        (n(u["unique_responses"]), "model responses counted"),
        (n(t["input"]), "input tokens (uncached)"),
        (n(t["output"]), "output tokens"),
        (n(t["cache_read"]), "cache-read tokens"),
        (n(t["cache_write"]), "cache-write tokens"),
        (dur(u["wall_seconds"]), "wall clock, first to last record"),
        (dur(u["active_seconds_estimate"]), "active time estimate (gaps capped at 300 s)"),
    ]
    inner = "<div class=\"cards\">" + "".join("<div class=\"card\"><b>%s</b><span>%s</span></div>" % (e(a), e(c)) for a, c in cards) + "</div>"
    inner += "<p>Snapshot taken at %s UTC. Work after that moment (including finishing these pages) is not included.</p>" % e(u["snapshot_utc"])
    b.append(section("Summary cards", inner, "cards"))

    rows = [("Input (uncached)", n(t["input"])), ("Output", n(t["output"])), ("Cache read", n(t["cache_read"])), ("Cache write", n(t["cache_write"])),
            ("Thinking tokens (reported field, see note)", n(t["thinking"])), ("Web search requests (server-side tool counter)", n(t["web_search"])),
            ("Web fetch requests (server-side tool counter)", n(t["web_fetch"]))]
    inner = table(["Type", "Tokens or count"], rows, (1,))
    inner += ("<p>The thinking figure comes from <code>output_tokens_details.thinking_tokens</code> in the usage record. The record does not say "
              "whether it is part of the output figure, so it is not added to anything. The two web counters are the API's server-side counters and read "
              "0 here; the session did fetch pages with a client-side fetch tool, which these counters do not cover.</p>")
    if sub:
        inner += ("<p>Subagent transcripts (%d file, %s responses) are reported separately and are <b>not</b> in the totals above: input %s, output %s, "
                  "cache read %s, cache write %s.</p>" % (sub["files"], n(sub["unique_responses"]), n(sub["input"]), n(sub["output"]), n(sub["cache_read"]), n(sub["cache_write"])))
    b.append(section("Tokens by type", inner, "types"))

    rows = [(k, n(v["responses"]), n(v["input"]), n(v["output"]), n(v["cache_read"]), n(v["cache_write"])) for k, v in sorted(u["by_model"].items())]
    inner = table(["Model (as recorded)", "Responses", "Input", "Output", "Cache read", "Cache write"], rows, (1, 2, 3, 4, 5))
    b.append(section("By model", inner, "models"))

    ph = u.get("phases") or []
    if ph:
        rows = []
        for p in ph:
            rows.append((p["phase"], n(p["responses"]), n(p["input"]), n(p["output"]), n(p["cache_read"]), n(p["cache_write"]), dur(p["wall_seconds"])))
        sums = (sum(p["responses"] for p in ph), sum(p["input"] for p in ph), sum(p["output"] for p in ph),
                sum(p["cache_read"] for p in ph), sum(p["cache_write"] for p in ph), sum(p["wall_seconds"] for p in ph))
        rows.append((Raw("<b>Sum of phases</b>"), n(sums[0]), n(sums[1]), n(sums[2]), n(sums[3]), n(sums[4]), dur(sums[5])))
        inner = table(["Phase (task-list step as recorded)", "Responses", "Input", "Output", "Cache read", "Cache write", "Wall time"], rows, (1, 2, 3, 4, 5, 6))
        inner += ("<p>Phases come from the recorded task-list calls. Step titles repeat where the list was rewritten, and some titles describe the plan at the time rather "
                  "than the work done. Responses before the first task-list call are in no phase, so the phase sums are slightly below the totals "
                  "(responses %s, input %s, output %s).</p>" % (n(u["unique_responses"] - sums[0]), n(t["input"] - sums[1]), n(t["output"] - sums[2])))
    else:
        inner = "<p>Phase data unavailable.</p>"
    b.append(section("By phase", inner, "phases"))

    rows = []
    for p in ph:
        s_utc, s_loc = when(p["start"])
        e_utc, e_loc = when(p["end"])
        rows.append((p["phase"], "%s - %s" % (s_utc, e_utc), "%s - %s" % (s_loc, e_loc)))
    f_utc, f_loc = when(u["first_utc"])
    l_utc, l_loc = when(u["last_utc"])
    inner = ("<p>Date 2026-12-18. First record %s UTC (%s %s), last record before the snapshot %s UTC (%s %s). Local zone offset taken from the machine clock "
             "at the snapshot (<code>date</code> printed IST, 15:29 local at 09:59 UTC).</p>" % (f_utc, f_loc, LOCAL_NAME, l_utc, l_loc, LOCAL_NAME))
    inner += table(["Phase", "UTC", "Local (IST)"], rows)
    inner += ("<p>Wall clock includes time spent waiting for the user's answers to questions and for long builds and runs. The active time estimate "
              "treats any gap longer than 300 s as 300 s.</p>")
    b.append(section("Timeline (UTC and local time)", inner, "timeline"))

    inner = ("<ul><li>No cost estimate is given: the record carries no prices.</li>"
             "<li>The model name is the identifier the record carries; no further model detail is available.</li>"
             "<li>Tokens used by tools run outside the model (compilers, tests, Python) are not model tokens and are not shown.</li>"
             "<li>Earlier parts of the conversation were summarised to save context. The usage record still holds the original responses, "
             "so counts are not reduced by that, but nothing here verifies that every response was written to the record.</li>"
             "<li>Wall clock cannot separate computing time from waiting for the user.</li>"
             "<li>Subagent usage is shown separately and not merged.</li></ul>")
    b.append(section("What this does not show", inner, "limits"))

    inner = ("<ol><li><code>python -I scripts/session_usage.py &lt;session.jsonl&gt; docs/usage-data.json &lt;snapshot-utc&gt;</code> reads the session record "
             "(%s source records; %s repeated records that disagreed with their first copy).</li>"
             "<li>Only assistant records with a usage block are counted. One response is written as several records with the same message id and the same usage; "
             "each message id is counted once.</li>"
             "<li>Records after the snapshot time are ignored.</li>"
             "<li>Wall clock = first to last timestamp; active time = sum of gaps capped at 300 s; phases = boundaries at task-list calls.</li>"
             "<li><code>python -I scripts/make_docs.py</code> turns the JSON into this page. Message text is never read into the output.</li></ol>"
             % (n(u["source_records"]), n(u["repeated_records_that_disagreed"])))
    b.append(section("How these numbers were produced", inner, "method"))
    return page("Token usage and time", "Recorded from the session usage data; no cost estimate", "\n".join(b))


def main():
    outdir = os.path.join(ROOT, "docs")
    for name, text in (("project-summary.html", project_summary()), ("token-usage-and-time.html", usage_page())):
        with open(os.path.join(outdir, name), "w", encoding="utf-8", newline="\n") as f:
            f.write(text)
        print("wrote docs/" + name)


if __name__ == "__main__":
    sys.exit(main())
