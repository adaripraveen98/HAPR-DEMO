#!/usr/bin/env bash
# One-time (or refresh) setup of repair-engine + Defects4J Docker on the L40S host.
# Run on the instance as ubuntu after the tree is at $HAPR_ROOT.
set -euo pipefail

HAPR_ROOT="${HAPR_ROOT:-/opt/dlami/nvme/repair-engine}"
MAVEN_VERSION="${MAVEN_VERSION:-3.9.6}"

echo "[setup] HAPR_ROOT=$HAPR_ROOT"
cd "$HAPR_ROOT"

if ! command -v mvn >/dev/null 2>&1; then
  echo "[setup] Installing Maven ${MAVEN_VERSION}…"
  sudo apt-get update -y
  sudo apt-get install -y --no-install-recommends openjdk-17-jdk-headless curl unzip
  TMP="$(mktemp -d)"
  curl -fsSL "https://archive.apache.org/dist/maven/maven-3/${MAVEN_VERSION}/binaries/apache-maven-${MAVEN_VERSION}-bin.tar.gz" \
    | sudo tar -xz -C /opt
  sudo ln -sfn "/opt/apache-maven-${MAVEN_VERSION}" /opt/maven
  sudo ln -sfn /opt/maven/bin/mvn /usr/local/bin/mvn
  rm -rf "$TMP"
fi

echo "[setup] java=$(java -version 2>&1 | head -1)"
echo "[setup] mvn=$(mvn -v | head -1)"

if ! groups | grep -qw docker; then
  echo "[setup] Adding $USER to docker group (re-login may be required)…"
  sudo usermod -aG docker "$USER" || true
fi

# Prefer NVMe for Docker data if root is tight (suite checkouts + image layers).
if [[ -d /opt/dlami/nvme ]] && [[ ! -f /etc/docker/daemon.json ]]; then
  echo "[setup] Configuring Docker data-root on NVMe…"
  sudo mkdir -p /opt/dlami/nvme/docker
  printf '%s\n' '{"data-root":"/opt/dlami/nvme/docker"}' | sudo tee /etc/docker/daemon.json >/dev/null
  sudo systemctl restart docker
fi

echo "[setup] Building Maven modules…"
mvn -q -pl hapr-defects4j -am package -DskipTests

if ! docker image inspect hapr-defects4j:latest >/dev/null 2>&1; then
  echo "[setup] Building Docker image hapr-defects4j:latest (long: Defects4J init)…"
  docker build -t hapr-defects4j:latest -f docker/Dockerfile.defects4j .
else
  echo "[setup] Docker image hapr-defects4j:latest already present"
fi

# Smoke: defects4j CLI inside image
docker run --rm hapr-defects4j:latest defects4j info -p Cli | head -5 || true

# Confirm outcome-tagging sources shipped
test -f hapr-llm/src/main/java/com/hapr/llm/LlmAttemptOutcome.java
grep -q 'llm_successes' hapr-llm/src/main/java/com/hapr/llm/LlmAttemptStats.java
grep -q 'writeResults' hapr-defects4j/src/main/java/com/hapr/defects4j/Defects4JCli.java
grep -q 'ntfy.sh' scripts/run-d4j-suite.sh
echo "[setup] OK: incremental results + LLM outcome tags + ntfy present"

curl -sS -m 5 http://127.0.0.1:11434/api/tags | head -c 200
echo
echo "[setup] done"
