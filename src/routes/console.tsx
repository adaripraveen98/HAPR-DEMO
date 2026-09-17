import React, { useEffect, useState, useRef } from "react";
import { createFileRoute, Link } from "@tanstack/react-router";
import {
  login as apiLogin,
  fetchMe,
  getStoredUser,
  createRepairJob,
  streamRepairProgress,
  clearSession,
  RepairSubmission,
} from "../lib/api";
import Sidebar from "../components/console/Sidebar";
import Topbar from "../components/console/Topbar";
import MetricsRow from "../components/console/MetricsRow";
import LiveFeed from "../components/console/LiveFeed";
import PatchPanel from "../components/console/PatchPanel";
import { Console as LiveRepairConsole } from "../components/hapr/console";
import { LogIn, Loader2, Play, ArrowRight } from "lucide-react";

export const Route = createFileRoute("/console")({ component: ConsoleRoute });

function ConsoleRoute() {
  const previewMode =
    typeof window !== "undefined" &&
    new URLSearchParams(window.location.search).get("preview") === "full";
  const [user, setUser] = useState(() => getStoredUser());
  const [loadingMe, setLoadingMe] = useState(false);
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [loggingIn, setLoggingIn] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [submitting, setSubmitting] = useState(false);
  const [jobId, setJobId] = useState<string | null>(() =>
    typeof window !== "undefined" ? new URLSearchParams(window.location.search).get("jobId") : null,
  );
  const [jobRunning, setJobRunning] = useState(false);
  const [events, setEvents] = useState<Array<any>>(() =>
    previewMode
      ? [
          { event: "job.started", payload: { project: "hapr-dummy-buggy-project" } },
          { event: "generation", generation: 1, payload: { best_fitness: 0.42, tests_passing: 1, tests_total: 4 } },
          { event: "generation", generation: 2, payload: { best_fitness: 0.67, tests_passing: 2, tests_total: 4 } },
          { event: "generation", generation: 3, payload: { best_fitness: 0.84, tests_passing: 3, tests_total: 4, diff: "--- a/calculator.py\\n+++ b/calculator.py\\n@@\\n- return left / right\\n+ return 0.0 if right == 0 else left / right" } },
          { event: "file_analysis", payload: { file: "calculator.py", suspicion: 0.94 } },
          { event: "repair_found", generation: 4, payload: { diff: "--- a/calculator.py\\n+++ b/calculator.py\\n@@\\n- return total + (total * percent / 100)\\n+ return total - (total * percent / 100)" } },
        ]
      : []
  );
  const abortRef = useRef<AbortController | null>(null);
  const streamStartedRef = useRef(false);

  // Metrics derived from events
  const lastGenEvent = [...events].reverse().find((e) => e.event === "generation");
  const currentGen = lastGenEvent?.generation ?? null;
  const bestFitness = lastGenEvent?.payload?.best_fitness ?? null;
  const testsPassing = lastGenEvent?.payload?.tests_passing
    ? `${lastGenEvent.payload.tests_passing}/${lastGenEvent.payload.tests_total ?? "?"}`
    : null;
  const llmCalls = events.filter((e) => e.event === "llm_call").length || null;
  const costEvents = events.filter((e) => e.payload?.cost_usd != null);
  const totalCost = costEvents.reduce(
    (sum, e) => sum + (Number(e.payload.cost_usd) || 0),
    0
  );

  useEffect(() => {
    async function loadMe() {
      setLoadingMe(true);
      try {
        const me = await fetchMe();
        setUser(me);
      } catch {
        setUser(null);
      } finally {
        setLoadingMe(false);
      }
    }
    if (!user) loadMe();
  }, []);

  useEffect(() => {
    if (!user || !jobId || streamStartedRef.current) return;
    streamStartedRef.current = true;
    setJobRunning(true);
    const ac = new AbortController();
    abortRef.current = ac;
    void streamRepairProgress(
      jobId,
      (event) => setEvents((current) => [...current, event]),
      ac.signal,
    ).catch((err: unknown) => {
      if ((err as Error)?.name !== "AbortError") setError(err instanceof Error ? err.message : "Unable to stream repair progress");
    }).finally(() => setJobRunning(false));
  }, [jobId, user]);

  async function handleLogin(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    setLoggingIn(true);
    try {
      await apiLogin(email, password);
      const me = await fetchMe();
      setUser(me);
    } catch (err: any) {
      setError(err?.message ?? String(err));
    } finally {
      setLoggingIn(false);
    }
  }

  function handleLogout() {
    abortRef.current?.abort();
    clearSession();
    setUser(null);
    setEvents([]);
    setJobId(null);
    setJobRunning(false);
  }

  function handleConsoleReset() {
    abortRef.current?.abort();
    setEvents([]);
    setJobId(null);
    setJobRunning(false);
    setError(null);
    streamStartedRef.current = false;
  }

  async function handleCreateJob(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    const form = new FormData(e.target as HTMLFormElement);
    const submission: RepairSubmission = {
      failing_tests: JSON.parse(
        (form.get("failing_tests") as string) || "[]"
      ),
      population_size: Number(form.get("population_size") || 16),
      max_generations: Number(form.get("max_generations") || 20),
      llm_strategy: String(form.get("llm_strategy") || "reasoning"),
      max_cost_usd: Number(form.get("max_cost_usd") || 1.0),
      language: String(form.get("language") || "auto"),
    };

    try {
      const created = await createRepairJob(submission);
      setJobId(created.job_id);
      setJobRunning(true);
      setEvents([]);

      // Start streaming
      abortRef.current?.abort();
      const ac = new AbortController();
      abortRef.current = ac;
      await streamRepairProgress(
        created.job_id,
        (ev) => {
          setEvents((s) => [...s, ev]);
        },
        ac.signal
      );
      setJobRunning(false);
    } catch (err: any) {
      if (err?.name !== "AbortError") {
        setError(err?.message ?? String(err));
      }
      setJobRunning(false);
    } finally {
      setSubmitting(false);
    }
  }

  async function handleStartFromConsole() {
    const submission: RepairSubmission = {
      project_name: "hapr-dummy-buggy-project",
      project_path: "/app/storage/dummy-buggy-project",
      bug_description:
        "Repair the intentionally buggy calculator functions and make all pytest tests pass.",
      failing_tests: [
        "tests/test_calculator.py::test_safe_divide_zero_returns_zero",
        "tests/test_calculator.py::test_discount_reduces_total",
        "tests/test_calculator.py::test_cart_summary_counts_items_and_total",
        "tests/test_calculator.py::test_empty_cart_summary",
      ],
      population_size: 10,
      max_generations: 5,
      llm_strategy: "classical",
      max_cost_usd: 2.5,
      language: "python",
    };
    setError(null);
    setSubmitting(true);
    try {
      const created = await createRepairJob(submission);
      setJobId(created.job_id);
      setJobRunning(true);
      setEvents([]);
      abortRef.current?.abort();
      const ac = new AbortController();
      abortRef.current = ac;
      await streamRepairProgress(created.job_id, (event) => setEvents((current) => [...current, event]), ac.signal);
      setJobRunning(false);
    } catch (err: any) {
      if (err?.name !== "AbortError") setError(err?.message ?? String(err));
      setJobRunning(false);
    } finally {
      setSubmitting(false);
    }
  }

  // ─── Login Screen ────────────────────────────────────────────
  if (!user && !loadingMe) {
    return (
      <div className="dashboard-ui min-h-screen bg-background flex items-center justify-center relative overflow-hidden">
        {/* Ambient glow */}
        <div className="absolute top-[-20%] left-[-10%] w-[50%] h-[50%] bg-primary/10 rounded-full blur-[150px] pointer-events-none" />
        <div className="absolute bottom-[-20%] right-[-10%] w-[40%] h-[40%] bg-orange-600/5 rounded-full blur-[120px] pointer-events-none" />

        <div className="relative z-10 w-full max-w-md px-6">
          {/* Brand */}
          <div className="text-center mb-8">
            <Link to="/" className="inline-flex items-center gap-2 mb-6 group">
              <div className="w-10 h-10 rounded-xl bg-primary flex items-center justify-center text-black font-bold group-hover:scale-105 transition-transform">
                H
              </div>
              <span className="font-mono text-sm font-semibold text-white">
                HAPR Engine
              </span>
            </Link>
            <h2 className="text-2xl font-semibold text-white mt-4">
              Welcome back
            </h2>
            <p className="text-sm text-gray-500 mt-1">
              Sign in to access the Repair Console
            </p>
          </div>

          {/* Login Card */}
          <form
            onSubmit={handleLogin}
            className="bg-[#111]/80 backdrop-blur-xl border border-white/[0.06] rounded-2xl p-6 flex flex-col gap-5"
          >
            <div className="flex flex-col gap-1.5">
              <label className="text-xs font-medium text-gray-400">
                Email
              </label>
              <input
                type="email"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                placeholder="admin@local.hapr"
                className="w-full h-10 px-3 rounded-lg bg-[#0a0a0a] border border-white/[0.08] text-sm text-white placeholder:text-gray-600 focus:outline-none focus:border-primary/50 focus:ring-1 focus:ring-primary/25 transition-all"
              />
            </div>
            <div className="flex flex-col gap-1.5">
              <label className="text-xs font-medium text-gray-400">
                Password
              </label>
              <input
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="••••••••"
                className="w-full h-10 px-3 rounded-lg bg-[#0a0a0a] border border-white/[0.08] text-sm text-white placeholder:text-gray-600 focus:outline-none focus:border-primary/50 focus:ring-1 focus:ring-primary/25 transition-all"
              />
            </div>

            {error && (
              <div className="text-xs text-red-400 bg-red-500/10 border border-red-500/20 rounded-lg px-3 py-2">
                {error}
              </div>
            )}

            <button
              type="submit"
              disabled={loggingIn}
              className="w-full h-10 flex items-center justify-center gap-2 rounded-lg bg-primary text-black text-sm font-semibold hover:bg-orange-500 disabled:opacity-50 disabled:cursor-not-allowed transition-all shadow-[0_0_15px_rgba(255,122,0,0.2)]"
            >
              {loggingIn ? (
                <Loader2 className="w-4 h-4 animate-spin" />
              ) : (
                <>
                  Sign In
                  <ArrowRight className="w-4 h-4" />
                </>
              )}
            </button>

            <div className="text-center text-[11px] text-gray-600">
              Dev credentials:{" "}
              <code className="text-gray-400">admin@local.hapr / admin1234</code>
            </div>
          </form>
        </div>
      </div>
    );
  }

  // ─── Loading state ───────────────────────────────────────────
  if (loadingMe) {
    return (
      <div className="dashboard-ui min-h-screen bg-background flex items-center justify-center">
        <Loader2 className="w-6 h-6 text-primary animate-spin" />
      </div>
    );
  }

  if (user) {
    return (
      <div className="dashboard-ui">
        <LiveRepairConsole
          events={events}
          jobId={jobId}
          jobRunning={jobRunning || submitting}
          onStart={handleStartFromConsole}
          onReset={handleConsoleReset}
        />
        {error && <div className="fixed bottom-4 left-4 z-[60] rounded-lg border border-red-400/30 bg-red-950/90 px-4 py-3 font-mono text-xs text-red-200">{error}</div>}
      </div>
    );
  }

  // ─── Authenticated Dashboard ─────────────────────────────────
  return (
    <div className="dashboard-ui min-h-screen bg-background text-white">
      <Sidebar />
      <Topbar
        userEmail={user?.email}
        onLogout={handleLogout}
        jobId={jobId}
        jobRunning={jobRunning}
      />

      {/* Main content — shifted right to clear fixed sidebar, shifted down to clear topbar */}
      <div className="md:ml-[260px] pt-14">
        <div className="max-w-[1200px] mx-auto px-6 py-6 flex flex-col gap-6">
          {/* Metrics */}
          <MetricsRow
            generation={currentGen}
            bestFitness={bestFitness}
            testsPassing={testsPassing}
            llmCalls={llmCalls}
            estimatedCost={totalCost > 0 ? `$${totalCost.toFixed(2)}` : null}
          />

          {/* Job Form + Live Feed + Patch Panel */}
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
            {/* Left Column: Job form + Live feed */}
            <div className="lg:col-span-8 flex flex-col gap-6">
              {/* New Repair Job Card */}
              <div className="bg-[#111] border border-white/[0.06] rounded-xl overflow-hidden">
                <div className="bg-[#0e0e0e] border-b border-white/[0.06] px-5 py-3 flex items-center justify-between">
                  <h3 className="text-sm font-semibold text-white">
                    New Repair Job
                  </h3>
                  {submitting && (
                    <Loader2 className="w-4 h-4 text-primary animate-spin" />
                  )}
                </div>
                <form
                  onSubmit={handleCreateJob}
                  className="p-5 flex flex-col gap-4"
                >
                  <div className="flex flex-col gap-1.5">
                    <label className="text-xs font-medium text-gray-400">
                      Failing tests (JSON array)
                    </label>
                    <input
                      name="failing_tests"
                      defaultValue='["com.example.MathUtilsTest::testAdd"]'
                      className="w-full h-10 px-3 rounded-lg bg-[#0a0a0a] border border-white/[0.08] text-sm text-white font-mono placeholder:text-gray-600 focus:outline-none focus:border-primary/50 focus:ring-1 focus:ring-primary/25 transition-all"
                    />
                  </div>
                  <div className="grid grid-cols-2 gap-4">
                    <div className="flex flex-col gap-1.5">
                      <label className="text-xs font-medium text-gray-400">
                        Population size
                      </label>
                      <input
                        name="population_size"
                        defaultValue="16"
                        type="number"
                        className="w-full h-10 px-3 rounded-lg bg-[#0a0a0a] border border-white/[0.08] text-sm text-white font-mono focus:outline-none focus:border-primary/50 focus:ring-1 focus:ring-primary/25 transition-all"
                      />
                    </div>
                    <div className="flex flex-col gap-1.5">
                      <label className="text-xs font-medium text-gray-400">
                        Max generations
                      </label>
                      <input
                        name="max_generations"
                        defaultValue="20"
                        type="number"
                        className="w-full h-10 px-3 rounded-lg bg-[#0a0a0a] border border-white/[0.08] text-sm text-white font-mono focus:outline-none focus:border-primary/50 focus:ring-1 focus:ring-primary/25 transition-all"
                      />
                    </div>
                  </div>
                  <div className="grid grid-cols-3 gap-4">
                    <div className="flex flex-col gap-1.5">
                      <label className="text-xs font-medium text-gray-400">
                        Target Language
                      </label>
                      <select
                        name="language"
                        defaultValue="auto"
                        className="w-full h-10 px-3 rounded-lg bg-[#0a0a0a] border border-white/[0.08] text-sm text-white focus:outline-none focus:border-primary/50 focus:ring-1 focus:ring-primary/25 transition-all appearance-none"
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
                    </div>
                    <div className="flex flex-col gap-1.5">
                      <label className="text-xs font-medium text-gray-400">
                        LLM Strategy
                      </label>
                      <select
                        name="llm_strategy"
                        defaultValue="reasoning"
                        className="w-full h-10 px-3 rounded-lg bg-[#0a0a0a] border border-white/[0.08] text-sm text-white focus:outline-none focus:border-primary/50 focus:ring-1 focus:ring-primary/25 transition-all appearance-none"
                      >
                        <option value="reasoning">Reasoning</option>
                        <option value="standard">Standard</option>
                        <option value="classical">Classical Only</option>
                      </select>
                    </div>
                    <div className="flex flex-col gap-1.5">
                      <label className="text-xs font-medium text-gray-400">
                        Max cost (USD)
                      </label>
                      <input
                        name="max_cost_usd"
                        defaultValue="2.5"
                        type="number"
                        step="0.1"
                        className="w-full h-10 px-3 rounded-lg bg-[#0a0a0a] border border-white/[0.08] text-sm text-white font-mono focus:outline-none focus:border-primary/50 focus:ring-1 focus:ring-primary/25 transition-all"
                      />
                    </div>
                  </div>

                  {error && (
                    <div className="text-xs text-red-400 bg-red-500/10 border border-red-500/20 rounded-lg px-3 py-2">
                      {error}
                    </div>
                  )}

                  <button
                    type="submit"
                    disabled={submitting}
                    className="self-start flex items-center gap-2 px-5 py-2.5 rounded-lg bg-primary text-black text-sm font-semibold hover:bg-orange-500 disabled:opacity-50 disabled:cursor-not-allowed transition-all shadow-[0_0_12px_rgba(255,122,0,0.2)]"
                  >
                    {submitting ? (
                      <>
                        <Loader2 className="w-4 h-4 animate-spin" />
                        Running…
                      </>
                    ) : (
                      <>
                        <Play className="w-4 h-4" />
                        Start Repair
                      </>
                    )}
                  </button>
                </form>
              </div>

              {/* Live Feed */}
              <LiveFeed events={events} />
            </div>

            {/* Right Column: Patch Panel */}
            <div className="lg:col-span-4">
              <PatchPanel events={events} jobId={jobId} />
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
