# HAPR Codebase Deep Audit

**Date:** 2026-07-25  
**Scope:** `D:\drive\project-buddy-docs-main\project-buddy-docs-main` (+ sibling `hapr-finetune/`)  
**Method:** Code inspection of routes, modules, compose, tests, docs — claims cite paths.

**Verdict:** The core product path is wired end-to-end (`UI/API → worker → Java hapr-cli`). Stubs remain but are gated. Marketing/PRD pages and older audit narrative overclaim vs code.

---

## 1. Project overview

### What it does

**HAPR** (Hybrid LLM + Genetic APR) is a local-first Automated Program Repair stack:

1. **Control plane** — TanStack Start UI + FastAPI orchestration + Postgres + Ollama (Compose).
2. **Repair core** — Java 17 multi-module engine (Spoon AST, GA, real `mvn test` / Defects4J fitness, LLM mutations, Docker sandbox) under `repair-engine/`.
3. **Fine-tuning** — QLoRA → GGUF → Ollama model `hapr-repair-model` under sibling `hapr-finetune/`.

Evidence: `README.md`, `docs/ARCHITECTURE.md`, `repair-engine/pom.xml`, `../hapr-finetune/`.

### Tech stack

| Layer | Stack | Evidence |
|-------|--------|----------|
| Frontend | React 19, TanStack Start/Router/Query, Vite, Tailwind 4 | `package.json`, `src/routes/*` |
| API | FastAPI, SQLAlchemy, Alembic, jose JWT, bcrypt, httpx | `backend/app/*` |
| DB | PostgreSQL 16 (Compose host port **5433**) | `docker-compose.yml` |
| LLM | Ollama `/api/chat`; optional OpenAI | `backend/app/llm.py` |
| Engine | Java 17, Spoon 10.4.2, picocli, Maven shade JAR | `repair-engine/pom.xml`, `Dockerfile.engine` |
| Infra | Compose: postgres, ollama, engine, api | `docker-compose.yml` |
| CI | GitHub Actions pytest + Java unit tests | `.github/workflows/ci.yml` |

### High-level architecture

```
src/routes/          # marketing + /fix + /demo + /login|/register
src/lib/api.ts       # JWT client, repair POST, SSE via fetch
backend/app/         # orchestration, worker, java_engine, JWT hardening
backend/alembic/     # 0001_initial schema
repair-engine/       # hapr-ast|fitness|ga|llm|sandbox|cli|defects4j
docs/                # ARCHITECTURE (current), this audit
docker-compose.yml
../hapr-finetune/    # train + GGUF export (sibling)
```

**Control flow (actual):**

```
/demo|/fix|/login
  → FastAPI :8080
      → Postgres + storage
      → worker.run_repair_job
          → engine_client.run_engine_job
              → java_engine.run_java_repair (inline JAR)
              OR HTTP engine:8081 /api/v1/engine/run
                  → hapr-cli → GA → mvn test / GZoltar / LLM
```

Evidence: `backend/app/worker.py`, `engine_client.py`, `java_engine.py`, `engine_service.py`.

---

## 2. Feature inventory — what's implemented E2E

### Orchestration API (`backend/app/main.py`)

| Route | Handler | Status |
|-------|---------|--------|
| `GET /health` | `health` | Real (DB ping) |
| `POST /api/v1/fix` | `fix_code` → `llm.call_llm` | Real Ollama; heuristic catch on failure |
| `POST /api/v1/auth/register` | `register` | Real bcrypt + JWT |
| `POST /api/v1/auth/login` | `login` | Real |
| `GET /api/v1/auth/me` | `me` + `get_current_user` | Real |
| `POST /api/v1/repair` | `create_repair_job` → `run_repair_job` | Real when `ENGINE_MODE=java` |
| `GET /api/v1/repair/{id}` | `get_repair_job` | Real + owner ACL |
| `GET /api/v1/repair/{id}/progress` | `stream_progress` | Real SSE |
| Startup | `validate_jwt_settings`, `seed_admin_user` | Real (`jwt_hardening.py`) |

