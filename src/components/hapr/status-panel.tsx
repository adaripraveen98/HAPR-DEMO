'use client'

import { motion } from 'framer-motion'
import { Activity, ScanSearch, GitPullRequestArrow } from 'lucide-react'
import {
  FOLDERS,
  PHASE_ORDER,
  PHASE_META,
  heatForScore,
  HEAT_HEX,
  type Phase,
  type Heat,
} from '../../lib/hapr-console'

const LEGEND: { heat: Heat; label: string }[] = [
  { heat: 'teal', label: 'clean' },
  { heat: 'purple', label: 'watch' },
  { heat: 'amber', label: 'suspect' },
  { heat: 'coral', label: 'critical' },
]

export function StatusPanel({
  phase,
  onOpenPatch,
}: {
  phase: Phase
  onOpenPatch: () => void
}) {
  const active = PHASE_ORDER.indexOf(phase)
  const heatOn = active >= PHASE_ORDER.indexOf('heatmap')
  const patchReady = phase === 'patch'
  const meta = PHASE_META[phase]

  const ranked = [...FOLDERS].sort((a, b) => b.score - a.score)

  return (
    <aside className="flex w-full flex-col gap-3 md:w-[320px]">
      {/* current phase */}
      <div className="rounded-xl border border-panel-border bg-panel/60 p-4">
        <div className="flex items-center gap-2 text-primary">
          <ScanSearch className="h-4 w-4" />
          <span className="font-mono text-[11px] uppercase tracking-widest">{meta.label}</span>
        </div>
        <p className="mt-2 text-pretty text-sm leading-relaxed text-slate-300">{meta.hint}</p>
        <div className="mt-3 h-1 w-full overflow-hidden rounded-full bg-muted">
          <motion.div
            className="h-full rounded-full bg-primary"
            animate={{ width: `${(active / (PHASE_ORDER.length - 1)) * 100}%` }}
            transition={{ duration: 0.6 }}
          />
        </div>
      </div>

      {/* module scoreboard */}
      <div className="flex min-h-0 flex-1 flex-col rounded-xl border border-panel-border bg-panel/60 p-4">
        <div className="flex items-center gap-2">
          <Activity className="h-4 w-4 text-primary" />
          <h2 className="font-mono text-[12px] font-medium tracking-wide text-foreground">
            suspicion index
          </h2>
        </div>

        <div className="mt-3 flex flex-col gap-2.5">
          {ranked.map((f) => {
            const heat = heatForScore(f.score)
            const color = HEAT_HEX[heat]
            return (
              <div key={f.id}>
                <div className="flex items-center justify-between font-mono text-[11.5px]">
                  <span className="text-slate-300">{f.label}</span>
                  <span className="tabular-nums" style={{ color: heatOn ? color : '#64748b' }}>
                    {heatOn ? f.score.toFixed(2) : '—.——'}
                  </span>
                </div>
                <div className="mt-1 h-1.5 w-full overflow-hidden rounded-full bg-muted">
                  <motion.div
                    className="h-full rounded-full"
                    style={{ background: color }}
                    initial={{ width: 0 }}
                    animate={{ width: heatOn ? `${f.score * 100}%` : '0%' }}
                    transition={{ duration: 0.9, ease: 'easeOut' }}
                  />
                </div>
              </div>
            )
          })}
        </div>

        <div className="mt-4 flex flex-wrap gap-x-4 gap-y-1.5 border-t border-panel-border pt-3">
          {LEGEND.map((l) => (
            <div key={l.heat} className="flex items-center gap-1.5">
              <span className="h-2 w-2 rounded-full" style={{ background: HEAT_HEX[l.heat] }} />
              <span className="font-mono text-[10px] text-muted-foreground">{l.label}</span>
            </div>
          ))}
        </div>
      </div>

      {/* patch action */}
      <motion.button
        onClick={onOpenPatch}
        disabled={!patchReady}
        whileTap={patchReady ? { scale: 0.98 } : undefined}
        animate={
          patchReady
            ? { boxShadow: ['0 0 0 0 rgba(52,211,153,0)', '0 0 0 4px rgba(52,211,153,0.12)', '0 0 0 0 rgba(52,211,153,0)'] }
            : {}
        }
        transition={{ duration: 1.8, repeat: patchReady ? Infinity : 0 }}
        className="flex items-center justify-center gap-2 rounded-xl border px-4 py-3 font-mono text-[13px] font-semibold transition-colors disabled:cursor-not-allowed"
        style={{
          borderColor: patchReady ? 'rgba(52,211,153,0.4)' : 'var(--panel-border)',
          background: patchReady ? 'rgba(52,211,153,0.12)' : 'rgba(148,163,184,0.05)',
          color: patchReady ? '#34d399' : '#64748b',
        }}
      >
        <GitPullRequestArrow className="h-4 w-4" />
        {patchReady ? 'View root-cause patch' : 'Patch pending…'}
      </motion.button>
    </aside>
  )
}
