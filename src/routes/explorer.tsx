import React from "react";
import { createFileRoute } from "@tanstack/react-router";
import Sidebar from "../components/console/Sidebar";
import Topbar from "../components/console/Topbar";

export const Route = createFileRoute("/explorer")({ component: ExplorerPage });

export default function ExplorerPage() {
  return (
    <div className="dashboard-ui min-h-screen bg-background text-on-surface font-body-md">
      <Sidebar />
      <Topbar />
      <main className="flex-1 relative bg-[#0D0D0D] flex overflow-hidden ml-0 md:ml-[280px] p-6">
        <div className="relative w-full h-full flex items-center" style={{ minWidth: 1200, zIndex: 10 }}>
          <div className="text-foreground">Population Explorer — interactive view coming soon.</div>
        </div>
      </main>
    </div>
  );
}
