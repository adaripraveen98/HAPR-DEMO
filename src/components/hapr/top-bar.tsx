'use client'

import { motion } from 'framer-motion'
import { Play, RotateCcw, Pause, GitBranch, Zap } from 'lucide-react'
import { PHASE_ORDER, PHASE_META, type Phase } from '../../lib/hapr-console'

type Props = {
  phase: Phase
  playing: boolean
  onToggle: () => void
  onReset: () => void
}

export function TopBar({ phase, playing, onToggle, onReset }: Props) {
  const active = PHASE_ORDER.indexOf(phase)

  return (
    <header className="flex flex-col gap-3 border-b border-panel-border bg-panel/60 px-4 py-3 backdrop-blur-md md:flex-row md:items-center md:justify-between md:px-5">
      <div className="flex items-center gap-3">
        <div className="grid h-9 w-9 place-items-center rounded-lg bg-primary/15 text-primary ring-1 ring-primary/30">
          <Zap className="h-5 w-5" />
        </div>
        <div className="leading-tight">
          <p className="flex items-center gap-2 font-mono text-sm font-semibold tracking-tight text-foreground">
            HAPR
            <span className="rounded bg-muted px-1.5 py-0.5 font-mono text-[10px] font-normal text-muted-foreground">
              execution console
            </span>
          </p>
          <p className="flex items-center gap-1 font-mono text-[11px] text-muted-foreground">
            <GitBranch className="h-3 w-3" />
            hapr-engine@main
          </p>
        </div>
      </div>

      <nav aria-label="Execution phases" className="flex items-center gap-1 overflow-x-auto">
        {PHASE_ORDER.map((p, i) => {
          const state = i < active ? 'done' : i === active ? 'current' : 'todo'
          return (
            <div key={p} className="flex items-center">
              <div
                className="flex items-center gap-1.5 rounded-md px-2 py-1"
                style={{
                  background: state === 'current' ? 'rgba(45,212,191,0.12)' : 'transparent',
                }}
              >
                <span
                  className="grid h-4 w-4 place-items-center rounded-full font-mono text-[9px]"
                  style={{
                    background:
                      state === 'todo' ? 'rgba(148,163,184,0.15)' : 'var(--primary)',
                    color: state === 'todo' ? '#7c8aa5' : '#06201d',
                  }}
                >
                  {i}
                </span>
                <span
                  className="whitespace-nowrap font-mono text-[11px]"
                  style={{
                    color:
                      state === 'current'
                        ? 'var(--primary)'
                        : state === 'done'
                          ? '#cbd5e1'
                          : '#64748b',
                  }}
                >
                  {PHASE_META[p].label}
                </span>
              </div>
              {i < PHASE_ORDER.length - 1 && (
                <span className="mx-0.5 h-px w-4 bg-panel-border" aria-hidden />
              )}
            </div>
          )
        })}
      </nav>

      <div className="flex items-center gap-2">
        <button
          onClick={onReset}
          className="grid h-9 w-9 place-items-center rounded-lg border border-panel-border bg-muted/40 text-muted-foreground transition-colors hover:text-foreground"
          aria-label="Reset simulation"
        >
          <RotateCcw className="h-4 w-4" />
        </button>
        <motion.button
          onClick={onToggle}
          whileTap={{ scale: 0.96 }}
          className="flex h-9 items-center gap-2 rounded-lg bg-primary px-4 font-mono text-[13px] font-semibold text-primary-foreground"
        >
          {playing ? <Pause className="h-4 w-4" /> : <Play className="h-4 w-4" />}
          {playing ? 'Pause' : phase === 'patch' ? 'Replay' : 'Run'}
        </motion.button>
      </div>
    </header>
  )
}
