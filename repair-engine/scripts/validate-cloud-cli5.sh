#!/usr/bin/env bash
# Co-located Cli-5 validation: success tags with live Ollama, then failure tags via dead port.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR="${ROOT}/hapr-defects4j/target/hapr-defects4j-0.1.0-SNAPSHOT.jar"
WORK="${ROOT}/d4j-validate-cli5"
OLLAMA_OK="${OLLAMA:-http://127.0.0.1:11434}"
OLLAMA_DEAD="http://127.0.0.1:9"
MODEL="${MODEL:-qwen2.5-coder:7b}"

die() { echo "FAIL: $*" >&2; exit 1; }

[[ -f "$JAR" ]] || die "missing jar: $JAR"
docker image inspect hapr-defects4j:latest >/dev/null 2>&1 || die "missing image hapr-defects4j:latest"
curl -sS -m 5 "${OLLAMA_OK%/}/api/tags" >/dev/null || die "ollama not reachable at $OLLAMA_OK"

rm -rf "$WORK"
mkdir -p "$WORK"

echo "=== A) Cli-5 live Ollama → expect llm_success ==="
# Exit code may be non-zero if no repair is found; we only assert LLM outcome tags.
java -jar "$JAR" \
  --project Cli --bug 5 \
  --workdir "$WORK/success" \
  --d4j-mode DOCKER \
  --population 4 --generations 1 \
  --llm-probability 1.0 \
  --model "$MODEL" \
  --ollama "$OLLAMA_OK" \
  --localization gzoltar \
  --results-json "$WORK/success-results.json" \
  --seed 7 || true

python3 - "$WORK/success-results.json" <<'PY'
import json, sys
path = sys.argv[1]
d = json.load(open(path, encoding="utf-8"))
runs = d.get("runs") or []
assert runs, f"no runs in {path}"
stats = runs[0].get("llm_stats") or {}
print("success_run llm_stats=", stats)
succ = int(stats.get("llm_successes") or 0)
fail = int(stats.get("llm_failed_exception") or 0)
if succ < 1:
    raise SystemExit(f"expected llm_successes>=1, got {stats}")
if fail != 0:
    raise SystemExit(f"expected llm_failed_exception=0 on live path, got {stats}")
print("PASS A: live Ollama tagged llm_success")
PY

echo "=== B) Cli-5 dead Ollama port → expect llm_failed_exception ==="
java -jar "$JAR" \
  --project Cli --bug 5 \
  --workdir "$WORK/fail" \
  --d4j-mode DOCKER \
  --population 4 --generations 1 \
  --llm-probability 1.0 \
  --model "$MODEL" \
  --ollama "$OLLAMA_DEAD" \
  --localization gzoltar \
  --results-json "$WORK/fail-results.json" \
  --seed 7 || true

python3 - "$WORK/fail-results.json" <<'PY'
import json, sys
path = sys.argv[1]
d = json.load(open(path, encoding="utf-8"))
runs = d.get("runs") or []
assert runs, f"no runs in {path}"
stats = runs[0].get("llm_stats") or {}
print("fail_run llm_stats=", stats)
fail = int(stats.get("llm_failed_exception") or 0)
succ = int(stats.get("llm_successes") or 0)
if fail < 1:
    raise SystemExit(f"expected llm_failed_exception>=1, got {stats}")
if succ != 0:
    raise SystemExit(f"expected llm_successes=0 on dead port, got {stats}")
print("PASS B: dead Ollama tagged llm_failed_exception")
PY

echo "=== ALL VALIDATION PASSED ==="
