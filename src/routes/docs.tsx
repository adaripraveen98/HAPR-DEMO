import { createFileRoute } from "@tanstack/react-router";
import { useEffect, useState, type ReactNode } from "react";

export const Route = createFileRoute("/docs")({
  head: () => ({
    meta: [
      { title: "HAPR Documentation — PRD, Architecture, API" },
      {
        name: "description",
        content:
          "Product requirements, functional and non-functional requirements, system architecture, REST API spec, data model, roadmap, and KPIs for the HAPR hybrid APR engine.",
      },
      { property: "og:title", content: "HAPR Documentation" },
      {
        property: "og:description",
        content: "Full PRD and technical documentation for the Hybrid APR Engine.",
      },
    ],
  }),
  component: DocsPage,
});

type Section = { id: string; label: string };

const sections: Section[] = [
  { id: "overview", label: "Executive Summary" },
  { id: "vision", label: "Vision & Strategy" },
  { id: "personas", label: "Personas & Use Cases" },
  { id: "fr", label: "Functional Requirements" },
  { id: "nfr", label: "Non-Functional Requirements" },
  { id: "architecture", label: "System Architecture" },
  { id: "api", label: "REST API" },
  { id: "data", label: "Data Model" },
  { id: "security", label: "Security & Compliance" },
  { id: "testing", label: "Testing Strategy" },
  { id: "devops", label: "Deployment & DevOps" },
  { id: "roadmap", label: "Roadmap & Milestones" },
  { id: "kpis", label: "Success Metrics" },
  { id: "references", label: "References" },
];

