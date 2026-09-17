import React from "react";
import DiffViewer from "./DiffViewer";

export default function PatchPanel({
  events,
  jobId,
}: {
  events: Array<any>;
  jobId?: string | null;
}) {
  const patches = events.filter(
    (e) => e.event === "patch" || e.event === "generation" || e.event === "repair_found"
  );
  const bestPatch = patches.find((p) => p.event === "repair_found") ?? patches[patches.length - 1];

  return (
    <div className="bg-[#0a0a0a] border border-white/[0.06] rounded-xl flex flex-col overflow-hidden h-full">
      {/* Header */}
      <div className="bg-[#111] border-b border-white/[0.06] px-4 py-2.5 flex justify-between items-center">
        <span className="text-[10px] font-mono uppercase tracking-widest text-gray-500 font-bold">
          Patch Output
        </span>
        {bestPatch && (
          <span className="bg-primary/15 text-primary px-2 py-0.5 rounded text-[10px] font-mono border border-primary/20">
            {bestPatch.event === "repair_found" ? "REPAIR ✓" : "CANDIDATE"}
          </span>
        )}
      </div>

      {/* Content */}
      <div className="p-4 font-mono text-xs leading-relaxed overflow-y-auto flex-1 max-h-[400px]">
        {patches.length === 0 ? (
          <div className="flex items-center justify-center h-full text-gray-600 text-center">
            <div>
              <div className="text-2xl mb-2 opacity-30">⌥</div>
              <div>No patches yet</div>
              <div className="text-gray-700 mt-1">
                Patches will appear as the engine generates candidates
              </div>
            </div>
          </div>
        ) : (
          <div className="flex flex-col gap-4">
            {patches.map((it, i) => {
              const diff =
                typeof it.payload === "object" && it.payload?.diff
                  ? it.payload.diff
                  : null;
              return (
                <div key={i}>
                  <div className="text-gray-500 mb-2 text-[10px] uppercase tracking-wider">
                    {it.event === "repair_found"
                      ? "✓ Repair Found"
                      : `Generation ${it.generation ?? i + 1}`}
                  </div>
                  {diff ? (
                    <DiffViewer diff={diff} />
                  ) : (
                    <pre className="bg-[#080808] p-3 rounded-lg text-gray-400 border border-white/[0.04] overflow-x-auto">
                      {JSON.stringify(it.payload, null, 2)}
                    </pre>
                  )}
                </div>
              );
            })}
          </div>
        )}
      </div>

      {/* Footer */}
      <div className="p-3 border-t border-white/[0.06] bg-[#111] flex items-center justify-between">
        <div className="text-[10px] font-mono text-gray-600">
          {jobId ? `Job: ${jobId.slice(0, 12)}…` : "No active job"}
        </div>
        <div className="flex gap-2">
          <button
            disabled={patches.length === 0}
            className="px-3 py-1.5 text-[11px] border border-white/[0.08] text-gray-400 hover:text-white rounded-lg disabled:opacity-30 disabled:cursor-not-allowed transition-colors"
          >
            Discard
          </button>
          <button
            disabled={patches.length === 0}
            className="px-3 py-1.5 text-[11px] bg-primary/15 border border-primary/20 text-primary hover:bg-primary/25 rounded-lg disabled:opacity-30 disabled:cursor-not-allowed transition-colors flex items-center gap-1"
          >
            Force Test
          </button>
        </div>
      </div>
    </div>
  );
}
