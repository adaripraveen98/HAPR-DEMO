#!/usr/bin/env bash
# Bootstrap Ollama + HAPR models on a cloud GPU inference host (L40S/A10G).
# Prefer SSH tunnel from the laptop (scripts/start-cloud-ollama-tunnel.ps1)
# instead of opening TCP/11434 to the public internet.
set -euo pipefail

LAPTOP_CIDR="${LAPTOP_CIDR:-49.204.163.139/32}"

echo "========== $(date -u) INSTALL OLLAMA =========="
if ! command -v ollama >/dev/null 2>&1; then
  curl -fsSL https://ollama.com/install.sh | sh
else
  echo "ollama already installed: $(ollama --version 2>/dev/null || true)"
fi

echo "========== ENV OVERRIDE (listen + keep-alive + NVMe models) =========="
sudo mkdir -p /opt/dlami/nvme/ollama /opt/dlami/nvme/hapr-ollama
sudo chown -R ollama:ollama /opt/dlami/nvme/ollama
sudo chown -R ubuntu:ubuntu /opt/dlami/nvme/hapr-ollama
sudo mkdir -p /etc/systemd/system/ollama.service.d
sudo tee /etc/systemd/system/ollama.service.d/override.conf >/dev/null <<'EOF'
[Service]
Environment="OLLAMA_HOST=0.0.0.0:11434"
Environment="OLLAMA_KEEP_ALIVE=24h"
Environment="OLLAMA_MODELS=/opt/dlami/nvme/ollama"
EOF
sudo systemctl daemon-reload
sudo systemctl enable ollama
sudo systemctl restart ollama
sleep 2
curl -sf http://127.0.0.1:11434/api/tags >/dev/null
echo "ollama api ok"

echo "========== OPEN SG tcp/11434 TO ${LAPTOP_CIDR} (best-effort) =========="
set +e
TOKEN=$(curl -sX PUT "http://169.254.169.254/latest/api/token" -H "X-aws-ec2-metadata-token-ttl-seconds: 21600")
IID=$(curl -sH "X-aws-ec2-metadata-token: $TOKEN" http://169.254.169.254/latest/meta-data/instance-id)
REGION=$(curl -sH "X-aws-ec2-metadata-token: $TOKEN" http://169.254.169.254/latest/meta-data/placement/region)
SG=$(aws ec2 describe-instances --region "$REGION" --instance-ids "$IID" \
  --query 'Reservations[0].Instances[0].SecurityGroups[0].GroupId' --output text 2>/dev/null)
echo "instance=$IID region=$REGION sg=$SG"
if [[ -n "$SG" && "$SG" != "None" ]]; then
  aws ec2 authorize-security-group-ingress --region "$REGION" --group-id "$SG" \
    --ip-permissions "IpProtocol=tcp,FromPort=11434,ToPort=11434,IpRanges=[{CidrIp=${LAPTOP_CIDR},Description=HAPR-laptop-ollama}]"
else
  echo "WARN: instance role cannot manage security groups."
  echo "Use SSH tunnel, or open TCP 11434 from ${LAPTOP_CIDR} in the AWS console."
fi
set -e

echo "========== FETCH GGUF FROM S3 (NVMe) =========="
cd /opt/dlami/nvme/hapr-ollama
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
ls -lh hapr-model-q4.gguf Modelfile

echo "========== OLLAMA CREATE + PULL =========="
ollama create hapr-repair-model -f Modelfile
ollama pull qwen2.5-coder:7b

echo "========== WARM =========="
curl -sf http://127.0.0.1:11434/api/generate -H 'Content-Type: application/json' \
  -d '{"model":"hapr-repair-model","prompt":"ping","stream":false,"keep_alive":"24h","options":{"num_predict":4}}' \
  >/tmp/warm-hapr.json
nvidia-smi --query-gpu=name,memory.used,memory.total --format=csv
curl -s http://127.0.0.1:11434/api/ps
echo
ollama list
echo "DONE_SETUP"
