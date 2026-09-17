#!/usr/bin/env python3
"""Compute gold-method hit rates from a targeting-fix suite results JSON / overnight log.

Usage:
  python3 scripts/compute-gold-hits.py path/to/targeting-fix-results.json
  python3 scripts/compute-gold-hits.py --log path/to/overnight.log
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from collections import Counter

GOLD = {
    "Chart-1": (
        "org.jfree.chart.renderer.category.AbstractCategoryItemRenderer#getLegendItems",
        "getLegendItems",
    ),
    "Lang-1": ("org.apache.commons.lang3.math.NumberUtils#createNumber", "createNumber"),
    "Cli-25": ("org.apache.commons.cli.HelpFormatter#renderWrappedText", "renderWrappedText"),
}


def hit_rate_from_attempts(bug: str, attempts: list[dict]) -> tuple[int, int]:
    prefix, simple = GOLD[bug]
    hits = 0
    total = 0
    for a in attempts:
        outcome = (a.get("outcome") or "").lower()
        if outcome == "schedule_skip":
            continue
        loc = a.get("file") or ""
        if not loc:
            continue
        total += 1
        if loc.startswith(prefix) or f"#{simple}(" in loc or loc.endswith(f"#{simple}"):
            hits += 1
    return hits, total


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("results", nargs="?", help="results JSON from Defects4JCli")
    ap.add_argument("--log", help="overnight.log with [hapr-llm-trace] proposal lines")
    args = ap.parse_args()

    if args.results:
        data = json.load(open(args.results, encoding="utf-8"))
        rows = data.get("results") or data.get("runs") or data
        if isinstance(rows, dict):
            rows = rows.get("results", [])
        for row in rows:
            bug = f"{row.get('project')}-{row.get('bug')}"
            if bug not in GOLD:
                # try bug_id style
                bug = row.get("bug_id") or row.get("id") or bug
            attempts = row.get("llm_attempts") or []
            if bug not in GOLD:
                print(f"skip unknown {bug}")
                continue
            hits, total = hit_rate_from_attempts(bug, attempts)
            pct = 0.0 if total == 0 else 100.0 * hits / total
            print(f"{bug}: {hits}/{total} ({pct:.1f}%) gold={GOLD[bug][0]}")
        return 0

    if args.log:
        text = open(args.log, encoding="utf-8", errors="replace").read().splitlines()
        # crude windows: find "Checking out Chart-1" style markers if present
        print("Pass results JSON for accurate per-bug rates; log mode counts target_pick lines:")
        c = Counter()
        for line in text:
            m = re.search(r"target_pick rank=(\d+) (\S+)#(\S+)", line)
            if m:
                c[(m.group(2), m.group(3).split("(")[0], m.group(1))] += 1
        for k, v in c.most_common(20):
            print(f"  rank={k[2]} {k[0]}#{k[1]}: {v}")
        return 0

    print("need results JSON or --log", file=sys.stderr)
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
