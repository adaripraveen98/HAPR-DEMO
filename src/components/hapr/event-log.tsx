'use client'

import { useEffect, useMemo, useRef } from 'react'
import { AnimatePresence, motion } from 'framer-motion'
import { Terminal } from 'lucide-react'
import { LOG_TIMELINE, PHASE_ORDER, type Phase, type LogEntry } from '../../lib/hapr-console'

type RepairEvent = {
  event?: string
  payload?: Record<string, unknown> | string
}

const LEVEL: Record<LogEntry['level'], { color: string; tag: string }> = {
  info: { color: '#7c8aa5', tag: 'INFO' },
  warn: { color: '#f5a524', tag: 'WARN' },
  crit: { color: '#fb4e62', tag: 'CRIT' },
  ok: { color: '#34d399', tag: ' OK ' },
}

export function EventLog({ phase, events }: { phase: Phase; events: RepairEvent[] }) {
  const scrollRef = useRef<HTMLDivElement>(null)
  const active = PHASE_ORDER.indexOf(phase)

  const visible = useMemo(() => {
    if (events.length === 0) return LOG_TIMELINE.filter((e) => PHASE_ORDER.indexOf(e.phase) <= active)
    return events.map((event, index) => ({
      id: `event-${index}`,
      phase,
      t: new Date().toLocaleTimeString('en-US', { hour12: false }),
      level: event.event === 'error' ? 'crit' : event.event === 'repair_found' ? 'ok' : 'info',
      text: `${event.event ?? 'event'} · ${typeof event.payload === 'string' ? event.payload : JSON.stringify(event.payload ?? {})}`,
    } satisfies LogEntry))
  }, [active, events, phase])

  useEffect(() => {
    scrollRef.current?.scrollTo({ top: scrollRef.current.scrollHeight, behavior: 'smooth' })
  }, [visible.length])

  return (
    <section className="flex min-h-0 flex-1 flex-col rounded-xl border border-white/15 bg-slate-950/70 shadow-2xl backdrop-blur-xl">
      <div className="flex items-center justify-between border-b border-white/10 px-3.5 py-2.5">
        <div className="flex items-center gap-2">
          <Terminal className="h-3.5 w-3.5 text-primary" />
          <h2 className="font-mono text-[12px] font-medium tracking-wide text-foreground">event log</h2>
        </div>
        <span className="font-mono text-[10px] text-muted-foreground">{visible.length} events</span>
      </div>

      <div ref={scrollRef} className="min-h-0 flex-1 overflow-y-auto px-3.5 py-3">
        <AnimatePresence initial={false}>
          {visible.map((e) => {
            const lvl = LEVEL[e.level]
            return (
              <motion.div
                key={e.id}
                layout
                initial={{ opacity: 0, x: -8 }}
                animate={{ opacity: 1, x: 0 }}
                transition={{ duration: 0.3 }}
                className="flex items-start gap-2 py-[3px] font-mono text-[11.5px] leading-relaxed antialiased"
              >
                <span className="shrink-0 tabular-nums text-cyan-400/80">{e.t}</span>
                <span
                  className="shrink-0 font-semibold"
                  style={{ color: lvl.color, textShadow: `0 0 8px ${lvl.color}66` }}
                >
                  {lvl.tag}
                </span>
                <span className="text-slate-300">{e.text}</span>
              </motion.div>
            )
          })}
        </AnimatePresence>
        <div className="flex items-center gap-1 py-1 font-mono text-[11.5px] text-primary">
          <span className="text-muted-foreground/70">hapr</span>
          <span>&gt;</span>
          <motion.span
            className="inline-block h-3.5 w-1.5 bg-primary"
            animate={{ opacity: [1, 0.15, 1] }}
            transition={{ duration: 1.1, repeat: Infinity }}
          />
        </div>
      </div>
    </section>
  )
}
