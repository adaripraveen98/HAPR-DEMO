# HAPR Repair Engine

Java 17 Maven multi-module APR core: Spoon AST mutations, genetic algorithm, **real** `mvn test` / Defects4J fitness, optional LLM mutations, Docker sandbox.

Orchestration (FastAPI) invokes the shade JAR via `POST /api/v1/engine/run` (see root `docs/ARCHITECTURE.md`).

## Modules

| Module | Role |
|--------|------|
| `hapr-ast` | Spoon loaders, classical operators (+ null-check-guard) |
| `hapr-fitness` | Maven compile/test + Surefire + F0 regression gate |
| `hapr-ga` | GA loop, adaptive LLM schedule, JSON engine report, `FaultLocalizer` |
| `hapr-llm` | `/api/v1/fix` then Ollama fallback |
| `hapr-sandbox` | LOCAL / DOCKER command runners |
| `hapr-cli` | `hapr-repair` CLI (+ `--json-out` for API) |
| `hapr-defects4j` | Defects4J checkout + D4J GA CLI |
| `toy-buggy-project` (+ `-2`) | Injected demo bugs |

## Build

```bash
cd repair-engine
mvn -q -DskipTests package
```

Requires JDK 17+. Set `HAPR_MVN` if `mvn` is not on `PATH`.

## Classical toy demo

```bash
java -jar hapr-cli/target/hapr-cli-0.1.0-SNAPSHOT.jar \
  --project toy-buggy-project \
  --population 10 \
  --generations 5 \
  --llm-probability 0 \
  --json-out /tmp/hapr-report.json
```

Success exits 0 and prints `REPAIR FOUND`. JSON report is orchestration-compatible.

Verified: `return-negation` on `MathUtils#abs(int)` (5/5, no regressions).

## LLM + Docker + Defects4J

See [`STEPS-4-6.md`](STEPS-4-6.md).

Example Defects4J (Docker image `hapr-defects4j:latest`):

```bash
java -jar hapr-defects4j/target/hapr-defects4j-0.1.0-SNAPSHOT.jar \
  --project Cli --bug 5 --workdir ./d4j-work \
  --d4j-mode DOCKER --llm-probability 0.25
```

Verified: **Cli-5** repaired via `null-check-guard` on `Util#stripLeadingHyphens`.
