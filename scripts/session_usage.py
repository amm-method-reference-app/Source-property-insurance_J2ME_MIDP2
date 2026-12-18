"""Summarise token usage and timing from a Claude Code session record (JSONL) into a JSON file.

Usage: python -I scripts/session_usage.py <session.jsonl> <out.json> [snapshot-utc-iso]

Subagent transcripts found in <session dir>/subagents/*.jsonl (the folder named like the session file without
".jsonl") are summed separately and reported under "subagents"; they are not added to the main totals.

Method (no message text is read into the output):
  * Only records of type "assistant" that carry message.usage are counted.
  * One API response is written as several records (one per content block) that repeat the same
    message.id and the same usage block; each message.id is counted once (first record), and the script
    reports how many repeated records disagreed with the first.
  * Events after the snapshot time are excluded.
  * Wall clock = first to last recorded timestamp of any record that has one.
  * Active time (estimate) = sum of gaps between consecutive timestamps, each capped at 300 s.
  * Phases come from the recorded calls of the task-list tool (mcp__ccd_turn__update_plan): the tool_use
    blocks are read for the step statuses, and a phase boundary is the timestamp of the call that moved
    to a new in-progress step. If the record lacks them, phases are reported as unavailable.
"""
import glob
import json
import os
import sys
from datetime import datetime, timezone

src, out = sys.argv[1], sys.argv[2]
snap = sys.argv[3] if len(sys.argv) > 3 else None


def ts(s):
    return datetime.fromisoformat(s.replace("Z", "+00:00"))


snap_dt = ts(snap) if snap else None
msgs = {}
disagree = 0
stamps = []
by_model = {}
plan_calls = []
n_records = 0
for line in open(src, encoding="utf-8"):
    try:
        o = json.loads(line)
    except ValueError:
        continue
    n_records += 1
    t = o.get("timestamp")
    if t:
        d = ts(t)
        if snap_dt and d > snap_dt:
            continue
        stamps.append(d)
    if o.get("type") != "assistant":
        continue
    m = o.get("message") or {}
    for blk in m.get("content") or []:
        if isinstance(blk, dict) and blk.get("type") == "tool_use" and blk.get("name") == "mcp__ccd_turn__update_plan" and t:
            inp = blk.get("input") or {}
            plan_calls.append((d, inp))
    u = m.get("usage")
    mid = m.get("id")
    if not u or not mid:
        continue
    key = (u.get("input_tokens"), u.get("output_tokens"), u.get("cache_read_input_tokens"), u.get("cache_creation_input_tokens"))
    if mid in msgs:
        if msgs[mid]["key"] != key:
            disagree += 1
        continue
    msgs[mid] = {"key": key, "model": m.get("model", "unknown"), "u": u, "t": d}

tot = {"input": 0, "output": 0, "cache_read": 0, "cache_write": 0, "thinking": 0, "web_search": 0, "web_fetch": 0}
for v in msgs.values():
    u = v["u"]
    row = by_model.setdefault(v["model"], {"responses": 0, "input": 0, "output": 0, "cache_read": 0, "cache_write": 0})
    row["responses"] += 1
    for k, f in (("input", "input_tokens"), ("output", "output_tokens"), ("cache_read", "cache_read_input_tokens"), ("cache_write", "cache_creation_input_tokens")):
        val = u.get(f) or 0
        row[k] += val
        tot[k] += val
    tot["thinking"] += (u.get("output_tokens_details") or {}).get("thinking_tokens") or 0
    st = u.get("server_tool_use") or {}
    tot["web_search"] += st.get("web_search_requests") or 0
    tot["web_fetch"] += st.get("web_fetch_requests") or 0

stamps.sort()
active = 0.0
for a, b in zip(stamps, stamps[1:]):
    active += min((b - a).total_seconds(), 300.0)

# Phases: boundary = a call that carries a plan with a step "in_progress" different from the previous one.
phases = []
cur = None
steps = []
for d, inp in sorted(plan_calls, key=lambda x: x[0]):
    if "items" in inp:
        steps = [i.get("content") for i in inp["items"]]
        ip = [i.get("content") for i in inp["items"] if i.get("status") == "in_progress"]
        name = ip[0] if ip else None
    elif inp.get("advance"):
        name = None
        if cur in steps and steps.index(cur) + 1 < len(steps):
            name = steps[steps.index(cur) + 1]
    elif "start" in inp:
        idx = int(inp["start"]) - 1
        name = steps[idx] if 0 <= idx < len(steps) else None
    else:
        continue
    if name and name != cur:
        phases.append((d, name))
        cur = name

phase_rows = []
for i, (d, name) in enumerate(phases):
    end = phases[i + 1][0] if i + 1 < len(phases) else stamps[-1]
    inside = [v for v in msgs.values() if d <= v["t"] < end]
    phase_rows.append({
        "phase": name, "start": d.isoformat(), "end": end.isoformat(),
        "wall_seconds": (end - d).total_seconds(), "responses": len(inside),
        "output": sum((v["u"].get("output_tokens") or 0) for v in inside),
        "input": sum((v["u"].get("input_tokens") or 0) for v in inside),
        "cache_read": sum((v["u"].get("cache_read_input_tokens") or 0) for v in inside),
        "cache_write": sum((v["u"].get("cache_creation_input_tokens") or 0) for v in inside),
    })

sub = {"files": 0, "unique_responses": 0, "input": 0, "output": 0, "cache_read": 0, "cache_write": 0, "models": {}}
for f in sorted(glob.glob(os.path.join(os.path.splitext(src)[0], "subagents", "*.jsonl"))):
    sub["files"] += 1
    seen_ids = set()
    for line in open(f, encoding="utf-8"):
        try:
            o = json.loads(line)
        except ValueError:
            continue
        m = o.get("message")
        if o.get("type") != "assistant" or not isinstance(m, dict) or not m.get("usage") or not m.get("id"):
            continue
        t = o.get("timestamp")
        if snap_dt and t and ts(t) > snap_dt:
            continue
        if m["id"] in seen_ids:
            continue
        seen_ids.add(m["id"])
        u = m["usage"]
        sub["unique_responses"] += 1
        sub["input"] += u.get("input_tokens") or 0
        sub["output"] += u.get("output_tokens") or 0
        sub["cache_read"] += u.get("cache_read_input_tokens") or 0
        sub["cache_write"] += u.get("cache_creation_input_tokens") or 0
        sub["models"][m.get("model", "unknown")] = sub["models"].get(m.get("model", "unknown"), 0) + 1

result = {
    "subagents": sub,
    "source_records": n_records, "snapshot_utc": snap, "unique_responses": len(msgs),
    "repeated_records_that_disagreed": disagree, "totals": tot, "by_model": by_model,
    "first_utc": stamps[0].isoformat() if stamps else None, "last_utc": stamps[-1].isoformat() if stamps else None,
    "wall_seconds": (stamps[-1] - stamps[0]).total_seconds() if stamps else None,
    "active_seconds_estimate": active, "phases": phase_rows,
}
json.dump(result, open(out, "w", encoding="utf-8"), indent=1)
print(json.dumps({k: v for k, v in result.items() if k not in ("phases", "by_model")}, indent=1))
print("phases:", len(phase_rows), "models:", list(by_model))
