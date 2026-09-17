#!/usr/bin/env bash
# Quick Tier-1 provenance check: confirms /api/v1/fix returns Cerebras (not heuristic/ollama).
# Usage:
#   export CEREBRAS_API_KEY=...
#   ./scripts/verify-cerebras-tier1.sh
set -euo pipefail
API="${API:-http://127.0.0.1:8080}"
echo "[check] GET $API/health"
curl -sS "$API/health" | tee /tmp/hapr-health.json
echo
python3 - <<'PY'
import json
h=json.load(open("/tmp/hapr-health.json"))
assert h.get("active_llm_provider")=="cerebras", h
assert h.get("cerebras_key_configured") is True, "CEREBRAS_API_KEY not visible to API container"
print("[ok] health says provider=cerebras and key configured")
PY

echo "[check] POST $API/api/v1/fix (budget job)"
curl -sS -X POST "$API/api/v1/fix" \
  -H 'content-type: application/json' \
  -H 'X-Hapr-Job-Id: verify-cerebras-tier1' \
  -H 'X-Hapr-Max-Cost-Usd: 2.5' \
  -d '{"code":"public int abs(int x){ return x < 0 ? x : x; }\n","language":"java","errorMessage":"test fails for negatives","intent":"Return -x when x is negative"}' \
  | tee /tmp/hapr-fix.json
echo
python3 - <<'PY'
import json
r=json.load(open("/tmp/hapr-fix.json"))
assert r.get("provider")=="cerebras", r
assert r.get("model"), r
assert r.get("cost_usd", 0) >= 0
assert "heuristic" not in (r.get("provider") or "")
warnings = r.get("warnings") or []
assert any("llm_provider=cerebras" in w for w in warnings), warnings
fixed = r.get("fixedCode") or ""
assert fixed and "error" not in fixed.lower()[:80], "fixedCode looks like an error stub"
print("[ok] fix response from Cerebras model=", r.get("model"), "cost_usd=", r.get("cost_usd"))
print("[ok] summary:", (r.get("summary") or "")[:120])
print("[ok] fixedCode snippet:", fixed[:120].replace("\n", " "))
PY
