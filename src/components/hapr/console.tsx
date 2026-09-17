'use client'

import { useMemo, useState } from 'react'
import { Link } from '@tanstack/react-router'
import { PHASE_ORDER, type Phase } from '../../lib/hapr-console'
import { FlowCanvas } from './flow-canvas'
import { TopBar } from './top-bar'
import { EventLog } from './event-log'
import { StatusPanel } from './status-panel'
import { PatchDiff } from './patch-diff'

// dwell time per phase before auto-advancing (ms)
const DWELL: Record<Phase, number> = {
  idle: 1600,
  expand: 2600,
  heatmap: 3000,
  drilldown: 2800,
  patch: 0,
}

type RepairEvent = {
  event?: string
  generation?: number
  payload?: Record<string, unknown> | string
}

type Props = {
  events: RepairEvent[]
  jobId: string | null
  jobRunning: boolean
  onStart: () => void
  onReset: () => void
}

export function Console({ events, jobId, jobRunning, onStart, onReset }: Props) {
  const [patchOpen, setPatchOpen] = useState(false)
  const phase = useMemo<Phase>(() => {
    if (events.some((event) => event.event === 'repair_found' || event.event === 'patch' || event.event === 'job.completed')) return 'patch'
    if (events.some((event) => event.event === 'file_analysis' || event.event === 'drilldown')) return 'drilldown'
    if (events.some((event) => event.event === 'generation' || event.event === 'generation.completed')) return 'heatmap'
    if (jobRunning || jobId) return 'expand'
    return 'idle'
  }, [events, jobId, jobRunning])

  const handleToggle = () => {
    if (phase === 'patch') {
      setPatchOpen(false)
      onReset()
      return
    }
    if (!jobRunning) onStart()
  }

  const handleReset = () => {
    setPatchOpen(false)
    onReset()
  }

  return (
    <main className="relative flex min-h-dvh flex-col overflow-y-auto bg-background text-foreground">
      <TopBar phase={phase} playing={jobRunning} onToggle={handleToggle} onReset={handleReset} />

      <div className="flex min-h-[560px] flex-none flex-col gap-3 p-3 md:flex-row">
        {/* canvas */}
        <div className="relative h-[340px] min-h-[340px] shrink-0 flex-1 overflow-hidden rounded-xl border border-panel-border bg-[#0b1424] md:h-auto md:min-h-0">
          <div className="pointer-events-none absolute left-4 top-4 z-10 flex items-center gap-2 rounded-lg border border-panel-border bg-panel/70 px-3 py-1.5 backdrop-blur-md">
            <span className="h-2 w-2 animate-pulse rounded-full bg-primary" />
            <span className="font-mono text-[11px] text-slate-300">live module graph</span>
          </div>
          <FlowCanvas phase={phase} />
        </div>

        {/* right column */}
        <div className="relative z-20 flex min-h-0 shrink-0 flex-col gap-3 overflow-y-auto md:w-[320px]">
          <StatusPanel phase={phase} onOpenPatch={() => setPatchOpen(true)} />
        </div>
      </div>

      {/* bottom event log */}
      <div className="flex min-h-[168px] flex-none flex-col px-3 pb-3">
        <EventLog phase={phase} events={events} />
      </div>

      {phase === 'patch' && jobId && (
        <div className="mx-3 mb-3 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-emerald-400/30 bg-emerald-400/10 px-4 py-3">
          <div>
            <p className="font-mono text-xs font-semibold uppercase tracking-widest text-emerald-300">
              Repair processing complete
            </p>
            <p className="mt-1 text-sm text-slate-300">
              Review the generated patches and final job status.
            </p>
          </div>
          <div className="flex flex-wrap gap-2">
            <Link
              to="/bug"
              search={{ jobId }}
              className="rounded-lg bg-emerald-300 px-3 py-2 font-mono text-xs font-semibold text-slate-950 transition-colors hover:bg-emerald-200"
            >
              View repair result
            </Link>
            <Link
              to="/demo"
              className="rounded-lg border border-white/15 px-3 py-2 font-mono text-xs text-slate-300 transition-colors hover:border-white/30 hover:text-white"
            >
              Start another repair
            </Link>
            <Link
              to="/jobs"
              className="rounded-lg border border-white/15 px-3 py-2 font-mono text-xs text-slate-300 transition-colors hover:border-white/30 hover:text-white"
            >
              Job history
            </Link>
          </div>
        </div>
      )}

      <PatchDiff open={patchOpen} onClose={() => setPatchOpen(false)} />
    </main>
  )
}
