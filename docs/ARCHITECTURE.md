# HAPR Architecture

HAPR is a local, self-hosted hybrid APR stack: TanStack UI + FastAPI orchestration + Postgres + Ollama, with a **real Java 17 repair engine** (Spoon AST + GA + Maven/Defects4J fitness) behind the job worker.

```mermaid
flowchart LR
  UI[Front-end] --> API[FastAPI orchestration]
  API --> PG[(Postgres)]
  API --> FS[(Local storage)]
  API --> ENG[Engine service]
  ENG --> JAR[hapr-cli JAR]
  JAR --> MVN[mvn test / Docker sandbox]
  JAR --> API
  API --> OLLAMA[(Ollama)]
```

## Services

### Orchestration API (`backend/app/main.py`)

- `POST /api/v1/auth/register|login`, `GET /api/v1/auth/me` — JWT + bcrypt
- `POST /api/v1/fix` — single-file LLM fix (Ollama / optional OpenAI)
- `POST /api/v1/repair` — create job, background worker
- `GET /api/v1/repair/{id}` / `.../progress` — job detail + SSE

### Engine service (`backend/app/engine_service.py`)

Runs on port **8081** (Compose). Preferred path:

- `POST /api/v1/engine/run` → unpacks project → `java -jar hapr-cli.jar --json-out …` → returns generations/diff/fitness

Legacy mock:

- `POST /api/v1/engine/simulate` — used only when `ENGINE_MODE=stub`

Worker routing (`engine_client.py`):

1. If `ENGINE_MODE=java` and `HAPR_CLI_JAR` exists → run JAR inline  
2. Else HTTP `ENGINE_BASE_URL/api/v1/engine/run`  
3. Stub simulator only if `ALLOW_ENGINE_STUB_FALLBACK=true` (default **false**)

### Java repair engine (`repair-engine/`)

Maven modules: `hapr-ast`, `hapr-fitness`, `hapr-ga`, `hapr-llm`, `hapr-sandbox`, `hapr-cli`, `hapr-defects4j`.

CLI:

```bash
java -jar hapr-cli/target/hapr-cli-0.1.0-SNAPSHOT.jar \
  --project toy-buggy-project --json-out report.json --llm-probability 0
```

Defects4J batch CLI is separate (`hapr-defects4j`); not yet the Compose engine path (Maven projects only via orchestration).

### Postgres

Tables: `users`, `projects`, `bugs`, `repair_jobs`, `patches`, `llm_calls`, `repair_job_events` (Alembic `0001_initial`).

### Ollama

Default model env: `OLLAMA_MODEL=hapr-repair-model` (fine-tuned). `/api/v1/fix` and Java LLM mutations both use it.

## What is real now

- Password hashing and local JWT auth (+ `/login` / `/register` UI)
- Durable PostgreSQL job/project/bug/patch/call/event storage
- Background repair jobs calling **real Java GA** (compile + test fitness)
- Live `/demo` dashboard: `POST /api/v1/repair` + SSE progress
- SSE progress stream from worker events
- Local storage for uploaded project archives
- Docker Compose: postgres, ollama, **Java engine image**, API
- Offline Defects4J harness (`hapr-defects4j`) with Cli-5 E2E proof + `--compare-models`
- Cheap + GZoltar fault localization (`--localization gzoltar`, Ochiai ranking → preferred classes)
  - JUnit4: stock `JUnitListener`; JUnit5: installed `GzoltarJupiterExtension` (ServiceLoader → agent Collector via `$gzoltarAccess`)
  - Windows: `inclnolocationclasses=true` (URL vs File path mismatch); Ochiai CSV built in-process (Maven `fl-report` NPEs on JDK17)
- CI: backend pytest + Java unit tests + classical toy smoke (`.github/workflows/ci.yml`)
- JWT hardening (`HAPR_ENV`, secret strength, issuer claim, `ALLOW_INSECURE_JWT` for local)
- Defects4J suites: `suites/smoke.txt` + `suites/medium.txt` via `scripts/run-d4j-suite.*`
- D4J workflow: `.github/workflows/d4j-suite.yml` (weekly smoke + `workflow_dispatch` for medium)

## What is still out of scope / next

- Full medium D4J wall-clock on a beefy / self-hosted runner (dispatch suite=medium)
- Production JWT secret rotation / refresh tokens

## Config knobs

See `.env.example`: `ENGINE_MODE`, `HAPR_CLI_JAR`, `ENGINE_TIMEOUT_SECONDS`, `ALLOW_ENGINE_STUB_FALLBACK`, `OLLAMA_MODEL`, `FIX_API_BASE_FOR_ENGINE`.
