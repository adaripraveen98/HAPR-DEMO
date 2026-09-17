import React from "react";

type MetricItem = {
  label: string;
  value: string;
  highlight?: boolean;
};

type Props = {
  generation?: number | null;
  bestFitness?: number | null;
  testsPassing?: string | null;
  llmCalls?: number | null;
  estimatedCost?: string | null;
};

export default function MetricsRow({
  generation,
  bestFitness,
  testsPassing,
  llmCalls,
  estimatedCost,
}: Props) {
  const items: MetricItem[] = [
    { label: "Current Gen", value: generation != null ? String(generation) : "—" },
    { label: "Best Fitness", value: bestFitness != null ? bestFitness.toFixed(2) : "—" },
    {
      label: "Tests Passing",
      value: testsPassing ?? "—",
      highlight: true,
    },
    { label: "LLM Calls", value: llmCalls != null ? String(llmCalls) : "—" },
    { label: "Est. Cost", value: estimatedCost ?? "—" },
  ];

  return (
    <div className="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-5 gap-3">
      {items.map((it) => (
        <div
          key={it.label}
          className={`bg-[#111] p-4 rounded-xl border transition-all ${
            it.highlight
              ? "border-primary/30 shadow-[0_0_12px_rgba(255,122,0,0.1)]"
              : "border-white/[0.06]"
          }`}
        >
          <span className="text-[10px] font-mono uppercase tracking-widest text-gray-500 block mb-1.5">
            {it.label}
          </span>
          <span className="text-xl font-semibold font-mono text-white">
            {it.value}
          </span>
        </div>
      ))}
    </div>
  );
}
