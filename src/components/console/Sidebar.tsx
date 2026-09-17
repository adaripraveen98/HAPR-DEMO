import React from "react";
import { Link, useRouterState } from "@tanstack/react-router";
import {
  Activity,
  History,
  FolderTree,
  BarChart3,
  DollarSign,
  Home,
  Zap,
} from "lucide-react";

const navItems = [
  { label: "Console", href: "/console" as const, icon: Activity },
  { label: "Job History", href: "/jobs" as const, icon: History },
  { label: "Tree Explorer", href: "/explorer" as const, icon: FolderTree },
  { label: "Analysis", href: "/bug" as const, icon: BarChart3 },
];

export default function Sidebar() {
  const pathname = useRouterState({
    select: (state) => state.location.pathname,
  });

  return (
    <nav className="hidden md:flex fixed left-0 top-0 h-full w-[260px] bg-[#0e0e0e] border-r border-white/[0.06] flex-col z-40">
      {/* Brand */}
      <div className="px-5 py-5 border-b border-white/[0.06]">
        <Link to="/" className="flex items-center gap-2.5 group">
          <div className="w-8 h-8 rounded-lg bg-primary flex items-center justify-center text-black font-bold text-sm group-hover:scale-105 transition-transform">
            H
          </div>
          <div>
            <div className="font-semibold text-sm text-white leading-tight">
              HAPR Engine
            </div>
            <div className="text-[10px] font-mono text-gray-500">
              v0.1.0 · dev
            </div>
          </div>
        </Link>
      </div>

      {/* Navigation */}
      <div className="flex-1 px-3 py-4 flex flex-col gap-1">
        <div className="text-[10px] font-mono uppercase tracking-widest text-gray-600 px-2 mb-2">
          Navigation
        </div>
        {navItems.map((item) => {
          const isActive = pathname === item.href;
          return (
            <Link
              key={item.href}
              to={item.href}
              className={`flex items-center gap-3 px-3 py-2.5 rounded-lg text-sm font-medium transition-all ${
                isActive
                  ? "bg-primary/15 text-primary border border-primary/20"
                  : "text-gray-400 hover:text-white hover:bg-white/[0.04] border border-transparent"
              }`}
            >
              <item.icon className="w-4 h-4 shrink-0" />
              {item.label}
            </Link>
          );
        })}
      </div>

      {/* Bottom Actions */}
      <div className="px-3 py-4 border-t border-white/[0.06] flex flex-col gap-2">
        <Link
          to="/"
          className="flex items-center gap-3 px-3 py-2 rounded-lg text-sm text-gray-500 hover:text-white hover:bg-white/[0.04] transition-all"
        >
          <Home className="w-4 h-4 shrink-0" />
          Back to Home
        </Link>
        <Link
          to="/demo"
          className="flex items-center justify-center gap-2 px-3 py-2.5 rounded-lg text-sm font-medium bg-primary/10 text-primary border border-primary/20 hover:bg-primary/20 transition-all"
        >
          <Zap className="w-4 h-4" />
          Live Demo
        </Link>
      </div>
    </nav>
  );
}