### Engine service (`backend/app/engine_service.py`, Compose `:8081`)

| Route | Status |
|-------|--------|
| `GET /health` | Real |
| `POST /api/v1/engine/run` | **Primary** → `java_engine.run_java_repair` |
| `POST /api/v1/engine/simulate` | Legacy mock → `simulator.build_mock_engine_run` |

### Worker / client routing (`engine_client.run_engine_job`)

1. `ENGINE_MODE=stub` → `_run_stub` (`/simulate` or local mock)
2. Else if `HAPR_CLI_JAR` exists → `run_java_repair`
3. Else HTTP `ENGINE_BASE_URL/api/v1/engine/run`
4. Stub fallback **only** if `ALLOW_ENGINE_STUB_FALLBACK=true` (default **false**)

`worker.run_repair_job` persists patches / LLM logs / events and emits `job.started`, `generation.completed`, `job.completed|failed`.

### Frontend (`src/routes/*`, `src/lib/api.ts`)

| Route | Wired? |
|-------|--------|
| `/` | Marketing only (`index.tsx`) |
| `/docs` | Static PRD (`docs.tsx`) — overclaims |
| `/fix` | **Yes** → `POST /api/v1/fix` |
| `/demo` | **Yes** → `createRepairJob` + `streamRepairProgress` (Bearer SSE via fetch) |
| `/login`, `/register` | **Yes** → JWT in `localStorage` |
| `/sitemap.xml` | Partial — omits `/fix`, `/login`, `/register` |

### Java repair modules (`repair-engine/`)

| Module | Key types | Role |
|--------|-----------|------|
| `hapr-ast` | `ClassicalOperators`, `NullCheckGuardOperator`, `MutationApplier` | Spoon mutations |
| `hapr-fitness` | `MavenTestFitnessEvaluator`, `SurefireReportParser` | Real `mvn test` |
| `hapr-ga` | `GeneticAlgorithm`, `AdaptiveSchedule`, `FaultLocalizer`, `GzoltarLocalizer`, `EngineJsonReport` | GA + localization + JSON |
| `hapr-llm` | `HttpFixClient`, `LlmMutationOperator` | `/api/v1/fix` then Ollama |
| `hapr-sandbox` | `LocalCommandRunner`, `DockerCommandRunner` | LOCAL / DOCKER |
| `hapr-cli` | `RepairCli` | Shade JAR for API |
| `hapr-defects4j` | `Defects4JCli`, `Defects4JGeneticAlgorithm` | Offline D4J only (not Compose path) |

### Config toggles

| Knob | Default / Compose | Evidence |
|------|-------------------|----------|
| `ENGINE_MODE` | `java` | `config.py`, compose, `.env.example` |
| `ALLOW_ENGINE_STUB_FALLBACK` | `false` | `engine_client.py` |
| `LOCALIZATION_MODE` | compose `gzoltar` | `config.py`, compose (**missing from `.env.example`**) |
| CLI `--localization` | `gzoltar\|heuristic\|off` | `RepairCli.java` |
| `OLLAMA_MODEL` | `hapr-repair-model` | `.env.example`, compose |
| `ENABLE_OPENAI_FALLBACK` | `false` | `llm.py` |
| `HAPR_ENV` / `ALLOW_INSECURE_JWT` | `dev` / compose `"true"` | `jwt_hardening.py` |
| `JWT_ISSUER` / `ACCESS_TOKEN_MINUTES` | `hapr` / `60` | `security.py`, `config.py` |
| `ADMIN_EMAIL` / `ADMIN_PASSWORD` | seeded on startup | `main.seed_admin_user` |
| `--llm-probability` | `0` classical / `-1` adaptive | `java_engine._llm_probability` |
| `--compare-models` / `--bugs-file` | D4J CLI | `Defects4JCli.java`, `suites/medium.txt` |

