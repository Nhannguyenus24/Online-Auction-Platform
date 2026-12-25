#!/usr/bin/env python3
"""Append a table of surefire results to the job summary.

Usage: test-summary.py <title> <glob of TEST-*.xml files>
"""
import glob
import os
import sys
import xml.etree.ElementTree as ET

FIELDS = ("tests", "failures", "errors", "skipped")

title, pattern = sys.argv[1:]
rows = []
for path in sorted(glob.glob(pattern)):
    suite = ET.parse(path).getroot()
    rows.append((suite.get("name", os.path.basename(path)), [int(suite.get(f, 0)) for f in FIELDS]))

lines = [f"### {title}", ""]
if rows:
    totals = [sum(column) for column in zip(*(counts for _, counts in rows))]
    lines += ["| Test class | Tests | Failures | Errors | Skipped |", "| --- | ---: | ---: | ---: | ---: |"]
    lines += [f"| {name} | " + " | ".join(map(str, counts)) + " |" for name, counts in rows]
    lines.append("| **Total** | " + " | ".join(f"**{t}**" for t in totals) + " |")
else:
    lines.append("No test reports produced.")

with open(os.environ.get("GITHUB_STEP_SUMMARY", "/dev/stdout"), "a") as out:
    out.write("\n".join(lines) + "\n\n")
