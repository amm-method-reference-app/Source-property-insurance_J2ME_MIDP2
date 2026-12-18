"""Reproducible line counter for this project.

Usage:  python -I scripts/loc.py [--json out.json]

Counts, per group, physical lines and "code lines" = non-blank lines that are not comment-only.
 * Java: comment-only means lines inside /* ... */ blocks (including Javadoc) or starting with //.
   A line holding code plus a trailing comment counts as code. String literals containing comment
   markers are handled by a small scanner, not by regular expressions.
 * SQL: lines starting with -- are comments.
 * Properties: lines starting with # or ! are comments.
 * Batch scripts: lines starting with rem or :: are comments.  Python: lines starting with #.
 * XML (build.xml): <!-- ... --> blocks are comments.
Groups: server+common app code, client app code, tests (server, client), SQL, config, scripts, docs (md/html).
Generated, binary, third-party and build output (build/, data/, logs/, backups/) are excluded.
"""
import json
import os
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
SKIP_DIRS = {"build", "data", "logs", "backups", ".git", "_previous-scaffold"}


def java_code_lines(text):
    in_block = False
    code = 0
    for raw in text.split("\n"):
        i, n = 0, len(raw)
        has_code = False
        in_str = None
        while i < n:
            ch = raw[i]
            if in_block:
                if raw.startswith("*/", i):
                    in_block = False
                    i += 2
                    continue
                i += 1
                continue
            if in_str:
                has_code = True
                if ch == "\\":
                    i += 2
                    continue
                if ch == in_str:
                    in_str = None
                i += 1
                continue
            if raw.startswith("//", i):
                break
            if raw.startswith("/*", i):
                in_block = True
                i += 2
                continue
            if ch in "\"'":
                in_str = ch
                has_code = True
            elif not ch.isspace():
                has_code = True
            i += 1
        if has_code:
            code += 1
    return code


def line_comment_code_lines(text, prefixes):
    code = 0
    for raw in text.split("\n"):
        s = raw.strip()
        if s and not s.lower().startswith(prefixes):
            code += 1
    return code


def xml_code_lines(text):
    in_c = False
    code = 0
    for raw in text.split("\n"):
        s = raw.strip()
        if in_c:
            if "-->" in s:
                in_c = False
                s = s.split("-->", 1)[1].strip()
            else:
                continue
        while s.startswith("<!--"):
            if "-->" in s:
                s = s.split("-->", 1)[1].strip()
            else:
                in_c = True
                s = ""
                break
        if s:
            code += 1
    return code


def count_file(path):
    with open(path, "r", encoding="utf-8", errors="replace") as f:
        text = f.read()
    physical = len(text.split("\n")) - (1 if text.endswith("\n") else 0)
    nonblank = sum(1 for l in text.split("\n") if l.strip())
    ext = os.path.splitext(path)[1].lower()
    if ext == ".java":
        code = java_code_lines(text)
    elif ext == ".sql":
        code = line_comment_code_lines(text, ("--",))
    elif ext in (".properties", ".mf", ".jad", ".example"):
        code = line_comment_code_lines(text, ("#", "!"))
    elif ext == ".bat":
        code = line_comment_code_lines(text, ("rem ", "rem\t", "::"))
    elif ext == ".py":
        code = line_comment_code_lines(text, ("#",))
    elif ext in (".xml",):
        code = xml_code_lines(text)
    else:
        code = nonblank
    return physical, nonblank, code


def group_of(rel):
    p = rel.replace("\\", "/")
    if p.startswith("src/server/") or p.startswith("src/common/"):
        return "Application - server and shared wire (Java)" if p.endswith(".java") else None
    if p.startswith("src/client/"):
        return "Application - MIDlet client (Java)" if p.endswith(".java") else "Config - client descriptors"
    if p.startswith("test/server/"):
        return "Tests - server and wire (Java)" if p.endswith(".java") else None
    if p.startswith("test/client/"):
        return "Tests - client (Java)" if p.endswith(".java") else None
    if p.startswith("database/") and p.endswith(".sql"):
        return "SQL - schema"
    if p.startswith("config/") or p == "build.xml" or p == ".gitignore":
        return "Config - properties and Ant build"
    if p.startswith("scripts/"):
        return "Scripts (bat and py)"
    if (p.startswith("docs/") or p == "README.md") and p.endswith((".md", ".html")):
        return "Docs (md and html) - not source"
    return None


def main():
    groups = {}
    files = []
    for dirpath, dirnames, filenames in os.walk(ROOT):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
        for name in filenames:
            full = os.path.join(dirpath, name)
            rel = os.path.relpath(full, ROOT)
            g = group_of(rel)
            if g is None:
                continue
            ph, nb, code = count_file(full)
            gg = groups.setdefault(g, {"files": 0, "physical": 0, "nonblank": 0, "code": 0})
            gg["files"] += 1
            gg["physical"] += ph
            gg["nonblank"] += nb
            gg["code"] += code
            files.append({"file": rel.replace("\\", "/"), "group": g, "physical": ph, "nonblank": nb, "code": code})
    app = sum(v["code"] for k, v in groups.items() if k.startswith("Application"))
    tests = sum(v["code"] for k, v in groups.items() if k.startswith("Tests"))
    print("%-48s %6s %9s %9s %7s" % ("Group", "files", "physical", "nonblank", "code"))
    for k in sorted(groups):
        v = groups[k]
        print("%-48s %6d %9d %9d %7d" % (k, v["files"], v["physical"], v["nonblank"], v["code"]))
    print("-" * 84)
    print("Java application code lines (non-blank, non-comment-only): %d" % app)
    print("Java test code lines (non-blank, non-comment-only):        %d" % tests)
    print("Application + tests (the size target counts these):        %d" % (app + tests))
    if "--json" in sys.argv:
        out = sys.argv[sys.argv.index("--json") + 1]
        with open(out, "w", encoding="utf-8") as f:
            json.dump({"groups": groups, "files": files, "app": app, "tests": tests, "total": app + tests}, f, indent=1)


if __name__ == "__main__":
    main()
