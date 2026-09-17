# HAPR Repair Engine — Steps 4–6

## Step 4: LLM mutation operator

```bash
# Classical only (Steps 1–3)
java -jar hapr-cli/target/hapr-cli-0.1.0-SNAPSHOT.jar \
  --project toy-buggy-project --work work-toy --llm-probability 0

# Adaptive LLM schedule (25%→5%, +15% on plateau); falls back to Ollama if /api/v1/fix is down
java -jar hapr-cli/target/hapr-cli-0.1.0-SNAPSHOT.jar \
  --project toy-buggy-project --work work-llm \
  --llm-probability -1 \
  --model hapr-repair-model \
  --ollama http://localhost:11434 \
  --fix-api http://localhost:8080
```

## Step 5: Docker sandbox

```bash
docker build -t maven:3.9.9-eclipse-temurin-17 -f docker/Dockerfile.sandbox .
# Or rely on pulling maven:3.9.9-eclipse-temurin-17

java -jar hapr-cli/target/hapr-cli-0.1.0-SNAPSHOT.jar \
  --project toy-buggy-project --work work-docker \
  --sandbox DOCKER --llm-probability 0
```

Each `mvn compile` / `mvn test` runs in an ephemeral container (2 CPU / 2g RAM), bind-mounting the candidate workdir. Torn down with `--rm`.

## Step 6: Defects4J

```bash
# Build Defects4J image once (long: runs init.sh)
docker build -t hapr-defects4j:latest -f docker/Dockerfile.defects4j .

java -jar hapr-defects4j/target/hapr-defects4j-0.1.0-SNAPSHOT.jar \
  --project Lang --bug 51 \
  --workdir D:/hapr-d4j-work \
  --d4j-mode DOCKER \
  --population 20 --generations 5 \
  --llm-probability -1 \
  --model hapr-repair-model
```

Batch:

```bash
java -jar hapr-defects4j/target/hapr-defects4j-0.1.0-SNAPSHOT.jar \
  --project Chart --bug 1 --batch 3,5 \
  --workdir D:/hapr-d4j-work --d4j-mode DOCKER
```

## Model comparison benchmark

```bash
java -jar hapr-defects4j/target/hapr-defects4j-0.1.0-SNAPSHOT.jar \
  --project Cli --bug 5 \
  --workdir ./d4j-bench \
  --d4j-mode DOCKER \
  --compare-models qwen2.5-coder:7b,hapr-repair-model \
  --llm-probability 0.25 \
  --results-json ./d4j-bench/compare.json
```

Prints per-model fix counts and writes a JSON summary.

## Fault localization

Maven GA merges `--prefer-classes` with failing-test name heuristics (`FaultLocalizer`).
With `--localization gzoltar` (default), HAPR runs GZoltar’s agent on a baseline copy
and merges Ochiai-ranked classes:

- **JUnit4** subjects use stock `com.gzoltar.core.listeners.JUnitListener`
- **JUnit5 / Jupiter** subjects get `GzoltarJupiterExtension` installed into the work copy
  (ServiceLoader autodetection → agent Collector via `UnknownError.$gzoltarAccess`)

Ochiai CSV is produced in-process from `gzoltar.ser` (the Maven `fl-report` mojo NPEs on JDK 17).

```bash
java -jar hapr-cli/target/hapr-cli-0.1.0-SNAPSHOT.jar \
  --project toy-buggy-project --localization gzoltar --llm-probability 0
```

## Defects4J suites

```bash
# Smoke canary (Cli-5)
SUITE=smoke BUILD_IMAGE=1 ./scripts/run-d4j-suite.sh ./d4j-suite-work

# Overnight medium (Cli / Chart / Lang / Time) on a beefy host
SUITE=medium BUILD_IMAGE=1 ./scripts/run-d4j-suite.sh ./d4j-suite-work

# powershell
.\scripts\run-d4j-suite.ps1 -Suite smoke -BuildImage
.\scripts\run-d4j-suite.ps1 -Suite medium -Workdir D:\hapr-d4j-suite -BuildImage
# optional A/B:
.\scripts\run-d4j-suite.ps1 -Suite medium -CompareModels "qwen2.5-coder:7b,hapr-repair-model"
```

GitHub: `.github/workflows/d4j-suite.yml` (weekly smoke + manual `workflow_dispatch` for medium).
Requires Docker image `hapr-defects4j:latest` (or `BUILD_IMAGE=1` / `-BuildImage`).