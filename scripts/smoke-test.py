"""HTTP smoke test against a running local demo server (reads data/demo-credentials.txt, never prints passwords).
Usage: python -I scripts/smoke-test.py [base-url]   Exit code 0 when every check passes."""
import os
import sys
import urllib.request
import urllib.error

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BASE = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8085"
results = []


def esc(v):
    return v.replace("\\", "\\\\").replace("\t", "\\t").replace("\r", "\\r").replace("\n", "\\n")


def parse(body):
    out = {"S": "", "C": "", "F": {}, "R": {}}
    for line in body.split("\n"):
        p = line.split("\t")
        if p[0] == "S":
            out["S"] = p[1]
        elif p[0] == "C":
            out["C"] = p[1]
        elif p[0] == "F":
            out["F"][p[1]] = p[2] if len(p) > 2 else ""
        elif p[0] == "R":
            out["R"].setdefault(p[1], []).append(p[2:])
    return out


def call(op, token=None, **params):
    lines = ["OP\t" + op]
    if token:
        lines.append("TOKEN\t" + token)
    for k, v in params.items():
        lines.append("P\t%s\t%s" % (k, esc(str(v))))
    req = urllib.request.Request(BASE + "/pi", data=("\n".join(lines) + "\n").encode("utf-8"), method="POST")
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            return r.status, parse(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        return e.code, parse(e.read().decode("utf-8"))


def check(name, cond):
    results.append((name, bool(cond)))
    print(("PASS " if cond else "FAIL ") + name)


creds = {}
with open(os.path.join(ROOT, "data", "demo-credentials.txt"), encoding="utf-8") as f:
    for line in f:
        if line.startswith("#") or not line.strip():
            continue
        parts = line.rstrip("\n").split("\t")
        if len(parts) >= 3:
            creds[parts[0]] = parts[2]

with urllib.request.urlopen(BASE + "/health", timeout=5) as r:
    check("GET /health returns OK", r.read().decode().strip() == "OK")

st, r = call("customer.search", query="a")
check("unauthenticated request is refused (NOT_LOGGED_IN)", r["C"] == "NOT_LOGGED_IN")
st, r = call("auth.login", username="agent1", password="wrong-password-1")
check("wrong password is refused (LOGIN_FAILED)", r["S"] == "ERR" and r["C"] == "LOGIN_FAILED")

st, r = call("auth.login", username="agent1", password=creds["agent1"])
check("agent1 logs in", r["S"] == "OK")
tok = r["F"].get("token")
check("login returns role AGENT", r["F"].get("role") == "AGENT")
st, r = call("customer.search", tok, query="a")
check("customer search returns rows", r["S"] == "OK" and len(r["R"].get("customers", [])) > 0)
st, r = call("user.list", tok)
check("AGENT is denied user.list (DENIED)", r["C"] == "DENIED")
st, r = call("report.run", tok, report="POLICIES", **{"from": "2025-01-01", "to": "2027-12-31"})
check("agent runs a policy report", r["S"] == "OK" and int(r["F"].get("count", "0")) > 0)
st, r = call("auth.logout", tok)
check("logout succeeds", r["S"] == "OK")
st, r = call("customer.search", tok, query="a")
check("token is invalid after logout", r["S"] == "ERR")

st, r = call("auth.login", username="adj1", password=creds["adj1"])
tok = r["F"].get("token")
st, r = call("claim.search", tok)
check("adjuster searches claims", r["S"] == "OK")
st, r = call("job.run", tok, job="RENEWAL")
check("adjuster is denied job.run (DENIED)", r["C"] == "DENIED")
call("auth.logout", tok)

st, r = call("auth.login", username="admin1", password=creds["admin1"])
tok = r["F"].get("token")
check("admin logs in", r["S"] == "OK")
st, r = call("job.run", tok, job="CLAIMS_AGING")
check("admin runs a job on demand", r["S"] == "OK")
st, r = call("job.history", tok)
check("job history has rows", len(r["R"].get("runs", [])) > 0)
st, r = call("audit.search", tok)
check("audit search returns rows", len(r["R"].get("audit", [])) > 0)
call("auth.logout", tok)

req = urllib.request.Request(BASE + "/pi", method="GET")
try:
    urllib.request.urlopen(req, timeout=5)
    check("GET /pi is refused", False)
except urllib.error.HTTPError as e:
    check("GET /pi is refused (405)", e.code == 405)

failed = [n for n, ok in results if not ok]
print("%d checks, %d passed, %d failed" % (len(results), len(results) - len(failed), len(failed)))
sys.exit(1 if failed else 0)
