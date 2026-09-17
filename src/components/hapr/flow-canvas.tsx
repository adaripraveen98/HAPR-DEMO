'use client'

import { useEffect, useMemo } from 'react'
import {
  ReactFlow,
  ReactFlowProvider,
  useReactFlow,
  type Node,
  type Edge,
} from '@xyflow/react'
import '@xyflow/react/dist/style.css'
import { motion } from 'framer-motion'
import {
  ROOT,
  FOLDERS,
  FILES,
  CULPRIT_ID,
  PHASE_ORDER,
  heatForScore,
  HEAT_HEX,
  type Phase,
  type Heat,
} from '../../lib/hapr-console'
import { GraphNode, type GraphNodeData } from './graph-node'

const nodeTypes = { graph: GraphNode }

function idx(phase: Phase) {
  return PHASE_ORDER.indexOf(phase)
}

function gradientId(heat: Heat | 'neutral') {
  return `hapr-stream-${heat}`
}

function buildNodes(phase: Phase): Node[] {
  const p = idx(phase)
  const heatOn = p >= idx('heatmap')
  const scanning = phase === 'heatmap'
  const drilled = p >= idx('drilldown')

  const nodes: Node[] = [
    {
      id: ROOT.id,
      type: 'graph',
      position: ROOT.position,
      draggable: false,
      data: {
        label: ROOT.label,
        kind: 'root',
        heat: null,
        score: 0,
        dimmed: drilled,
      } satisfies GraphNodeData as unknown as Record<string, unknown>,
    },
  ]

  if (p >= idx('expand')) {
    for (const f of FOLDERS) {
      const isCulprit = f.id === CULPRIT_ID
      nodes.push({
        id: f.id,
        type: 'graph',
        position: f.position,
        draggable: false,
        data: {
          label: f.label,
          kind: 'folder',
          heat: heatOn ? heatForScore(f.score) : null,
          score: f.score,
          culprit: isCulprit,
          focused: drilled && isCulprit,
          scanning,
          dimmed: drilled && !isCulprit,
        } satisfies GraphNodeData as unknown as Record<string, unknown>,
      })
    }
  }

  if (drilled) {
    for (const file of FILES) {
      nodes.push({
        id: file.id,
        type: 'graph',
        position: file.position,
        draggable: false,
        data: {
          label: file.label,
          kind: 'file',
          heat: heatForScore(file.score),
          score: file.score,
          culprit: file.culprit,
          focused: false,
          dimmed: false,
        } satisfies GraphNodeData as unknown as Record<string, unknown>,
      })
    }
  }

  return nodes
}

function buildEdges(phase: Phase): Edge[] {
  const p = idx(phase)
  const heatOn = p >= idx('heatmap')
  const drilled = p >= idx('drilldown')
  const edges: Edge[] = []

  if (p >= idx('expand')) {
    for (const f of FOLDERS) {
      const isCulprit = f.id === CULPRIT_ID
      const heat: Heat | 'neutral' = heatOn ? heatForScore(f.score) : 'neutral'
      const color = heatOn ? HEAT_HEX[heatForScore(f.score)] : 'rgba(148,163,184,0.5)'
      const dim = drilled && !isCulprit
      edges.push({
        id: `root-${f.id}`,
        source: ROOT.id,
        target: f.id,
        type: 'default',
        className: dim ? 'hapr-edge hapr-edge-dim' : 'hapr-edge',
        style: {
          stroke: `url(#${gradientId(heat)})`,
          strokeWidth: heatOn ? 4 : 3,
          opacity: dim ? 0.2 : 1,
          filter: `drop-shadow(0 0 6px ${color})`,
        },
      })
    }
  }

  if (drilled) {
    for (const file of FILES) {
      const heat = heatForScore(file.score)
      const color = HEAT_HEX[heat]
      edges.push({
        id: `payments-${file.id}`,
        source: CULPRIT_ID,
        target: file.id,
        type: 'default',
        className: 'hapr-edge',
        style: {
          stroke: `url(#${gradientId(heat)})`,
          strokeWidth: file.culprit ? 4 : 3,
          opacity: 1,
          filter: `drop-shadow(0 0 6px ${color})`,
        },
      })
    }
  }

  return edges
}

function CameraController({ phase }: { phase: Phase }) {
  const rf = useReactFlow()

  useEffect(() => {
    const t = setTimeout(() => {
      if (phase === 'idle') {
        rf.setCenter(ROOT.position.x + 90, ROOT.position.y + 30, { zoom: 1.15, duration: 900 })
      } else if (phase === 'expand') {
        rf.fitView({ duration: 1000, padding: 0.28 })
      } else if (phase === 'heatmap') {
        rf.fitView({ duration: 900, padding: 0.22 })
      } else if (phase === 'drilldown' || phase === 'patch') {
        rf.setCenter(660, 250, { zoom: 1.05, duration: 1100 })
      }
    }, 60)
    return () => clearTimeout(t)
  }, [phase, rf])

  return null
}

