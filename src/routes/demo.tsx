import { createFileRoute, Link } from "@tanstack/react-router";
import { useEffect, useMemo, useRef, useState, type ComponentType } from "react";
import { Play, RotateCcw, TerminalSquare, DollarSign, Timer, Zap } from "lucide-react";
import {
  clearSession,
  createRepairJob,
  getRepairJob,
  getStoredUser,
  getToken,
  streamRepairProgress,
  type AuthUser,
  type SseEvent,
} from "../lib/api";

export const Route = createFileRoute("/demo")({
  head: () => ({
    meta: [
      { title: "HAPR Demo — Live Repair Dashboard" },
      {
        name: "description",
        content:
          "Submit a real repair job to the HAPR API and watch generations stream over SSE.",
      },
      { property: "og:title", content: "HAPR Repair Dashboard" },
    ],
  }),
  component: DemoPage,
});

type Op = "classical" | "llm" | "identity" | "other";

type Gen = {
  gen: number;
  fitness: number;
  op: Op;
  tests: string;
  cost: number;
  plateau?: boolean;
  note?: string;
  diff?: string;
};

const OP_LABEL: Record<Op, { label: string; color: string }> = {
  classical: { label: "classical", color: "text-muted-foreground" },
  llm: { label: "llm · tier1", color: "text-chart-2" },
  identity: { label: "identity", color: "text-muted-foreground" },
  other: { label: "other", color: "text-muted-foreground" },
};

const PRESETS = [
  {
    id: "toy-path",
    label: "Toy buggy (Compose path) — known solvable",
    project_name: "toy-buggy-project",
    project_path: "/app/storage/toy-buggy-project",
    failing_tests: "com.hapr.toy.MathUtilsTest#absNegative",
    bug_description: "MathUtils.abs(int) returns wrong sign for negatives.",
    llm_strategy: "adaptive",
    population_size: 10,
    max_generations: 5,
  },
];

function mapOperator(raw: string | undefined): Op {
  const s = (raw ?? "").toLowerCase();
  if (!s || s === "identity") return "identity";
  if (s.includes("llm")) return "llm";
  if (s.includes("classical") || s.includes("null-check") || s.includes("return") || s.includes("delete") || s.includes("replace")) {
    return "classical";
  }
  return "other";
}

