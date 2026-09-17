'use client'

import { AnimatePresence, motion } from 'framer-motion'
import { X, FileCode2, Check, Minus } from 'lucide-react'
import { PATCH, type DiffLine } from '../../lib/hapr-console'

function Column({
  title,
  side,
  lines,
}: {
  title: string
  side: 'before' | 'after'
  lines: DiffLine[]
}) {
  const keep = side === 'before' ? 'del' : 'add'
  const accent = side === 'before' ? 'var(--del)' : 'var(--add)'
  const Icon = side === 'before' ? Minus : Check

  return (
    <div className="flex min-w-0 flex-1 flex-col">
      <div className="flex items-center gap-2 border-b border-panel-border px-4 py-2.5">
        <Icon className="h-3.5 w-3.5" style={{ color: accent }} />
        <span className="font-mono text-[11px] uppercase tracking-widest" style={{ color: accent }}>
          {title}
        </span>
      </div>
      <div className="flex-1 overflow-auto py-2">
        {lines.map((l, i) => {
          const isChange = l.type === keep
          const isCtx = l.type === 'ctx'
          if (!isChange && !isCtx) return null
          const bg = isChange ? (side === 'before' ? 'rgba(251,78,98,0.1)' : 'rgba(52,211,153,0.1)') : 'transparent'
          const marker = isChange ? (side === 'before' ? '-' : '+') : ' '
          return (
            <motion.div
              key={`${side}-${i}`}
              initial={{ opacity: 0, x: side === 'before' ? -6 : 6 }}
              animate={{ opacity: 1, x: 0 }}
              transition={{ delay: 0.15 + i * 0.03 }}
              className="flex items-start gap-3 px-4 font-mono text-[12px] leading-6"
              style={{ background: bg }}
            >
              <span className="w-6 shrink-0 select-none text-right tabular-nums text-muted-foreground/50">
                {l.n}
              </span>
              <span
                className="w-2 shrink-0 select-none"
                style={{ color: isChange ? accent : 'transparent' }}
              >
                {marker}
              </span>
              <span
                className="whitespace-pre text-slate-300"
                style={{ color: isChange ? (side === 'before' ? '#fca5b0' : '#86efc7') : '#cbd5e1' }}
              >
                {l.text}
              </span>
            </motion.div>
          )
        })}
      </div>
    </div>
  )
}

export function PatchDiff({ open, onClose }: { open: boolean; onClose: () => void }) {
  return (
    <AnimatePresence>
      {open && (
        <motion.div
          className="absolute inset-0 z-50 flex items-center justify-center p-4 md:p-8"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
        >
          <div
            className="absolute inset-0 bg-background/80 backdrop-blur-sm"
            onClick={onClose}
            aria-hidden
          />
          <motion.div
            role="dialog"
            aria-modal="true"
            aria-label="Root cause patch diff"
            initial={{ scale: 0.92, opacity: 0, y: 16 }}
            animate={{ scale: 1, opacity: 1, y: 0 }}
            exit={{ scale: 0.95, opacity: 0, y: 10 }}
            transition={{ type: 'spring', stiffness: 240, damping: 24 }}
            className="relative z-10 flex max-h-full w-full max-w-4xl flex-col overflow-hidden rounded-2xl border border-panel-border bg-popover shadow-2xl"
          >
            <div className="flex items-start justify-between gap-4 border-b border-panel-border px-5 py-4">
              <div className="flex items-start gap-3">
                <div className="mt-0.5 grid h-9 w-9 place-items-center rounded-lg bg-destructive/15 text-destructive ring-1 ring-destructive/30">
                  <FileCode2 className="h-4.5 w-4.5" style={{ width: 18, height: 18 }} />
                </div>
                <div>
                  <p className="font-mono text-sm font-medium text-foreground">{PATCH.file}</p>
                  <p className="font-mono text-[11px] text-muted-foreground">
                    {PATCH.method} · root cause @ line 148
                  </p>
                </div>
              </div>
              <button
                onClick={onClose}
                className="grid h-8 w-8 shrink-0 place-items-center rounded-lg border border-panel-border text-muted-foreground transition-colors hover:text-foreground"
                aria-label="Close diff"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <p className="text-pretty border-b border-panel-border px-5 py-3 text-[13px] leading-relaxed text-slate-300">
              {PATCH.summary}
            </p>

            <div className="flex min-h-0 flex-1 divide-x divide-panel-border">
              <Column title="before · buggy" side="before" lines={PATCH.lines} />
              <Column title="after · patched" side="after" lines={PATCH.lines} />
            </div>

            <div className="flex items-center justify-between border-t border-panel-border px-5 py-3">
              <span className="font-mono text-[11px] text-muted-foreground">
                <span style={{ color: 'var(--add)' }}>+4 additions</span>{' · '}
                <span style={{ color: 'var(--del)' }}>−2 deletions</span>
              </span>
              <button
                onClick={onClose}
                className="rounded-lg bg-primary px-4 py-1.5 font-mono text-[12px] font-semibold text-primary-foreground"
              >
                Apply patch
              </button>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>
  )
}
