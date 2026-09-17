#!/usr/bin/env bash
# Run a Defects4J suite with classical GA (or --compare-models).
#
# Usage:
#   ./scripts/run-d4j-suite.sh [workdir]
#   ./scripts/run-d4j-suite.sh --suite medium --population 40 --generations 10 \
#       --llm-probability -1 --compare-models "qwen2.5-coder:7b,hapr-repair-model"
#   SUITE=medium COMPARE_MODELS="qwen2.5-coder:7b,hapr-repair-model" ./scripts/run-d4j-suite.sh
#   BUILD_IMAGE=1 ./scripts/run-d4j-suite.sh   # docker build hapr-defects4j if missing
#
# Ollama endpoint: OLLAMA / OLLAMA_HOST (cloud GPU e.g. http://54.x.x.x:11434).
# Keep-alive on the *server* process matters for sparse GA calls.
# COMPARE_MODELS is batched by model (all bugs for A, then B).
#
# CLI flags override env defaults. Pass --population/--generations explicitly for
# full-spec runs so results run_config cannot silently reflect script defaults.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAR="${ROOT}/hapr-defects4j/target/hapr-defects4j-0.1.0-SNAPSHOT.jar"
SUITE_NAME="${SUITE:-medium}"
COMPARE_MODELS="${COMPARE_MODELS:-}"
BUILD_IMAGE="${BUILD_IMAGE:-0}"
POPULATION="${POPULATION:-20}"
GENERATIONS="${GENERATIONS:-5}"
LLM_PROBABILITY="${LLM_PROBABILITY:-0}"
OLLAMA="${OLLAMA:-${OLLAMA_HOST:-http://localhost:11434}}"
SKIP_WARMUP="${SKIP_WARMUP:-0}"
NTFY_TOPIC="${NTFY_TOPIC:-model_testing}"
SKIP_NTFY="${SKIP_NTFY:-0}"
LOCALIZATION="${LOCALIZATION:-gzoltar}"
WORKDIR=""
VERBOSE_LLM_TRACE="${VERBOSE_LLM_TRACE:-0}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --suite)
      SUITE_NAME="$2"
      shift 2
      ;;
    --population)
      POPULATION="$2"
      shift 2
      ;;
    --generations)
      GENERATIONS="$2"
      shift 2
      ;;
    --llm-probability)
      LLM_PROBABILITY="$2"
      shift 2
      ;;
    --compare-models)
      COMPARE_MODELS="$2"
      shift 2
      ;;
    --ollama)
      OLLAMA="$2"
      shift 2
      ;;
    --localization)
      LOCALIZATION="$2"
      shift 2
      ;;
    --workdir)
      WORKDIR="$2"
      shift 2
      ;;
    --verbose-llm-trace)
      VERBOSE_LLM_TRACE=1
      shift
      ;;
    --skip-warmup)
      SKIP_WARMUP=1
      shift
      ;;
    --skip-ntfy)
      SKIP_NTFY=1
      shift
      ;;
    -h|--help)
      sed -n '1,25p' "$0"
      exit 0
      ;;
    --)
      shift
      break
      ;;
    -*)
      echo "Unknown option: $1" >&2
      exit 1
      ;;
    *)
      WORKDIR="$1"
      shift
      ;;
  esac
done

SUITE_FILE="${ROOT}/suites/${SUITE_NAME}.txt"
if [[ -z "$WORKDIR" ]]; then
  WORKDIR="${ROOT}/d4j-suite-work-${SUITE_NAME}"
fi
RESULTS="${WORKDIR}/${SUITE_NAME}-results.json"

case "$OLLAMA" in
  http://*|https://*) ;;
  *) OLLAMA="http://${OLLAMA}" ;;
esac

if [[ ! -f "$SUITE_FILE" ]]; then
  echo "Unknown suite '$SUITE_NAME' (expected $SUITE_FILE)"
  exit 1
fi

if [[ ! -f "$JAR" ]]; then
  echo "Building hapr-defects4j JAR…"
  (cd "$ROOT" && mvn -q -pl hapr-defects4j -am package -DskipTests)
fi

if ! docker image inspect hapr-defects4j:latest >/dev/null 2>&1; then
  if [[ "$BUILD_IMAGE" == "1" ]]; then
    echo "Building Docker image hapr-defects4j:latest (long)…"
    docker build -t hapr-defects4j:latest -f "$ROOT/docker/Dockerfile.defects4j" "$ROOT"
  else
    echo "Missing image hapr-defects4j:latest. Build with:"
    echo "  docker build -t hapr-defects4j:latest -f docker/Dockerfile.defects4j ."
    echo "Or re-run with BUILD_IMAGE=1"
    exit 1
  fi
