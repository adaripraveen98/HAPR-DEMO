#!/usr/bin/env bash
# Legacy OpenAI Tier-1 check (ACTIVE_LLM_PROVIDER=openai).
# Default demo provider is Cerebras — see scripts/verify-cerebras-tier1.sh
# Usage:
#   export OPENAI_API_KEY=sk-...
#   ./scripts/verify-openai-tier1.sh
set -euo pipefail
API="${API:-http://127.0.0.1:8080}"
echo "[check] GET $API/health"
curl -sS "$API/health" | tee /tmp/hapr-health.json
echo
python3 - <<'PY'
import json
h=json.load(open("/tmp/hapr-health.json"))
assert h.get("active_llm_provider")=="openai", h
assert h.get("openai_key_configured") is True, "OPENAI_API_KEY not visible to API container"
print("[ok] health says provider=openai and key configured")
PY

echo "[check] POST $API/api/v1/fix (budget job)"
curl -sS -X POST "$API/api/v1/fix" \
  -H 'content-type: application/json' \
  -H 'X-Hapr-Job-Id: verify-openai-tier1' \
  -H 'X-Hapr-Max-Cost-Usd: 2.5' \
  -d '{"code":"public int abs(int x){ return x < 0 ? x : x; }\n","language":"java","errorMessage":"test fails for negatives","intent":"Return -x when x is negative"}' \
  | tee /tmp/hapr-fix.json
echo
python3 - <<'PY'
import json
r=json.load(open("/tmp/hapr-fix.json"))
assert r.get("provider")=="openai", r
assert "gpt" in (r.get("model") or ""), r
assert r.get("cost_usd", 0) >= 0
assert "heuristic" not in (r.get("provider") or "")
print("[ok] fix response from OpenAI model=", r.get("model"), "cost_usd=", r.get("cost_usd"))
print("[ok] summary:", (r.get("summary") or "")[:120])
PY
