import React, { useEffect, useState } from "react";
import { createFileRoute } from "@tanstack/react-router";
import Sidebar from "../components/console/Sidebar";
import Topbar from "../components/console/Topbar";
import DiffViewer from "../components/console/DiffViewer";
import { getRepairJob } from "../lib/api";

export const Route = createFileRoute("/bug")({ component: BugDetailPage });

export default function BugDetailPage() {
  const [jobId, setJobId] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [data, setData] = useState<any | null>(null);

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const id = params.get("jobId");
    if (!id) return;
    setJobId(id);
    setLoading(true);
    getRepairJob(id)
      .then((r) => setData(r))
      .catch((e) => setError(e?.message ?? String(e)))
      .finally(() => setLoading(false));
  }, []);

  return (
    <div className="dashboard-ui min-h-screen bg-background text-on-surface font-body-md">
      <Sidebar />
      <Topbar />
      <main className="ml-0 md:ml-[280px] p-6">
        <h2 className="text-2xl mb-3">Bug / Repair Result</h2>
        {!jobId && <div className="text-sm text-on-surface-variant">No job selected. Open a job from the <a href="/jobs">Job History</a>.</div>}
        {loading && <div className="text-sm text-on-surface-variant">Loading job…</div>}
        {error && <div className="text-sm text-red-400">{error}</div>}
        {data && (
          <div className="grid md:grid-cols-3 gap-6">
            <div className="md:col-span-2 border border-outline-variant rounded p-4">
              <div className="font-mono text-sm text-on-surface-variant">Patch Summary</div>
              {data.job.result_diff ? (
                <div className="mt-2">
                  <DiffViewer diff={data.job.result_diff} />
                </div>
              ) : (
                <div className="mt-2 text-sm text-on-surface-variant">(no diff)</div>
              )}
              {data.patches && data.patches.length > 0 && (
                <div className="mt-4">
                  <h3 className="font-medium">Patches</h3>
                  <ul className="mt-2 space-y-2">
                    {data.patches.map((p: any, idx: number) => (
                      <li key={idx} className="border border-border p-2 rounded">
                        <div className="text-sm font-mono">Generation {p.generation} · Fitness {p.fitness}</div>
                        <div className="mt-2"><DiffViewer diff={p.diff ?? ""} /></div>
                      </li>
                    ))}
                  </ul>
                </div>
              )}
            </div>
            <aside className="border border-outline-variant rounded p-4">
              <div className="text-sm">Job ID: {jobId}</div>
              <div className="text-sm mt-2">Status: {data.job.status}</div>
              <div className="mt-4"><button className="px-3 py-2 bg-primary text-on-primary rounded">Download Patch</button></div>
            </aside>
          </div>
        )}
      </main>
    </div>
  );
}
