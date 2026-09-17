import React, { useEffect, useState } from "react";
import { createFileRoute } from "@tanstack/react-router";
import Sidebar from "../components/console/Sidebar";
import Topbar from "../components/console/Topbar";
import { listRepairJobs, type RepairJobSummary } from "../lib/api";

export const Route = createFileRoute("/jobs")({ component: JobsPage });

export default function JobsPage() {
  const [jobs, setJobs] = useState<RepairJobSummary[] | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let mounted = true;
    setLoading(true);
    listRepairJobs()
      .then((r) => {
        if (!mounted) return;
        setJobs(r);
      })
      .catch((err) => {
        if (!mounted) return;
        setError(err?.message ?? String(err));
      })
      .finally(() => {
        if (!mounted) return;
        setLoading(false);
      });
    return () => {
      mounted = false;
    };
  }, []);

  return (
    <div className="dashboard-ui min-h-screen bg-background text-on-surface font-body-md">
      <Sidebar />
      <Topbar />
      <main className="ml-0 md:ml-[280px] p-6">
        <h2 className="text-2xl mb-4">Job History</h2>
        {loading && <div className="text-sm text-on-surface-variant">Loading jobs…</div>}
        {error && <div className="text-sm text-red-400">{error}</div>}
        <div className="space-y-3">
          {(jobs ?? []).map((j) => (
            <div key={j.job_id} className="border border-outline-variant rounded p-4 flex items-center justify-between">
              <div>
                <div className="font-medium">{j.title ?? j.project_id ?? j.job_id}</div>
                <div className="text-sm text-on-surface-variant">{j.job_id} · {j.status ?? "unknown"}</div>
              </div>
              <div>
                <a className="px-3 py-2 bg-primary text-on-primary rounded" href={`/bug?jobId=${encodeURIComponent(j.job_id)}`}>View</a>
              </div>
            </div>
          ))}
        </div>
      </main>
    </div>
  );
}