function DemoPage() {
  const [user, setUser] = useState<AuthUser | null>(null);
  const [presetId, setPresetId] = useState(PRESETS[0].id);
  const [projectName, setProjectName] = useState(PRESETS[0].project_name);
  const [projectPath, setProjectPath] = useState(PRESETS[0].project_path);
  const [failingTests, setFailingTests] = useState(PRESETS[0].failing_tests);
  const [bugDescription, setBugDescription] = useState(PRESETS[0].bug_description);
  const [llmStrategy, setLlmStrategy] = useState(PRESETS[0].llm_strategy);
  const [population, setPopulation] = useState(PRESETS[0].population_size);
  const [maxGens, setMaxGens] = useState(PRESETS[0].max_generations);
  const [language, setLanguage] = useState("auto");
  const [zipFile, setZipFile] = useState<File | null>(null);

  const [running, setRunning] = useState(false);
  const [jobId, setJobId] = useState<string | null>(null);
  const [status, setStatus] = useState<"idle" | "running" | "completed" | "failed">("idle");
  const [gens, setGens] = useState<Gen[]>([]);
  const [finalDiff, setFinalDiff] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const abortRef = useRef<AbortController | null>(null);

  useEffect(() => {
    setUser(getStoredUser());
  }, []);

  useEffect(() => {
    const p = PRESETS.find((x) => x.id === presetId);
    if (!p) return;
    setProjectName(p.project_name);
    setProjectPath(p.project_path);
    setFailingTests(p.failing_tests);
    setBugDescription(p.bug_description);
    setLlmStrategy(p.llm_strategy);
    setPopulation(p.population_size);
    setMaxGens(p.max_generations);
  }, [presetId]);

  const totalCost = useMemo(() => gens.reduce((a, g) => a + g.cost, 0), [gens]);
  const llmCalls = useMemo(() => gens.filter((g) => g.op === "llm").length, [gens]);
  const fixed = status === "completed" && (gens.some((g) => g.fitness >= 0.999) || Boolean(finalDiff));

  const reset = () => {
    abortRef.current?.abort();
    abortRef.current = null;
    setRunning(false);
    setJobId(null);
    setStatus("idle");
    setGens([]);
    setFinalDiff(null);
    setError(null);
  };

  const onLogout = () => {
    clearSession();
    setUser(null);
    reset();
  };

  const appendFromEvent = (ev: SseEvent) => {
    if (ev.event === "generation.completed") {
      const payload = ev.payload ?? {};
      const fitness = Number(payload.fitness ?? 0);
      const operator = String(payload.operator ?? "identity");
      const gen = Number(ev.generation ?? payload.generation ?? gens.length + 1);
      setGens((prev) => {
        const next: Gen = {
          gen,
          fitness,
          op: mapOperator(operator),
          tests: String(payload.summary ?? "").includes("passing=")
            ? String(payload.summary).match(/passing=\d+\/\d+/)?.[0]?.replace("passing=", "") ?? "—"
            : "—",
          cost: Number(payload.cost_usd ?? 0),
          note: String(payload.summary ?? operator),
          diff: typeof payload.diff === "string" ? payload.diff : undefined,
        };
        const without = prev.filter((g) => g.gen !== gen);
        return [...without, next].sort((a, b) => a.gen - b.gen);
      });
    }
    if (ev.event === "job.completed") {
      setStatus("completed");
      setRunning(false);
      const payload = ev.payload ?? {};
      if (typeof payload.result_diff === "string") setFinalDiff(payload.result_diff);
      else if (typeof payload.diff === "string") setFinalDiff(payload.diff);
    }
    if (ev.event === "job.failed") {
      setStatus("failed");
      setRunning(false);
      setError(String(ev.payload?.error ?? "Job failed"));
    }
  };

  const runRepair = async () => {
    if (!getToken()) {
      setError("Sign in first.");
      return;
    }
    reset();
    setRunning(true);
    setStatus("running");
    setError(null);

    const tests = failingTests
      .split(/[\n,]+/)
      .map((t) => t.trim())
      .filter(Boolean);

    try {
      const created = await createRepairJob(
        {
          project_name: projectName,
          project_path: zipFile ? undefined : projectPath || undefined,
          failing_tests: tests,
          population_size: population,
          max_generations: maxGens,
          llm_strategy: llmStrategy,
          max_cost_usd: 2.5,
          bug_description: bugDescription,
          language: language,
        },
        zipFile,
      );
      window.location.assign(`/console?jobId=${encodeURIComponent(created.job_id)}`);
    } catch (err) {
      if ((err as Error).name === "AbortError") return;
      setStatus("failed");
      setError(err instanceof Error ? err.message : "Repair failed");
    } finally {
      setRunning(false);
    }
  };

  if (!user) {
    return (
      <div className="mx-auto max-w-xl px-6 py-16">
        <div className="label">Live repair</div>
        <h1 className="mt-2 font-display text-5xl text-foreground">Repair Dashboard</h1>
        <p className="mt-3 text-muted-foreground">
          Sign in to submit a real job to the orchestration API and stream generation events.
        </p>
        <div className="mt-8 flex gap-3">
          <Link
            to="/login"
            className="rounded-sm bg-primary px-4 py-2.5 text-sm font-medium text-primary-foreground hover:bg-accent"
          >
            Sign in
          </Link>
          <Link
            to="/register"
            className="rounded-sm border border-border px-4 py-2.5 text-sm text-foreground hover:border-accent"
          >
            Register
          </Link>
        </div>
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-6xl px-6 py-12">
      <header className="mb-8 flex flex-wrap items-end justify-between gap-4">
        <div>
          <div className="label">Live API · SSE</div>
          <h1 className="mt-2 font-display text-5xl text-foreground sm:text-6xl">
            Repair Dashboard
          </h1>
          <p className="mt-3 max-w-2xl text-muted-foreground">
            Submit a Maven project path (visible to the engine container) or a zip. Generations
            stream from <span className="font-mono text-xs">/api/v1/repair/…/progress</span>.
          </p>
        </div>
        <div className="text-right font-mono text-xs text-muted-foreground">
          <div>{user.email}</div>
          <button type="button" onClick={onLogout} className="mt-1 text-accent hover:underline">
            Sign out
          </button>
        </div>
      </header>

      <div className="grid gap-6 lg:grid-cols-[380px_1fr]">
        <aside className="space-y-4">
          <div className="border border-border">
            <div className="border-b border-border bg-secondary px-4 py-2 font-mono text-xs uppercase tracking-wider text-muted-foreground">
              Preset
            </div>
            <div className="divide-y divide-border">
              {PRESETS.map((p) => (
                <button
                  key={p.id}
                  type="button"
                  onClick={() => setPresetId(p.id)}
                  className={`block w-full px-4 py-3 text-left text-sm ${
                    presetId === p.id ? "bg-accent/10" : "hover:bg-secondary/50"
                  }`}
                >
                  <div className="font-mono text-foreground">{p.label}</div>
                  <div className="mt-1 text-xs text-muted-foreground">{p.project_path}</div>
                </button>
              ))}
            </div>
          </div>

          <div className="space-y-3 border border-border p-4">
            <Field label="Project name" value={projectName} onChange={setProjectName} />
            <Field
              label="Project path (engine-visible)"
              value={projectPath}
              onChange={setProjectPath}
              mono
            />
            <label className="block cursor-pointer space-y-2 rounded-sm border border-dashed border-accent/50 bg-accent/5 p-3 hover:bg-accent/10">
              <span className="label text-accent">Upload project ZIP</span>
              <span className="block text-xs text-muted-foreground">Choose a zipped project when its folder is not mounted into Docker.</span>
              <input
                type="file"
                accept=".zip"
                onChange={(e) => setZipFile(e.target.files?.[0] ?? null)}
                className="w-full cursor-pointer font-mono text-xs text-muted-foreground"
              />
              {zipFile && <span className="block truncate font-mono text-xs text-foreground">Selected: {zipFile.name}</span>}
            </label>
            <label className="block space-y-1.5">
              <span className="label">Failing tests (comma / newline)</span>
              <textarea
                value={failingTests}
                onChange={(e) => setFailingTests(e.target.value)}
                rows={2}
                className="w-full border border-border bg-background px-3 py-2 font-mono text-xs outline-none focus:border-accent"
              />
            </label>
            <label className="block space-y-1.5">
              <span className="label">Bug description</span>
              <textarea
                value={bugDescription}
                onChange={(e) => setBugDescription(e.target.value)}
                rows={2}
                className="w-full border border-border bg-background px-3 py-2 text-sm outline-none focus:border-accent"
              />
            </label>
            <div className="grid grid-cols-2 gap-2">
              <Field
                label="Population"
                value={String(population)}
                onChange={(v) => setPopulation(Number(v) || 10)}
                mono
              />
              <Field
                label="Max gens"
                value={String(maxGens)}
                onChange={(v) => setMaxGens(Number(v) || 5)}
                mono
              />
            </div>
            <label className="block space-y-1.5">
              <span className="label">Target Language</span>
              <select
                value={language}
                onChange={(e) => setLanguage(e.target.value)}
                className="w-full border border-border bg-background px-3 py-2 font-mono text-xs outline-none focus:border-accent"
              >
                <option value="auto">Auto-Detect</option>
                <option value="java">Java</option>
                <option value="javascript">JavaScript</option>
                <option value="python">Python</option>
                <option value="typescript">TypeScript</option>
                <option value="csharp">C#</option>
                <option value="go">Go</option>
                <option value="rust">Rust</option>
                <option value="cpp">C/C++</option>
              </select>
            </label>
            <label className="block space-y-1.5">
              <span className="label">LLM strategy</span>
              <select
                value={llmStrategy}
                onChange={(e) => setLlmStrategy(e.target.value)}
                className="w-full border border-border bg-background px-3 py-2 font-mono text-xs outline-none focus:border-accent"
              >
                <option value="classical">classical (0)</option>
                <option value="adaptive">adaptive</option>
                <option value="0.25">fixed 0.25</option>
              </select>
            </label>
          </div>

          <div className="flex gap-2">
            <button
              type="button"
              disabled={running}
              onClick={() => void runRepair()}
              className="flex-1 inline-flex items-center justify-center gap-2 rounded-sm bg-primary px-4 py-2.5 text-sm font-medium text-primary-foreground hover:bg-accent disabled:opacity-50"
            >
              <Play className="h-4 w-4" />
              {running ? "Running…" : "Run repair"}
            </button>
            <button
              type="button"
              onClick={reset}
              className="inline-flex items-center justify-center gap-2 rounded-sm border border-border px-4 py-2.5 text-sm hover:border-accent"
            >
              <RotateCcw className="h-4 w-4" />
              Reset
            </button>
          </div>
          {error && <p className="text-sm text-destructive">{error}</p>}
          {jobId && (
            <p className="font-mono text-[11px] text-muted-foreground">job {jobId}</p>
          )}
        </aside>

        <section className="space-y-6">
          <div className="grid grid-cols-4 divide-x divide-border border border-border">
            <StatBox icon={Zap} k="Generation" v={`${gens.length} / ${maxGens}`} />
            <StatBox icon={TerminalSquare} k="LLM calls" v={String(llmCalls)} />
            <StatBox icon={DollarSign} k="Cost" v={`$${totalCost.toFixed(3)}`} />
            <StatBox
              icon={Timer}
              k="Status"
              v={running ? "…" : status === "idle" ? "—" : status}
            />
          </div>

          <div className="border border-border">
            <div className="flex items-center justify-between border-b border-border bg-secondary px-4 py-2">
              <div className="font-mono text-xs text-muted-foreground">
                trace · {projectName}
              </div>
              <div className="flex items-center gap-2 font-mono text-[10px] uppercase tracking-widest">
                <span
                  className={`inline-block h-1.5 w-1.5 rounded-full ${
                    running
                      ? "animate-pulse bg-accent"
                      : fixed
                        ? "bg-moss"
                        : "bg-muted-foreground/40"
                  }`}
                />
                {running ? "running" : fixed ? "fixed" : status}
              </div>
            </div>
            <div className="max-h-[420px] overflow-y-auto p-4 font-mono text-[12px] leading-relaxed">
              <div className="text-muted-foreground">
                &gt; HAPR.repair(strategy=&quot;{llmStrategy}&quot;)
              </div>
              <div className="mt-3 space-y-1.5">
                {gens.map((g) => (
                  <TraceLine key={g.gen} g={g} />
                ))}
                {running && (
                  <div className="animate-pulse text-muted-foreground">▮ evaluating fitness…</div>
                )}
              </div>
            </div>
          </div>

          <div className="grid gap-4 md:grid-cols-2">
            <div className="border border-border p-4">
              <div className="label mb-3">Operator mix</div>
              <OperatorMix gens={gens} />
            </div>
            <div className="border border-border p-4">
              <div className="label mb-3">Fitness over time</div>
              <FitnessSparkline gens={gens} />
            </div>
          </div>

          {finalDiff && (
            <div className="border border-border">
              <div className="border-b border-border bg-secondary px-4 py-2 font-mono text-xs uppercase tracking-wider text-muted-foreground">
                Result diff
              </div>
              <pre className="overflow-x-auto p-4 font-mono text-[12px] leading-relaxed text-foreground">
                {finalDiff}
              </pre>
            </div>
          )}
        </section>
      </div>
    </div>
  );
}

function Field({
  label,
  value,
  onChange,
  mono,
}: {
  label: string;
  value: string;
  onChange: (v: string) => void;
  mono?: boolean;
}) {
  return (
    <label className="block space-y-1.5">
      <span className="label">{label}</span>
      <input
        value={value}
        onChange={(e) => onChange(e.target.value)}
        className={`w-full border border-border bg-background px-3 py-2 text-sm outline-none focus:border-accent ${
          mono ? "font-mono text-xs" : ""
        }`}
      />
    </label>
  );
}

function StatBox({
  icon: Icon,
  k,
  v,
}: {
  icon: ComponentType<{ className?: string }>;
  k: string;
  v: string;
}) {
  return (
    <div className="px-4 py-4">
      <div className="flex items-center gap-2">
        <Icon className="h-3.5 w-3.5 text-accent" />
        <span className="label text-[9px]">{k}</span>
      </div>
      <div className="mt-2 font-display text-2xl text-foreground">{v}</div>
    </div>
  );
}

function TraceLine({ g }: { g: Gen }) {
  const op = OP_LABEL[g.op];
  return (
    <div className="flex flex-wrap items-baseline gap-x-3 text-foreground">
      <span className="text-muted-foreground">[gen {String(g.gen).padStart(2, "0")}]</span>
      <span>
        fitness <span className="text-accent">{g.fitness.toFixed(2)}</span>
      </span>
      <span className={op.color}>ops: {op.label}</span>
      <span className="text-muted-foreground">tests {g.tests}</span>
      {g.cost > 0 && <span className="text-muted-foreground">${g.cost.toFixed(3)}</span>}
      {g.note && <span className="text-muted-foreground">· {g.note}</span>}
    </div>
  );
}

function OperatorMix({ gens }: { gens: Gen[] }) {
  if (gens.length === 0) {
    return <div className="text-xs text-muted-foreground">No data yet — run repair.</div>;
  }
  const counts: Record<Op, number> = { classical: 0, llm: 0, identity: 0, other: 0 };
  gens.forEach((g) => {
    counts[g.op] += 1;
  });
  const total = gens.length;
  return (
    <div className="space-y-2">
      {(Object.keys(counts) as Op[])
        .filter((k) => counts[k] > 0)
        .map((k) => {
          const pct = (counts[k] / total) * 100;
          return (
            <div key={k}>
              <div className="flex items-center justify-between font-mono text-[11px]">
                <span className={OP_LABEL[k].color}>{OP_LABEL[k].label}</span>
                <span className="text-muted-foreground">{counts[k]}</span>
              </div>
              <div className="mt-1 h-1.5 w-full bg-secondary">
                <div className="h-full bg-accent" style={{ width: `${pct}%` }} />
              </div>
            </div>
          );
        })}
    </div>
  );
}

function FitnessSparkline({ gens }: { gens: Gen[] }) {
  if (gens.length === 0) {
    return <div className="text-xs text-muted-foreground">No data yet — run repair.</div>;
  }
  const w = 300;
  const h = 80;
  const pts = gens.map((g, i) => {
    const x = gens.length === 1 ? w / 2 : (i / (gens.length - 1)) * (w - 8) + 4;
    const y = h - g.fitness * (h - 8) - 4;
    return { x, y, g };
  });
  const path = pts.map((p, i) => `${i === 0 ? "M" : "L"} ${p.x} ${p.y}`).join(" ");
  return (
    <svg viewBox={`0 0 ${w} ${h}`} className="w-full text-accent">
      <line x1="0" y1={h - 4} x2={w} y2={h - 4} className="stroke-border" strokeWidth={1} />
      <path d={path} fill="none" stroke="currentColor" strokeWidth={1.5} />
      {pts.map((p) => (
        <circle
          key={p.g.gen}
          cx={p.x}
          cy={p.y}
          r={p.g.fitness >= 0.999 ? 4 : 2.5}
          className={p.g.fitness >= 0.999 ? "fill-accent" : "fill-foreground"}
        />
      ))}
    </svg>
  );
}
