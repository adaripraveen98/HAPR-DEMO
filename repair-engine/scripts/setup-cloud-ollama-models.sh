#!/usr/bin/env bash
# Resume after Ollama install: fetch GGUF, create models, warm.
set -euo pipefail
echo "========== $(date -u) FETCH GGUF FROM S3 =========="
mkdir -p "$HOME/hapr-ollama"
cd "$HOME/hapr-ollama"
if [[ ! -f hapr-model-q4.gguf ]]; then
  aws s3 cp s3://your-hapr-finetune-bucket/output/hapr-model-q4.gguf ./hapr-model-q4.gguf
fi
aws s3 cp s3://your-hapr-finetune-bucket/output/Modelfile ./Modelfile.raw
sed -i 's/\r$//' Modelfile.raw
{
  echo 'FROM ./hapr-model-q4.gguf'
  echo
  awk '!/^FROM /' Modelfile.raw
} > Modelfile
head -12 Modelfile
ls -lh hapr-model-q4.gguf Modelfile

echo "========== OLLAMA CREATE hapr-repair-model =========="
ollama create hapr-repair-model -f Modelfile

echo "========== PULL qwen2.5-coder:7b =========="
ollama pull qwen2.5-coder:7b

echo "========== WARM + /api/ps =========="
curl -sf http://127.0.0.1:11434/api/generate -H 'Content-Type: application/json' \
  -d '{"model":"hapr-repair-model","prompt":"ping","stream":false,"keep_alive":"24h","options":{"num_predict":4}}' \
  >/tmp/warm-hapr.json
nvidia-smi --query-gpu=name,memory.used,memory.total --format=csv
curl -s http://127.0.0.1:11434/api/ps
echo
ollama list
# Confirm listen address
ss -lntp | grep 11434 || true
echo "DONE_MODELS"
