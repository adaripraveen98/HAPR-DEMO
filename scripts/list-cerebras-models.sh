#!/usr/bin/env bash
# List Cerebras models available to your API key (run from repo root with .env loaded).
set -euo pipefail
if [[ -f .env ]]; then set -a; source .env; set +a; fi
if [[ -z "${CEREBRAS_API_KEY:-}" ]]; then
  echo "Set CEREBRAS_API_KEY in .env first" >&2
  exit 1
fi
curl -sS "https://api.cerebras.ai/v1/models" \
  -H "Authorization: Bearer ${CEREBRAS_API_KEY}" \
  | python3 - <<'PY'
import json, sys
data = json.load(sys.stdin)
for m in data.get("data", []):
    print(m.get("id", m))
PY