---

## 3. Partially implemented / incomplete work

### Gated stubs (still present)

| Item | Evidence |
|------|----------|
| Mock generations | `simulator.build_mock_engine_run` |
| `POST /api/v1/engine/simulate` | `engine_service.simulate` |
| Stub mode / fallback | `engine_client._run_stub`, `allow_engine_stub_fallback` |
| Alias | `engine_stub.py` re-exports `engine_service` |
| `/fix` heuristic catch | `main.fix_code` ZeroDivision/empty-list branch |
| CI forces stub | `.github/workflows/ci.yml`, `backend/tests/conftest.py` |

### Localization gap

- `GzoltarLocalizer.localize` injects Maven profile + Ochiai CSV (`GzoltarLocalizer.java`).
- Missing ranking (common on **JUnit5** subjects) → `GeneticAlgorithm.run` falls back to `FaultLocalizer` heuristics.
- Documented: `STEPS-4-6.md`, `ARCHITECTURE.md`.

### Marketing / orphaned UI (not product)

| Claim | Reality | Evidence |
|-------|---------|----------|
| Redis · MinIO · GitHub Action | Not in Compose | `index.tsx` ~244 |
| CodeLlama + Tier 2/3 GPT cost ladder | Default `hapr-repair-model`; GA is Tier-1 only; OpenAI only on `/fix` if flagged | `index.tsx` ~60,199; `llm.py`; `LlmMutationOperator` |
| OAuth 2.0 + API keys; ≥90% coverage | JWT password only; coverage claim false | `docs.tsx` |
| Static “39% fix / −48% cost” | Marketing numbers, not measured here | `index.tsx` Metrics |
| Defects4J in product UI | Offline CLI only | `Defects4JCli.java` |
| Large unused shadcn kit | Present, unused by product routes | `src/components/ui/*` |

### Marker grep (product sources)

| Pattern | Result |
|---------|--------|
| `TODO` / `FIXME` / `HACK` in `backend/app`, `src` | **0** |
| `stub` / `mock` / `simulate` in `backend/app` | ~19 hits (gated) |
| `codellama` default in env/compose | **No** — marketing only |
| `not implemented` throws | **0** in product code |

---

## 4. Data & integrations

### Schema / migrations

Tables: `users`, `projects`, `bugs`, `repair_jobs`, `patches`, `llm_calls`, `repair_job_events`  
Evidence: `backend/app/models.py`, `backend/alembic/versions/0001_initial.py`  
API start: `alembic upgrade head` (`docker-compose.yml`).

### Auth

- `security.hash_password` / `verify_password` (bcrypt direct), `create_access_token` / `decode_access_token` (iss + exp/sub/iat)
- Weak-secret gate: `jwt_hardening.validate_jwt_settings`
- UI: `/login`, `/register`; client: `src/lib/api.ts`
- **Not:** OAuth, refresh tokens, API keys, RBAC beyond `role` field

### External services

| Service | Mode |
|---------|------|
| Ollama | Real Compose service; model must be created/pulled locally |
| OpenAI | Optional, off by default |
| Defects4J | Offline Docker image + CLI; not Compose engine path |
| GZoltar | Real Maven plugin on baseline copy; JUnit5 via Jupiter bridge |
| Fine-tune | Sibling `hapr-finetune/` scripts → GGUF/`hapr-repair-model` |

---

## 5. Testing & quality signals

### Backend

| File | Coverage |
|------|----------|
| `tests/test_api.py` | register/login/me; fix heuristic; stub repair job |
| `tests/test_jwt.py` | weak secret; prod block; insecure-dev allow |
| `tests/conftest.py` | Postgres fixtures; **forces** `ENGINE_MODE=stub` |

**Gap:** no CI job for `ENGINE_MODE=java`.

### Java (product unit tests)

