import React, { useState } from "react";
import { createFileRoute } from "@tanstack/react-router";
import Sidebar from "../components/console/Sidebar";
import Topbar from "../components/console/Topbar";
import { login } from "../lib/api";

export const Route = createFileRoute("/auth")({ component: AuthPage });

export default function AuthPage() {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);
    setLoading(true);
    try {
      await login(email, password);
      window.location.href = "/console";
    } catch (err: any) {
      setError(err?.message ?? String(err));
    } finally {
      setLoading(false);
    }
  }

  return (
    <div className="dashboard-ui min-h-screen bg-background text-on-surface font-body-md flex flex-col">
      <Sidebar />
      <Topbar />
      <main className="flex-grow flex flex-col items-center justify-center p-margin relative z-10 w-full max-w-container-max mx-auto ml-0 md:ml-[280px]">
        <div className="w-full max-w-[420px] flex flex-col gap-8">
          <div className="text-center flex flex-col items-center gap-2 mb-4">
            <div className="flex items-center gap-2">
              <span className="material-symbols-outlined text-primary" style={{ fontSize: 32 }}>terminal</span>
              <h1 className="font-headline-lg text-headline-lg font-black tracking-tighter text-primary">HAPR</h1>
            </div>
            <p className="font-body-md text-body-md text-on-surface-variant">Automated Systems Engine</p>
          </div>

          <div className="bg-surface-container border border-outline-variant rounded-lg p-8 shadow-2xl backdrop-blur-md bg-opacity-90">
            <h2 className="font-headline-md text-headline-md text-on-surface mb-6">Console Access</h2>
            <form className="flex flex-col gap-6" onSubmit={handleSubmit}>
              <div className="flex flex-col gap-2">
                <label className="font-label-caps text-label-caps text-on-surface-variant" htmlFor="email">System ID / Email</label>
                <div className="relative">
                  <input id="email" placeholder="admin@hapr.sys" required type="email" className="w-full rounded border px-3 py-2 bg-transparent" value={email} onChange={(e) => setEmail(e.target.value)} />
                </div>
              </div>
              <div className="flex flex-col gap-2">
                <label className="font-label-caps text-label-caps text-on-surface-variant" htmlFor="password">Access Key</label>
                <div className="relative">
                  <input id="password" placeholder="••••••••" required type="password" className="w-full rounded border px-3 py-2 bg-transparent" value={password} onChange={(e) => setPassword(e.target.value)} />
                </div>
              </div>
              <button disabled={loading} className="mt-4 bg-primary-container text-on-primary-container hover:bg-primary font-label-caps text-label-caps uppercase py-4 px-6 rounded-DEFAULT">
                {loading ? "Signing in…" : "Login to Console"}
              </button>
              {error ? <div className="text-sm text-red-400 mt-2">{error}</div> : null}
            </form>
          </div>
        </div>
      </main>
    </div>
  );
}
