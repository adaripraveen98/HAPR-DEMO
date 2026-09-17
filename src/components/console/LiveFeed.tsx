import React, { useRef, useEffect } from "react";

export default function LiveFeed({ events }: { events: Array<any> }) {
  const scrollRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (scrollRef.current) {
      scrollRef.current.scrollTop = scrollRef.current.scrollHeight;
    }
  }, [events]);

  return (
    <div className="bg-[#0a0a0a] border border-white/[0.06] rounded-xl flex flex-col overflow-hidden">
      {/* Header */}
      <div className="bg-[#111] border-b border-white/[0.06] px-4 py-2.5 flex items-center justify-between">
        <span className="text-[10px] font-mono uppercase tracking-widest text-gray-500 flex items-center gap-2">
          <span className="w-2 h-2 rounded-full bg-green-500 animate-pulse" />
          Engine Live Feed
        </span>
        <div className="flex gap-1.5">
          <button className="w-6 h-6 flex items-center justify-center rounded text-gray-500 hover:text-white hover:bg-white/[0.06] text-xs transition-colors">
            ⏸
          </button>
          <button className="w-6 h-6 flex items-center justify-center rounded text-gray-500 hover:text-white hover:bg-white/[0.06] text-xs transition-colors">
            ↓
          </button>
        </div>
      </div>

      {/* Log body */}
      <div
        ref={scrollRef}
        className="p-4 overflow-y-auto font-mono text-xs flex flex-col gap-0.5 text-gray-400 h-[400px]"
      >
        {events.length === 0 ? (
          <div className="flex items-center justify-center h-full text-gray-600">
            <div className="text-center">
              <div className="text-2xl mb-2 opacity-30">⌁</div>
              <div>Waiting for events…</div>
              <div className="text-gray-700 mt-1">Submit a repair job to start streaming</div>
            </div>
          </div>
        ) : (
          events.map((ev, i) => (
            <div
              key={i}
              className="flex gap-3 py-0.5 hover:bg-white/[0.02] rounded px-1 transition-colors"
            >
              <span className="text-gray-600 shrink-0 w-[72px]">
                {new Date().toLocaleTimeString("en-US", {
                  hour12: false,
                  hour: "2-digit",
                  minute: "2-digit",
                  second: "2-digit",
                })}
              </span>
              <span
                className={`shrink-0 w-[80px] ${
                  ev.event === "error"
                    ? "text-red-400"
                    : ev.event === "patch" || ev.event === "repair_found"
                      ? "text-green-400"
                      : ev.event === "generation"
                        ? "text-primary"
                        : "text-blue-400"
                }`}
              >
                [{ev.event || "info"}]
              </span>
              <span className="text-gray-300 break-all">
                {typeof ev.payload === "string"
                  ? ev.payload
                  : JSON.stringify(ev.payload)}
              </span>
            </div>
          ))
        )}
      </div>
    </div>
  );
}