- `ClassicalOperatorsTest`, `NullCheckGuardOperatorTest`
- `FitnessResultTest`
- `AdaptiveScheduleTest`, `FaultLocalizerTest`, `GzoltarLocalizerTest`

CI: `mvn -pl hapr-ast,hapr-fitness,hapr-ga -am test`.

### Frontend

- Lint/format only — **no Vitest/Jest**.

### Quality notes

- Hardcoded Compose JWT still requires `ALLOW_INSECURE_JWT=true` (intentional local opt-in).
- Admin seed password `admin1234` is a known weak default (`config.py` / compose).
- Runtime trees (`work*`, `d4j-work`) are artifacts, not tests — noise in the repo.

---

## 6. Gaps vs stated intent

| Documented intent | Code reality | Severity |
|-------------------|--------------|----------|
| Hybrid GA + LLM in product | Wired: API → engine → `hapr-cli --json-out` | **Done** |
| Live demo + auth | `/demo` + `/login` + SSE | **Done** |
| GZoltar / Ochiai | JUnit4 listener + JUnit5 Jupiter extension + in-process Ochiai | **Done** |
| D4J compare / suite | `--compare-models`, smoke + medium suites, GH workflow | **Done** (medium = dispatch / beefy host) |
| JWT hardening | Strength checks + issuer | **Done** (no refresh) |
| ARCHITECTURE.md / README | Aligned with java path | **Mostly Done** |
| This audit file (§§1–5 previously) | Was stale; **rewritten this pass** | Fixed |
| Landing / `docs.tsx` PRD | Aligned with shipped stack (2026-07-25 P0) | **Done** |
| `.env.example` | Includes `LOCALIZATION_MODE` | **Done** |
| 90% test coverage | Far from it | High vs PRD |

---

## Balance of work / what's left (prioritized)

1. ~~**P0 — Fix marketing/PRD drift**~~ **Done**  
   `src/routes/index.tsx`, `docs.tsx`, and root meta copy match the real stack (no Redis/MinIO/OAuth/CodeLlama tiers / fake 90% coverage).

2. ~~**P1 — Document `LOCALIZATION_MODE` in `.env.example`**~~ **Done**

3. ~~**P1 — JUnit5-native GZoltar path**~~ **Done**  
   `GzoltarJupiterListener` installed into work copies; Ochiai ranking on Jupiter subjects.

4. ~~**P1 — CI Java engine smoke**~~ **Done**  
   `.github/workflows/ci.yml` packages `hapr-cli` + classical toy repair with `--localization gzoltar`.

5. **P2 — Frontend tests**  
   Auth + repair client / SSE parsing smoke (Vitest).

6. ~~**P2 — Overnight medium D4J suite**~~ **Wired**  
   `SUITE=medium` scripts + `.github/workflows/d4j-suite.yml` (`workflow_dispatch`); weekly smoke canary. Run medium on a beefy/self-hosted runner and publish the artifact.

7. **P2 — Defects4J via product UI / Compose**  
   Still CLI-only.

8. **P3 — Hardening leftovers**  
   Refresh tokens; rotate compose JWT without insecure flag; clean `work*` / `d4j-work` artifacts from repo; path guards.

---

## Evidence index

- API: `backend/app/main.py`, `worker.py`, `engine_client.py`, `java_engine.py`, `security.py`, `jwt_hardening.py`
- Engine: `engine_service.py`, `simulator.py`, `Dockerfile.engine`
- UI: `src/routes/{index,demo,fix,login,register,docs}.tsx`, `src/lib/api.ts`
- Java: `repair-engine/hapr-{ast,fitness,ga,llm,sandbox,cli,defects4j}/`
- Docs: `docs/ARCHITECTURE.md`, `README.md`, `repair-engine/STEPS-4-6.md`
- CI: `.github/workflows/ci.yml`
- Fine-tune: `../hapr-finetune/`
