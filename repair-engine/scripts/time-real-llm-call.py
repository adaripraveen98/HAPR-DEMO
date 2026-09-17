#!/usr/bin/env python3
"""Time one real APR-sized Ollama generate (mirrors HttpFixClient)."""
from __future__ import annotations

import argparse
import json
import time
import urllib.request
from pathlib import Path


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", default="hapr-repair-model")
    ap.add_argument("--source", required=True, type=Path)
    ap.add_argument("--ollama", default="http://127.0.0.1:11434")
    ap.add_argument("--num-predict", type=int, default=2048)
    args = ap.parse_args()

    code = args.source.read_text(encoding="utf-8")
    if len(code) > 12000:
        code = code[:12000]

    prompt = (
        "You are an APR tool. Fix the following code.\n\n"
        "Language: java\n\nCode:\n"
        + code
        + "\n\n"
        "Error:\nFailing tests: (timing probe)\n\n"
        "Intent:\nProduce a minimal correct fix for this Java source file.\n"
        "Return ONLY a JSON object with keys: summary, rootCause, fixedCode, changes, confidence.\n"
        "fixedCode must be the complete corrected Java source file."
    )
    body = {
        "model": args.model,
        "prompt": prompt,
        "stream": False,
        "keep_alive": "24h",
        "options": {"temperature": 0.1, "num_predict": args.num_predict},
    }
    data = json.dumps(body).encode("utf-8")
    print(
        f"model={args.model} codeChars={len(code)} promptChars={len(prompt)} "
        f"num_predict={args.num_predict}"
    )
    req = urllib.request.Request(
        args.ollama.rstrip("/") + "/api/generate",
        data=data,
        headers={"Content-Type": "application/json"},
    )
    t0 = time.perf_counter()
    with urllib.request.urlopen(req, timeout=1800) as resp:
        raw = resp.read()
    wall = time.perf_counter() - t0
    j = json.loads(raw)
    print(f"wallSec={wall:.3f}")
    print(f"eval_count={j.get('eval_count')} prompt_eval_count={j.get('prompt_eval_count')}")
    print(f"ollama_totalSec={(j.get('total_duration') or 0) / 1e9:.3f}")
    print(f"ollama_evalSec={(j.get('eval_duration') or 0) / 1e9:.3f}")
    print(f"ollama_promptEvalSec={(j.get('prompt_eval_duration') or 0) / 1e9:.3f}")
    print(f"loadSec={(j.get('load_duration') or 0) / 1e9:.3f}")
    print(f"responseChars={len(j.get('response') or '')}")
    print(f"done_reason={j.get('done_reason')}")


if __name__ == "__main__":
    main()
