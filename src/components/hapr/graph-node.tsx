'use client'

import { Handle, Position, type NodeProps } from '@xyflow/react'
import { motion } from 'framer-motion'
import { Folder, FolderOpen, FileCode2, Boxes } from 'lucide-react'
import { HEAT_HEX, type Heat } from '../../lib/hapr-console'

export type GraphNodeData = {
  label: string
  kind: 'root' | 'folder' | 'file'
  heat: Heat | null
  score: number
  culprit?: boolean
  focused?: boolean
  scanning?: boolean
  dimmed?: boolean
}

const NEUTRAL = '#94a3b8'

// multi-stage neon bloom built from the node's heat color
function bloom(color: string, strong: boolean) {
  return [
    `0 0 15px ${color}e6`,
    `0 0 35px ${color}80`,
    `0 0 70px ${color}33`,
    strong ? `0 0 110px ${color}22` : '',
    `inset 0 1px 0 rgba(255,255,255,0.22)`,
    `inset 0 0 0 1px ${color}55`,
    `0 12px 40px rgba(2,6,16,0.75)`,
  ]
    .filter(Boolean)
    .join(', ')
}

export function GraphNode({ data }: NodeProps) {
  const d = data as unknown as GraphNodeData
  const color = d.heat ? HEAT_HEX[d.heat] : NEUTRAL
  const active = Boolean(d.heat) || d.focused
  const isRoot = d.kind === 'root'
  const Icon = d.kind === 'file' ? FileCode2 : isRoot ? Boxes : d.focused ? FolderOpen : Folder

  return (
    <motion.div
      initial={{ scale: 0.15, opacity: 0, filter: 'blur(6px)' }}
      animate={{
        scale: d.focused ? 1.08 : 1,
        opacity: d.dimmed ? 0.26 : 1,
        filter: 'blur(0px)',
      }}
      transition={{ type: 'spring', stiffness: 260, damping: 18, mass: 0.7 }}
      className="relative"
      style={{
        width: isRoot ? 168 : d.kind === 'file' ? 208 : d.culprit ? 224 : 176,
        filter: active ? `drop-shadow(0 0 15px ${color}cc)` : 'none',
      }}
    >
      <Handle type="target" position={Position.Left} className="!h-1.5 !w-1.5 !border-0 !bg-transparent" />
      <Handle type="source" position={Position.Right} className="!h-1.5 !w-1.5 !border-0 !bg-transparent" />

      {/* wide radial bloom halo */}
      {active && (
        <motion.span
          aria-hidden
          className="pointer-events-none absolute left-1/2 top-1/2 -z-10 -translate-x-1/2 -translate-y-1/2 rounded-full"
          style={{
            width: '210%',
            height: '320%',
            background: `radial-gradient(50% 50% at 50% 50%, ${color}77 0%, ${color}2e 40%, transparent 72%)`,
            filter: 'blur(22px)',
          }}
          animate={
            d.culprit
              ? { opacity: [0.6, 1, 0.6], scale: [0.9, 1.12, 0.9] }
              : { opacity: 0.8, scale: 1 }
          }
          transition={
            d.culprit
              ? { duration: 1.6, repeat: Infinity, ease: 'easeInOut' }
              : { duration: 0.6, ease: 'easeOut' }
          }
        />
      )}

      <div
        className="relative flex items-center gap-3 overflow-hidden rounded-xl border border-white/15 bg-slate-950/70 px-3 py-2.5 backdrop-blur-xl transition-shadow duration-500"
        style={{
          borderColor: active ? `${color}` : 'rgba(255,255,255,0.15)',
          boxShadow: active
            ? bloom(color, Boolean(d.culprit))
            : 'inset 0 1px 0 rgba(255,255,255,0.14), 0 10px 30px rgba(2,6,16,0.6)',
        }}
      >
        {/* glass top-edge highlight */}
        <span
          aria-hidden
          className="pointer-events-none absolute inset-x-0 top-0 h-px"
          style={{ background: 'linear-gradient(90deg, transparent, rgba(255,255,255,0.35), transparent)' }}
        />
        {/* scan sweep (clipped inside the card) */}
        {d.scanning && (
          <motion.span
            aria-hidden
            className="pointer-events-none absolute inset-0"
            style={{ background: `linear-gradient(105deg, transparent 20%, ${color}66 50%, transparent 80%)` }}
            initial={{ x: '-120%', opacity: 0 }}
            animate={{ x: '120%', opacity: [0, 1, 1, 0] }}
            transition={{ duration: 0.9, ease: 'easeInOut', times: [0, 0.2, 0.8, 1] }}
          />
        )}
        <div
          className="grid h-9 w-9 shrink-0 place-items-center rounded-lg border border-t-white/25"
          style={{
            borderColor: active ? `${color}77` : 'rgba(255,255,255,0.16)',
            background: active
              ? `linear-gradient(160deg, ${color}33, ${color}14)`
              : 'rgba(148,163,184,0.06)',
            color,
            boxShadow: active ? `0 0 18px ${color}66, inset 0 1px 0 rgba(255,255,255,0.25)` : 'none',
          }}
        >
          <Icon style={{ width: 18, height: 18 }} />
        </div>

        <div className="min-w-0 flex-1">
          <p
            className={`antialiased ${d.culprit ? '' : 'truncate'} ${d.kind === 'file' ? 'font-mono text-[12px]' : 'text-[13px] font-medium'}`}
            style={{ color: active ? '#f8fafc' : '#cbd5e1' }}
          >
            {d.label}
          </p>
          <div className="mt-1 flex items-center gap-2">
            <span className="font-mono text-[10px] uppercase tracking-wider text-slate-500">
              {d.kind === 'root' ? 'root' : d.kind}
            </span>
            {d.heat && (
              <span
                className="font-mono text-[10px] font-semibold tabular-nums antialiased"
                style={{ color, textShadow: `0 0 8px ${color}aa` }}
              >
                {d.score.toFixed(2)}
              </span>
            )}
          </div>
        </div>

        {d.culprit && d.heat && (
          <span
            className="shrink-0 rounded-md border px-1.5 py-0.5 font-mono text-[9px] font-semibold uppercase tracking-wider antialiased"
            style={{
              background: `${color}22`,
              borderColor: `${color}66`,
              color,
              textShadow: `0 0 8px ${color}`,
            }}
          >
            root cause
          </span>
        )}
      </div>
    </motion.div>
  )
}