// animated gradient defs + streaming dash keyframes for the connectors
function ConnectorDefs() {
  const stops: Record<Heat | 'neutral', [string, string]> = {
    teal: ['#0891b2', '#22d3ee'],
    purple: ['#7c3aed', '#c084fc'],
    amber: ['#d97706', '#fbbf24'],
    coral: ['#e11d48', '#fb7185'],
    neutral: ['#475569', '#94a3b8'],
  }
  return (
    <svg aria-hidden width="0" height="0" className="absolute">
      <defs>
        {(Object.keys(stops) as (Heat | 'neutral')[]).map((k) => {
          const [a, b] = stops[k]
          return (
            <linearGradient key={k} id={gradientId(k)} x1="0%" y1="0%" x2="100%" y2="0%">
              <stop offset="0%" stopColor={a} stopOpacity="0.35" />
              <stop offset="50%" stopColor={b} stopOpacity="1" />
              <stop offset="100%" stopColor={a} stopOpacity="0.35" />
            </linearGradient>
          )
        })}
      </defs>
    </svg>
  )
}

function Canvas({ phase }: { phase: Phase }) {
  const nodes = useMemo(() => buildNodes(phase), [phase])
  const edges = useMemo(() => buildEdges(phase), [phase])

  const drilled = idx(phase) >= idx('drilldown')
  const heatOn = idx(phase) >= idx('heatmap')

  return (
    <div className="relative h-full w-full overflow-hidden">
      <style>{`
        .hapr-edge .react-flow__edge-path {
          stroke-dasharray: 10 14;
          animation: hapr-stream 1s linear infinite;
        }
        .hapr-edge-dim .react-flow__edge-path { animation-duration: 3s; }
        @keyframes hapr-stream { to { stroke-dashoffset: -48; } }
      `}</style>

      {/* deep-space atmospheric background */}
      <div
        aria-hidden
        className="pointer-events-none absolute inset-0 z-0"
        style={{
          background:
            'radial-gradient(circle at 30% 40%, rgba(6,182,212,0.12), transparent 50%), radial-gradient(circle at 70% 55%, rgba(244,63,94,0.12), transparent 50%), radial-gradient(circle at 52% 20%, rgba(168,85,247,0.08), transparent 55%), #030712',
        }}
      />
      {/* high-tech grid overlay */}
      <div
        aria-hidden
        className="pointer-events-none absolute inset-0 z-0"
        style={{
          backgroundImage:
            'linear-gradient(rgba(148,163,184,1) 1px, transparent 1px), linear-gradient(90deg, rgba(148,163,184,1) 1px, transparent 1px)',
          backgroundSize: '30px 30px',
          opacity: 0.03,
        }}
      />
      {/* culprit heat wash that intensifies through the run */}
      <motion.div
        aria-hidden
        className="pointer-events-none absolute inset-0 z-0"
        style={{
          background: 'radial-gradient(45% 42% at 62% 42%, rgba(244,63,94,0.18), transparent 65%)',
        }}
        animate={{ opacity: drilled ? 1 : heatOn ? 0.6 : 0 }}
        transition={{ duration: 1.2, ease: 'easeInOut' }}
      />
      {/* vignette for depth */}
      <div
        aria-hidden
        className="pointer-events-none absolute inset-0 z-0"
        style={{
          background: 'radial-gradient(120% 120% at 50% 50%, transparent 52%, rgba(1,4,12,0.7) 100%)',
        }}
      />

      <ConnectorDefs />

      <ReactFlow
        nodes={nodes}
        edges={edges}
        nodeTypes={nodeTypes}
        fitView
        fitViewOptions={{ padding: 0.3 }}
        minZoom={0.4}
        maxZoom={1.8}
        proOptions={{ hideAttribution: true }}
        nodesDraggable={false}
        nodesConnectable={false}
        elementsSelectable={false}
        panOnScroll
        zoomOnScroll={false}
        className="relative z-10 [&_.react-flow__pane]:cursor-grab"
        style={{ background: 'transparent' }}
      >
        <CameraController phase={phase} />
      </ReactFlow>
    </div>
  )
}

export function FlowCanvas({ phase }: { phase: Phase }) {
  return (
    <ReactFlowProvider>
      <Canvas phase={phase} />
    </ReactFlowProvider>
  )
}
