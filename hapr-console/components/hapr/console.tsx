'use client'

import { useCallback, useEffect, useRef, useState } from 'react'
import { PHASE_ORDER, type Phase } from '@/lib/hapr'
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

export function Console() {
  const [phase, setPhase] = useState<Phase>('idle')
  const [playing, setPlaying] = useState(false)
  const [patchOpen, setPatchOpen] = useState(false)
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null)

  const clear = useCallback(() => {
    if (timer.current) clearTimeout(timer.current)
    timer.current = null
  }, [])

  // auto-advance through the sequence while playing
  useEffect(() => {
    if (!playing) return
    const i = PHASE_ORDER.indexOf(phase)
    if (i >= PHASE_ORDER.length - 1) {
      setPlaying(false)
      // reveal the patch modal a beat after landing on the final phase
      timer.current = setTimeout(() => setPatchOpen(true), 700)
      return
    }
    timer.current = setTimeout(() => setPhase(PHASE_ORDER[i + 1]), DWELL[phase])
    return clear
  }, [playing, phase, clear])

  const handleToggle = useCallback(() => {
    clear()
    if (phase === 'patch') {
      // replay
      setPatchOpen(false)
      setPhase('idle')
      setPlaying(true)
      return
    }
    setPlaying((p) => !p)
  }, [phase, clear])

  const handleReset = useCallback(() => {
    clear()
    setPlaying(false)
    setPatchOpen(false)
    setPhase('idle')
  }, [clear])

  return (
    <main className="relative flex h-dvh flex-col overflow-hidden bg-background text-foreground">
      <TopBar phase={phase} playing={playing} onToggle={handleToggle} onReset={handleReset} />

      <div className="flex min-h-0 flex-1 flex-col gap-3 p-3 md:flex-row">
        {/* canvas */}
        <div className="relative min-h-[340px] flex-1 overflow-hidden rounded-xl border border-panel-border bg-[#0b1424]">
          <div className="pointer-events-none absolute left-4 top-4 z-10 flex items-center gap-2 rounded-lg border border-panel-border bg-panel/70 px-3 py-1.5 backdrop-blur-md">
            <span className="h-2 w-2 animate-pulse rounded-full bg-primary" />
            <span className="font-mono text-[11px] text-slate-300">live module graph</span>
          </div>
          <FlowCanvas phase={phase} />
        </div>

        {/* right column */}
        <div className="flex min-h-0 shrink-0 flex-col gap-3 md:w-[320px]">
          <StatusPanel phase={phase} onOpenPatch={() => setPatchOpen(true)} />
        </div>
      </div>

      {/* bottom event log */}
      <div className="flex min-h-[168px] flex-col px-3 pb-3">
        <EventLog phase={phase} />
      </div>

      <PatchDiff open={patchOpen} onClose={() => setPatchOpen(false)} />
    </main>
  )
}