fi

warmup_model() {
  local base="$1" model="$2"
  local tmp
  tmp="$(mktemp)"
  cat >"$tmp" <<EOF
{"model":"$model","prompt":"warmup","stream":false,"keep_alive":"24h","options":{"num_predict":4,"temperature":0}}
EOF
  echo "[warmup] $model …"
  local start end
  start=$(date +%s)
  if curl -sS -m 600 "$base/api/generate" -H "Content-Type: application/json" --data-binary @"$tmp" -o /dev/null; then
    end=$(date +%s)
    echo "[warmup] $model ok in $((end - start))s"
  else
    echo "[warmup] WARNING: $model failed" >&2
  fi
  rm -f "$tmp"
}

if [[ "$SKIP_WARMUP" != "1" ]]; then
  MODELS_TO_WARM=()
  if [[ -n "$COMPARE_MODELS" ]]; then
    IFS=',' read -ra MODELS_TO_WARM <<<"$COMPARE_MODELS"
  elif [[ "$LLM_PROBABILITY" != "0" ]]; then
    MODELS_TO_WARM=("hapr-repair-model")
  fi
  if [[ ${#MODELS_TO_WARM[@]} -gt 0 ]]; then
    echo "[warmup] Ensure OLLAMA_KEEP_ALIVE=24h on the ollama serve process for long suites."
    for m in "${MODELS_TO_WARM[@]}"; do
      m="$(echo "$m" | xargs)"
      [[ -n "$m" ]] || continue
      warmup_model "${OLLAMA%/}" "$m"
    done
    echo "[warmup] /api/ps:"
    curl -sS -m 10 "${OLLAMA%/}/api/ps" || true
    echo
  fi
fi

mkdir -p "$WORKDIR"
ARGS=(
  -jar "$JAR"
  --bugs-file "$SUITE_FILE"
  --suite-name "$SUITE_NAME"
  --workdir "$WORKDIR"
  --d4j-mode DOCKER
  --population "$POPULATION"
  --generations "$GENERATIONS"
  --llm-probability "$LLM_PROBABILITY"
  --ollama "$OLLAMA"
  --results-json "$RESULTS"
  --localization "$LOCALIZATION"
)
if [[ -n "$COMPARE_MODELS" ]]; then
  ARGS+=(--compare-models "$COMPARE_MODELS")
fi
if [[ "$VERBOSE_LLM_TRACE" == "1" ]]; then
  ARGS+=(--verbose-llm-trace)
fi

echo "Running suite=$SUITE_NAME population=$POPULATION generations=$GENERATIONS llmProbability=$LLM_PROBABILITY verboseLlmTrace=$VERBOSE_LLM_TRACE workdir=$WORKDIR results=$RESULTS localization=$LOCALIZATION ollama=$OLLAMA"
START_TS=$(date +%s)
set +e
java "${ARGS[@]}"
EXIT=$?
set -e
END_TS=$(date +%s)
ELAPSED=$((END_TS - START_TS))
ELAPSED_H=$((ELAPSED / 3600))
ELAPSED_M=$(((ELAPSED % 3600) / 60))
ELAPSED_S=$((ELAPSED % 60))
ELAPSED_STR=$(printf "%02dh %02dm %02ds" "$ELAPSED_H" "$ELAPSED_M" "$ELAPSED_S")

if [[ "$SKIP_NTFY" != "1" && -n "$NTFY_TOPIC" ]]; then
  if [[ "$EXIT" -eq 0 ]]; then
    STATUS="OK"
    PRIORITY="default"
  else
    STATUS="FAILED (exit=$EXIT)"
    PRIORITY="high"
  fi
  TITLE="HAPR suite ${SUITE_NAME} ${STATUS}"
  BODY="suite=${SUITE_NAME}
models=${COMPARE_MODELS}
population=${POPULATION}
generations=${GENERATIONS}
llmProbability=${LLM_PROBABILITY}
elapsed=${ELAPSED_STR}
results=${RESULTS}
ollama=${OLLAMA}"
  echo "[ntfy] posting to ntfy.sh/${NTFY_TOPIC}"
  curl -sS -m 15 \
    -H "Title: ${TITLE}" \
    -H "Priority: ${PRIORITY}" \
    -H "Tags: computer,hapr" \
    -d "$BODY" \
    "https://ntfy.sh/${NTFY_TOPIC}" >/dev/null || echo "[ntfy] WARNING: notify failed" >&2
fi

exit "$EXIT"
