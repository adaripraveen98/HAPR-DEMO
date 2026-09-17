import React from "react";
import { Link } from "@tanstack/react-router";
import { Bell, Settings } from "lucide-react";

type Props = {
  userEmail?: string | null;
  onLogout?: () => void;
  jobId?: string | null;
  jobRunning?: boolean;
};

export default function Topbar({
  userEmail,
  onLogout,
  jobId,
  jobRunning,
}: Props) {
  return (
    <header className="fixed top-0 left-0 md:left-[260px] right-0 z-50 h-14 bg-[#0e0e0e]/90 backdrop-blur-xl border-b border-white/[0.06] flex items-center justify-between px-6">
      <div className="flex items-center gap-4">
        <h1 className="text-sm font-semibold text-white">Repair Console</h1>
        {jobRunning && jobId && (
          <div className="flex items-center gap-2 px-2.5 py-1 bg-primary/10 rounded-full border border-primary/20">
            <div className="w-2 h-2 rounded-full bg-primary pulse-amber" />
            <span className="text-[11px] font-mono text-primary">
              {jobId.slice(0, 8)}…
            </span>
          </div>
        )}
      </div>
      <div className="flex items-center gap-3">
        <button className="w-8 h-8 flex items-center justify-center rounded-lg text-gray-500 hover:text-white hover:bg-white/[0.06] transition-colors">
          <Bell className="w-4 h-4" />
        </button>
        <button className="w-8 h-8 flex items-center justify-center rounded-lg text-gray-500 hover:text-white hover:bg-white/[0.06] transition-colors">
          <Settings className="w-4 h-4" />
        </button>

        {userEmail ? (
          <div className="flex items-center gap-3 ml-2">
            <div className="flex items-center gap-2">
              <div className="w-7 h-7 rounded-full bg-primary/20 text-primary text-xs font-bold flex items-center justify-center">
                {userEmail.charAt(0).toUpperCase()}
              </div>
              <span className="text-xs text-gray-400 font-mono hidden lg:inline">
                {userEmail}
              </span>
            </div>
            <button
              onClick={onLogout}
              className="text-xs text-gray-500 hover:text-red-400 px-2 py-1 rounded hover:bg-red-500/10 transition-colors"
            >
              Logout
            </button>
          </div>
        ) : (
          <Link
            to="/login"
            className="text-xs font-medium bg-primary text-black px-3 py-1.5 rounded-lg hover:bg-orange-500 transition-colors ml-2"
          >
            Sign In
          </Link>
        )}
      </div>
    </header>
  );
}