function DocsPage() {
  const [active, setActive] = useState("overview");

  useEffect(() => {
    const obs = new IntersectionObserver(
      (entries) => {
        entries.forEach((e) => {
          if (e.isIntersecting) setActive(e.target.id);
        });
      },
      { rootMargin: "-40% 0px -55% 0px" },
    );
    sections.forEach((s) => {
      const el = document.getElementById(s.id);
      if (el) obs.observe(el);
    });
    return () => obs.disconnect();
  }, []);

  return (
    <div className="mx-auto max-w-6xl px-6 py-12">
      <header className="mb-10 border-b border-border pb-8">
        <div className="label">Product docs · aligned with implementation</div>
        <h1 className="mt-3 font-display text-5xl text-foreground sm:text-6xl">
          Hybrid LLM–Genetic APR System
        </h1>
        <p className="mt-4 max-w-2xl text-lg text-muted-foreground">
          Architecture, API, and status for the HAPR stack as shipped in this repository.
          Research targets are labeled separately from verified proofs.
        </p>
      </header>

      <div className="grid gap-10 lg:grid-cols-[220px_1fr]">
        <aside className="lg:sticky lg:top-20 lg:self-start">
          <div className="label mb-3">Contents</div>
          <nav className="flex flex-col gap-0.5 border-l border-border">
            {sections.map((s) => (
              <a
                key={s.id}
                href={`#${s.id}`}
                className={`-ml-px border-l-2 py-1.5 pl-3 text-sm transition-colors ${
                  active === s.id
                    ? "border-accent font-medium text-foreground"
                    : "border-transparent text-muted-foreground hover:text-foreground"
                }`}
              >
                {s.label}
              </a>
            ))}
          </nav>
        </aside>

        <article className="prose-style max-w-none space-y-16">
          <Section id="overview" n="§01" title="Executive Summary">
            <p>
              Software bugs cost the global economy <strong>$1.7 trillion annually</strong>{" "}
              (CISQ 2022). Manual debugging consumes 50–75% of development time.
              Existing Automated Program Repair tools each fail differently:
              search-based approaches fix only 9.4% of Defects4J bugs, LLM-based
              approaches burn through $0.03–$0.15 per attempt, and naive combined
              approaches are 12× more expensive than standalone LLMs.
            </p>
            <p>
              <strong>HAPR</strong> is a local-first hybrid engine: classical Spoon
              mutations, a plateau-aware genetic controller, and a Tier-1 local Ollama
              model (<code>hapr-repair-model</code>), orchestrated by FastAPI with
              Postgres-backed jobs and a live SSE dashboard.
            </p>
            <ComparisonTable />
          </Section>

          <Section id="vision" n="§02" title="Vision & Strategy">
            <blockquote className="border-l-4 border-accent bg-secondary/50 py-4 pl-6 font-display text-xl italic text-foreground">
              To build the world&apos;s most cost-effective and highest-quality
              automated program repair system by intelligently combining the
              creativity of Large Language Models with the systematic exploration
              of genetic algorithms.
            </blockquote>
            <PhaseGrid />
          </Section>

          <Section id="personas" n="§03" title="Personas & Use Cases">
            <PersonaGrid />
          </Section>

          <Section id="fr" n="§04" title="Functional Requirements">
            <FrTable />
          </Section>

          <Section id="nfr" n="§05" title="Non-Functional Requirements">
            <NfrTable />
          </Section>

          <Section id="architecture" n="§06" title="System Architecture">
            <p>
              Five layers that match the running stack: Presentation → Orchestration →
              Core Engine → Mutation Factory → Storage. The AdaptiveSchedule closes the
              loop between plateau detection and LLM probability.
            </p>
            <AsciiArch />
          </Section>

          <Section id="api" n="§07" title="REST API">
            <p className="text-muted-foreground">
              Auth: <code>POST /api/v1/auth/register|login</code>,{" "}
              <code>GET /api/v1/auth/me</code> (JWT Bearer). Live demo uses these.
            </p>
            <h3>POST /api/v1/repair</h3>
            <CodeBlock>{`{
  "project_name": "toy",
  "project_path": "/app/storage/toy-buggy-project",
  "failing_tests": ["com.hapr.toy.MathUtilsTest#absNegative"],
  "population_size": 10,
  "max_generations": 5,
  "llm_strategy": "classical",
  "max_cost_usd": 1.0
}`}</CodeBlock>

            <h3>GET /api/v1/repair/&#123;id&#125;</h3>
            <CodeBlock>{`{
  "job": {
    "id": "uuid",
    "status": "needs_review",
    "best_fitness": 1.0,
    "result_diff": "return-negation[...]",
    "result_summary": "REPAIR FOUND..."
  },
  "patches": [{ "generation": 1, "fitness": 1.0, "tier": "classical" }]
}`}</CodeBlock>

            <h3>GET /api/v1/repair/&#123;id&#125;/progress</h3>
            <p>SSE stream of <code>job.started</code>, <code>generation.completed</code>,{" "}
              <code>job.completed|failed</code> (Authorization header required — use fetch, not EventSource).</p>
          </Section>

          <Section id="data" n="§08" title="Data Model">
            <p>Postgres tables from Alembic <code>0001_initial</code>:</p>
            <div className="grid gap-4 md:grid-cols-3">
              {[
                { t: "users", f: ["id", "email", "password_hash", "role", "is_active"] },
                { t: "projects / bugs", f: ["source_path", "failing_tests", "description"] },
                { t: "repair_jobs / patches", f: ["status", "fitness", "diff", "events / llm_calls"] },
              ].map((e) => (
                <div key={e.t} className="border border-border">
                  <div className="border-b border-border bg-secondary px-3 py-2 font-mono text-xs">
                    {e.t}
                  </div>
                  <ul className="p-3 font-mono text-xs text-muted-foreground">
                    {e.f.map((f) => (
                      <li key={f}>· {f}</li>
                    ))}
                  </ul>
                </div>
              ))}
            </div>
          </Section>

          <Section id="security" n="§09" title="Security & Compliance">
            <ul>
              <li>Local JWT (HS256) with issuer claim, exp/iat/sub required</li>
              <li>
                Weak-secret gate via <code>HAPR_ENV</code> / <code>ALLOW_INSECURE_JWT</code>{" "}
                (<code>jwt_hardening.py</code>
              </li>
              <li>bcrypt password hashes; seeded admin for Compose only</li>
              <li>Optional Docker sandbox for candidate <code>mvn test</code> runs</li>
              <li>No OAuth / API keys / cloud tenancy in this repo — local-first</li>
            </ul>
          </Section>

          <Section id="testing" n="§10" title="Testing Strategy">
            <TestingTable />
          </Section>

          <Section id="devops" n="§11" title="Deployment & DevOps">
            <p>
              Docker Compose local stack: Postgres (host :5433), Ollama, Java engine
              service (:8081), orchestration API (:8080). Alembic migrates on API start.
            </p>
            <CodeBlock>{`docker compose up --build -d
# API  http://localhost:8080
# UI   npm run dev → http://localhost:5173
# Admin seed: admin@local.hapr / admin1234`}</CodeBlock>
          </Section>

          <Section id="roadmap" n="§12" title="Roadmap & Milestones">
            <div className="border border-border">
              {[
                ["Done", "Now", "Java engine wired · auth UI · live /demo SSE"],
                ["Done", "Now", "GZoltar/heuristics · D4J CLI · medium suite scripts"],
                ["Next", "Near-term", "JUnit5 GZoltar · CI Java smoke · overnight suite"],
                ["Later", "Research", "Broader D4J eval · optional multi-provider tiers"],
              ].map(([id, when, what]) => (
                <div
                  key={what}
                  className="grid grid-cols-[80px_120px_1fr] items-center border-b border-border last:border-b-0"
                >
                  <div className="bg-secondary px-4 py-3 font-mono text-xs text-accent">
                    {id}
                  </div>
                  <div className="px-4 py-3 font-mono text-xs text-muted-foreground">
                    {when}
                  </div>
                  <div className="px-4 py-3 text-sm text-foreground">{what}</div>
                </div>
              ))}
            </div>
          </Section>

          <Section id="kpis" n="§13" title="Success Metrics">
            <p className="text-muted-foreground">
              Research targets from the proposal (not measured end-to-end by this stack yet).
              Shipped proofs: toy classical repair; Defects4J Cli-5 via null-check-guard.
            </p>
            <KpiTable />
          </Section>

          <Section id="references" n="§14" title="References">
            <ol className="space-y-2">
              <li>
                Krafczyk, A. &amp; Schmid, K. (2026). Integrating a Large Language
                Model into Search-based Automated Program Repair.{" "}
                <em>IEEE SANER 2026</em>.
              </li>
              <li>
                Le Goues, C., et al. (2012). GenProg: A Generic Method for
                Automatic Software Repair. <em>IEEE TSE</em>.
              </li>
              <li>
                Xia, C.S., Wei, Y., &amp; Zhang, L. (2023). Automated Program
                Repair in the Era of Large Pre-trained Language Models.{" "}
                <em>ICSE 2023</em>.
              </li>
              <li>
                Just, R., Jalali, D., &amp; Ernst, M.D. (2014). Defects4J: A
                Database of Existing Faults. <em>ISSTA 2014</em>.
              </li>
            </ol>
          </Section>
        </article>
      </div>
    </div>
  );
}

function Section({
  id,
  n,
  title,
  children,
}: {
  id: string;
  n: string;
  title: string;
  children: ReactNode;
}) {
  return (
    <section id={id} className="scroll-mt-24">
      <div className="flex items-baseline gap-3">
        <span className="font-mono text-xs text-accent">{n}</span>
        <div className="label">{title}</div>
      </div>
      <h2 className="mt-2 font-display text-4xl text-foreground">{title}</h2>
      <div className="mt-6 space-y-4 text-[15px] leading-relaxed text-foreground [&_h3]:mt-6 [&_h3]:font-display [&_h3]:text-xl [&_p]:text-muted-foreground [&_ul]:list-disc [&_ul]:space-y-1 [&_ul]:pl-5 [&_ul]:text-muted-foreground [&_ol]:list-decimal [&_ol]:space-y-1 [&_ol]:pl-5 [&_ol]:text-muted-foreground [&_strong]:text-foreground">
        {children}
      </div>
    </section>
  );
}

function CodeBlock({ children }: { children: string }) {
  return (
    <pre className="overflow-x-auto rounded-sm border border-border bg-card p-4 font-mono text-[12px] leading-relaxed text-foreground">
      {children}
    </pre>
  );
}

function ComparisonTable() {
  const rows = [
    ["LLM Integration", "Fixed probability", "AdaptiveSchedule (plateau boost)"],
    ["Cost Model", "Paid cloud LLM only", "Local Ollama default; OpenAI optional on /fix"],
    ["Fitness", "Often mocked / offline", "Real mvn test / Defects4J CLI"],
    ["Localization", "Whole-project search", "Heuristics + optional GZoltar Ochiai"],
    ["Deployment", "Research scripts", "Compose + JWT UI + SSE jobs"],
  ];
  return (
    <div className="overflow-hidden border border-border">
      <table className="w-full text-sm">
        <thead className="bg-secondary font-mono text-xs uppercase tracking-wider text-muted-foreground">
          <tr>
            <th className="border-b border-border px-4 py-2 text-left">Feature</th>
            <th className="border-b border-border px-4 py-2 text-left">Typical tools</th>
            <th className="border-b border-border px-4 py-2 text-left text-accent">HAPR (this repo)</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r[0]} className="border-b border-border last:border-b-0">
              <td className="px-4 py-3 font-medium text-foreground">{r[0]}</td>
              <td className="px-4 py-3 text-muted-foreground">{r[1]}</td>
              <td className="px-4 py-3 text-foreground">{r[2]}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function PhaseGrid() {
  const p = [
    { p: "Phase 1", m: "M1–M6", h: "Foundation" },
    { p: "Phase 2", m: "M7–M12", h: "Innovation" },
    { p: "Phase 3", m: "M13–M18", h: "Scale" },
  ];
  return (
    <div className="grid gap-4 md:grid-cols-3">
      {p.map((x) => (
        <div key={x.p} className="border border-border p-5">
          <div className="flex items-baseline justify-between font-mono text-xs">
            <span className="text-accent">{x.p}</span>
            <span className="text-muted-foreground">{x.m}</span>
          </div>
          <div className="mt-2 font-display text-xl text-foreground">{x.h}</div>
        </div>
      ))}
    </div>
  );
}

function PersonaGrid() {
  const pers = [
    { n: "DevOps Diana", r: "Senior DevOps Engineer", p: "30% of CI builds fail; manual fix takes 2–4h.", u: "Webhook-triggered pipeline repair." },
    { n: "Maintainer Mike", r: "OSS Maintainer (10k+ stars)", p: "200+ open issues, 50+ pending PRs, burnout.", u: "Issue-to-PR automation via GitHub Actions." },
    { n: "Researcher Rachel", r: "PhD, Software Engineering", p: "Baseline reproduction eats weeks.", u: "Modular framework for new operators." },
  ];
  return (
    <div className="grid gap-4 md:grid-cols-3">
      {pers.map((x) => (
        <div key={x.n} className="border border-border p-5">
          <div className="font-display text-xl text-foreground">{x.n}</div>
          <div className="mt-1 font-mono text-xs text-accent">{x.r}</div>
          <div className="mt-3 text-sm text-muted-foreground">
            <div><span className="text-foreground">Pain:</span> {x.p}</div>
            <div className="mt-1"><span className="text-foreground">Usage:</span> {x.u}</div>
          </div>
        </div>
      ))}
    </div>
  );
}

function FrTable() {
  const frs = [
    ["FR-001", "Done", "Bug ingestion (Maven path/zip + Defects4J CLI)"],
    ["FR-002", "Partial", "Fault localization (heuristics + GZoltar; JUnit5 fallback)"],
    ["FR-003", "Done", "Classical mutation operators (delete/insert/replace/…)"],
    ["FR-004", "Done", "LLM mutation operator (local Ollama / /api/v1/fix)"],
    ["FR-005", "Done", "Adaptive scheduling controller"],
    ["FR-006", "Later", "Multi-provider LLM tiers (not shipped)"],
    ["FR-007", "Later", "Conversational memory across generations"],
    ["FR-008", "Done", "Patch validation (compile + test + regression)"],
    ["FR-009", "Later", "Multi-objective patch ranking"],
    ["FR-010", "Done", "Live progress via SSE + /demo"],
  ];
  return (
    <div className="overflow-hidden border border-border">
      <table className="w-full text-sm">
        <thead className="bg-secondary font-mono text-xs uppercase text-muted-foreground">
          <tr>
            <th className="border-b border-border px-4 py-2 text-left">ID</th>
            <th className="border-b border-border px-4 py-2 text-left">Status</th>
            <th className="border-b border-border px-4 py-2 text-left">Requirement</th>
          </tr>
        </thead>
        <tbody>
          {frs.map((r) => (
            <tr key={r[0]} className="border-b border-border last:border-b-0">
              <td className="px-4 py-3 font-mono text-xs text-accent">{r[0]}</td>
              <td className="px-4 py-3 font-mono text-xs text-muted-foreground">{r[1]}</td>
              <td className="px-4 py-3 text-foreground">{r[2]}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function NfrTable() {
  const rows = [
    ["NFR-001", "Defects4J fix rate (research target)", "TBD / suite runs"],
    ["NFR-002", "Local stack boot (Compose + UI)", "≤ 30 min with docs"],
    ["NFR-003", "Auth", "JWT register/login"],
    ["NFR-004", "Engine mode default", "ENGINE_MODE=java"],
    ["NFR-005", "Stub fallback", "off unless ALLOW_ENGINE_STUB_FALLBACK"],
  ];
  return (
    <div className="overflow-hidden border border-border">
      <table className="w-full text-sm">
        <thead className="bg-secondary font-mono text-xs uppercase text-muted-foreground">
          <tr>
            <th className="border-b border-border px-4 py-2 text-left">ID</th>
            <th className="border-b border-border px-4 py-2 text-left">Requirement</th>
            <th className="border-b border-border px-4 py-2 text-left">Target / status</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r[0]} className="border-b border-border last:border-b-0">
              <td className="px-4 py-3 font-mono text-xs text-accent">{r[0]}</td>
              <td className="px-4 py-3 text-foreground">{r[1]}</td>
              <td className="px-4 py-3 font-mono text-xs text-foreground">{r[2]}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function TestingTable() {
  const rows = [
    ["Unit (Java)", "JUnit 5 (ast/fitness/ga)", "CI: hapr-ast,fitness,ga"],
    ["Unit (API)", "pytest", "auth, JWT, stub repair, /fix fallback"],
    ["Integration", "Manual / Compose", "toy path + SSE demo"],
    ["Defects4J", "hapr-defects4j CLI", "Cli-5 verified; medium suite scripted"],
  ];
  return (
    <div className="overflow-hidden border border-border">
      <table className="w-full text-sm">
        <thead className="bg-secondary font-mono text-xs uppercase text-muted-foreground">
          <tr>
            <th className="border-b border-border px-4 py-2 text-left">Category</th>
            <th className="border-b border-border px-4 py-2 text-left">Tools</th>
            <th className="border-b border-border px-4 py-2 text-left">Coverage</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r[0]} className="border-b border-border last:border-b-0">
              <td className="px-4 py-3 font-medium text-foreground">{r[0]}</td>
              <td className="px-4 py-3 font-mono text-xs text-muted-foreground">{r[1]}</td>
              <td className="px-4 py-3 text-foreground">{r[2]}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function KpiTable() {
  const rows = [
    ["Toy classical repair", "—", "Verified (return-negation)"],
    ["Defects4J Cli-5", "—", "Verified (null-check-guard)"],
    ["Proposal fix-rate target", "36.3% baseline", "Research target (not claimed achieved)"],
    ["Local job UX", "Simulated demo", "Live /demo + SSE"],
  ];
  return (
    <div className="overflow-hidden border border-border">
      <table className="w-full text-sm">
        <thead className="bg-secondary font-mono text-xs uppercase text-muted-foreground">
          <tr>
            <th className="border-b border-border px-4 py-2 text-left">KPI</th>
            <th className="border-b border-border px-4 py-2 text-left">Was</th>
            <th className="border-b border-border px-4 py-2 text-left text-accent">Now</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r[0]} className="border-b border-border last:border-b-0">
              <td className="px-4 py-3 font-medium text-foreground">{r[0]}</td>
              <td className="px-4 py-3 font-mono text-xs text-muted-foreground">{r[1]}</td>
              <td className="px-4 py-3 font-mono text-xs text-foreground">{r[2]}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function AsciiArch() {
  return (
    <pre className="overflow-x-auto rounded-sm border border-border bg-card p-4 font-mono text-[11px] leading-relaxed text-foreground">
{`┌──────────────────────────────────────────────────────────┐
│  PRESENTATION       TanStack UI · FastAPI · hapr-cli      │
├──────────────────────────────────────────────────────────┤
│  ORCHESTRATION      JWT · worker · SSE · engine client    │
├──────────────────────────────────────────────────────────┤
│  CORE ENGINE        GeneticAlgorithm · GZoltar/heuristics │
│                     Maven Surefire fitness gate           │
├──────────────────────────────────────────────────────────┤
│  MUTATION FACTORY   Classical Spoon  |  LLM Tier-1 Ollama │
├──────────────────────────────────────────────────────────┤
│  STORAGE            PostgreSQL · local filesystem         │
└──────────────────────────────────────────────────────────┘`}
    </pre>
  );
}