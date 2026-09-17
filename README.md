# HAPR — Hybrid LLM + Genetic APR Engine

HAPR combines search-based genetic program mutation with a tiered LLM strategy.

This repository is set up for a **fully local** stack: PostgreSQL, filesystem storage, Ollama, and a **Java repair engine** (Spoon + GA + real `mvn test`), coordinated by a FastAPI orchestration API.

> **Demo note (temporary):** Tier 1 is currently running on **Groq** (`llama-3.3-70b-versatile` by default; switch to `deepseek-r1-distill-llama-70b` with `GROQ_ACTIVE_MODEL=reasoning`) due to the Cerebras account issue and pending cloud GPU quota. Local fine-tuned model integration (`hapr-repair-model` / Ollama) is complete and will resume as the default by setting `ACTIVE_LLM_PROVIDER=ollama` once available — no other code paths need to be rewired.

---

## Services

1. **Frontend** — TanStack Start React app (marketing, `/fix`, simulated `/demo`).
2. **Orchestration API** — FastAPI: auth, jobs, SSE, `POST /api/v1/fix`.
3. **Database** — PostgreSQL (users, projects, jobs, patches, LLM logs, events).
4. **LLM** — Tier 1 selected by `ACTIVE_LLM_PROVIDER` (`cerebras` | `openai` | `ollama`). Cerebras uses the OpenAI SDK with a configurable `base_url`. Ollama path remains fully wired.
5. **Repair engine** — Java `hapr-cli` JAR invoked by the engine service (`POST /api/v1/engine/run`).

---

## Getting Started

### 1. Prerequisites

- Docker + Docker Compose
- Node.js 18+ (frontend)
- For local JAR runs without Compose engine: JDK 17 + Maven

### 2. Configure Environment

```bash
cp .env.example .env
# For Cerebras Tier-1 demo (default):
#   ACTIVE_LLM_PROVIDER=cerebras
#   CEREBRAS_API_KEY=...   # from cloud.cerebras.ai — never commit
#   CEREBRAS_MODEL=llama3.1-8b
#   DEFAULT_MAX_COST_USD=2.5
# Optional OpenAI alternate hosted provider:
#   ACTIVE_LLM_PROVIDER=openai
#   OPENAI_API_KEY=sk-...
# To restore local fine-tuned model later:
#   ACTIVE_LLM_PROVIDER=ollama
```

Per-job LLM spend is capped by `max_cost_usd` (default **$2.5**). Cerebras free tier has no dollar billing — each call accrues a small **virtual** cost (`CEREBRAS_VIRTUAL_COST_PER_CALL`, default $0.05) so the same guardrail halts long jobs. Rate limits (429) are retried with backoff; persistent limits return **HTTP 429** and halt the job like a budget cap.
### 3. Start the backend stack

```bash
docker compose up --build -d
```

Starts:

| Service | Port | Role |
|---------|------|------|
| Postgres | 5433→5432 | Persistence (host port 5433) |
| Ollama | 11434 | Local LLM |
| Engine | 8081 | Java `hapr-cli` HTTP wrapper |
| API | 8080 | Orchestration (+ Alembic migrate on start) |

First engine build compiles the Maven multi-module project inside `Dockerfile.engine` (can take several minutes).

### 4. Pull / create the Ollama model

```bash
# Fine-tuned model (recommended) — create from GGUF + Modelfile if needed
ollama list
# or: docker compose exec ollama ollama pull qwen2.5-coder:7b
```

Set `OLLAMA_MODEL` in `.env` to match.

### 5. Frontend

```bash
npm install
npm run dev
```

UI: [http://localhost:5173](http://localhost:5173). Live paths: **`/fix`**, **`/demo`** (auth + real repair SSE), **`/login`**.

### 6. Submit a real repair job (API)

```bash
# Login
TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H 'content-type: application/json' \
  -d '{"email":"admin@local.hapr","password":"admin1234"}' | jq -r .access_token)

# Repair a local Maven project path visible to the engine container
# (mount or copy under backend/storage). Example uses a path inside the shared volume.
curl -s -X POST http://localhost:8080/api/v1/repair \
  -H "authorization: Bearer $TOKEN" \
  -H 'content-type: application/json' \
  -d '{
    "project_name": "toy",
    "project_path": "/app/storage/toy-buggy-project",
    "failing_tests": ["com.hapr.toy.MathUtilsTest#absNegative"],
    "population_size": 10,
    "max_generations": 5,
    "llm_strategy": "classical"
  }'
```

Copy `repair-engine/toy-buggy-project` into `backend/storage/` first so the engine container can see it.

---

## Development notes

### Admin seed

- Email: `admin@local.hapr`
- Password: `admin1234`

### Engine modes

| `ENGINE_MODE` | Behavior |
|---------------|----------|
| `java` (default) | Real GA via JAR / engine service |
| `stub` | Mock generations (`/api/v1/engine/simulate`) |

`ALLOW_ENGINE_STUB_FALLBACK=false` by default so failures are not silently mocked.

### Offline Java CLI

```bash
cd repair-engine
mvn -q -DskipTests package
java -jar hapr-cli/target/hapr-cli-0.1.0-SNAPSHOT.jar \
  --project toy-buggy-project --llm-probability 0 --json-out report.json
```

Defects4J: see `repair-engine/STEPS-4-6.md`.

### OpenAI fallback (optional)

```bash
ENABLE_OPENAI_FALLBACK=true
OPENAI_API_KEY=...
```

---

## Docs

- Architecture: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)
- Deep audit: [`docs/CODEBASE-AUDIT.md`](docs/CODEBASE-AUDIT.md)
- Repair engine Steps 4–6: [`repair-engine/STEPS-4-6.md`](repair-engine/STEPS-4-6.md)
