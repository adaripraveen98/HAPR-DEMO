export type Phase = 'idle' | 'expand' | 'heatmap' | 'drilldown' | 'patch'

export const PHASE_ORDER: Phase[] = ['idle', 'expand', 'heatmap', 'drilldown', 'patch']

export const PHASE_META: Record<Phase, { label: string; hint: string }> = {
  idle: { label: 'Standby', hint: 'Repository root indexed. Awaiting execution.' },
  expand: { label: 'Mapping', hint: 'Exploding module graph from root project.' },
  heatmap: { label: 'Heatmap Scan', hint: 'Propagating suspicion scores across modules.' },
  drilldown: { label: 'Drilldown', hint: 'Isolating the highest-suspicion module.' },
  patch: { label: 'Patch Reveal', hint: 'Root cause located. Diff generated.' },
}

export type Heat = 'teal' | 'purple' | 'amber' | 'coral'

export function heatForScore(score: number): Heat {
  if (score >= 0.8) return 'coral'
  if (score >= 0.5) return 'amber'
  if (score >= 0.3) return 'purple'
  return 'teal'
}

export const HEAT_HEX: Record<Heat, string> = {
  teal: '#2dd4bf',
  purple: '#8b7cf6',
  amber: '#f5a524',
  coral: '#fb4e62',
}

export type FolderDef = {
  id: string
  label: string
  score: number
  position: { x: number; y: number }
}

export const ROOT = {
  id: 'root',
  label: 'hapr-engine',
  position: { x: 0, y: 360 },
}

/** Modules that explode out of the root during the expand phase. */
export const FOLDERS: FolderDef[] = [
  { id: 'auth', label: 'src/auth', score: 0.12, position: { x: 360, y: 40 } },
  { id: 'payments', label: 'src/payments', score: 0.94, position: { x: 400, y: 210 } },
  { id: 'core', label: 'src/core', score: 0.34, position: { x: 380, y: 380 } },
  { id: 'api', label: 'src/api', score: 0.22, position: { x: 360, y: 545 } },
  { id: 'utils', label: 'src/utils', score: 0.58, position: { x: 330, y: 700 } },
]

/** The culprit module that suspicion converges on. */
export const CULPRIT_ID = 'payments'

export type FileDef = {
  id: string
  label: string
  score: number
  culprit?: boolean
  position: { x: number; y: number }
}

/** .java files revealed when drilling into the culprit module. */
export const FILES: FileDef[] = [
  { id: 'f-processor', label: 'PaymentProcessor.java', score: 0.97, culprit: true, position: { x: 780, y: 90 } },
  { id: 'f-validator', label: 'TransactionValidator.java', score: 0.41, position: { x: 800, y: 235 } },
  { id: 'f-converter', label: 'CurrencyConverter.java', score: 0.63, position: { x: 780, y: 380 } },
]

export type LogEntry = {
  id: string
  phase: Phase
  t: string
  level: 'info' | 'warn' | 'crit' | 'ok'
  text: string
}

export const LOG_TIMELINE: LogEntry[] = [
  { id: 'l0', phase: 'idle', t: '00:00.02', level: 'info', text: 'session attached · hapr-engine@main' },
  { id: 'l1', phase: 'idle', t: '00:00.11', level: 'info', text: 'indexed 1 root · 5 modules · 214 files' },
  { id: 'l2', phase: 'expand', t: '00:00.44', level: 'info', text: 'exploding dependency graph from root' },
  { id: 'l3', phase: 'expand', t: '00:00.71', level: 'info', text: 'resolved 5 first-level modules' },
  { id: 'l4', phase: 'heatmap', t: '00:01.28', level: 'info', text: 'running spectral suspicion pass' },
  { id: 'l5', phase: 'heatmap', t: '00:01.52', level: 'warn', text: 'src/utils flagged · score 0.58' },
  { id: 'l6', phase: 'heatmap', t: '00:01.63', level: 'crit', text: 'src/payments flagged · score 0.94' },
  { id: 'l7', phase: 'drilldown', t: '00:02.09', level: 'info', text: 'hard-focus → src/payments' },
  { id: 'l8', phase: 'drilldown', t: '00:02.40', level: 'info', text: 'unpacked 3 .java units' },
  { id: 'l9', phase: 'drilldown', t: '00:02.58', level: 'crit', text: 'PaymentProcessor.java · score 0.97' },
  { id: 'l10', phase: 'patch', t: '00:03.12', level: 'ok', text: 'root cause isolated · line 148' },
  { id: 'l11', phase: 'patch', t: '00:03.19', level: 'ok', text: 'patch synthesized · 4 changes' },
]

export type DiffLine = {
  n: number
  type: 'ctx' | 'add' | 'del'
  text: string
}

export const PATCH = {
  file: 'src/payments/PaymentProcessor.java',
  summary:
    'Amounts were multiplied using double arithmetic, so fractional cents drifted on high-volume settlements. Switched to BigDecimal with an explicit rounding scale.',
  method: 'settle(TransactionBatch batch)',
  lines: [
    { n: 144, type: 'ctx', text: '  public Money settle(TransactionBatch batch) {' },
    { n: 145, type: 'ctx', text: '    Money total = Money.zero(batch.currency());' },
    { n: 146, type: 'ctx', text: '    for (Line line : batch.lines()) {' },
    { n: 147, type: 'del', text: '      double amount = line.qty() * line.unitPrice();' },
    { n: 148, type: 'del', text: '      total = total.plus(amount);' },
    { n: 147, type: 'add', text: '      BigDecimal amount = BigDecimal.valueOf(line.qty())' },
    { n: 148, type: 'add', text: '          .multiply(line.unitPrice())' },
    { n: 149, type: 'add', text: '          .setScale(2, RoundingMode.HALF_EVEN);' },
    { n: 150, type: 'add', text: '      total = total.plus(Money.of(amount, batch.currency()));' },
    { n: 151, type: 'ctx', text: '    }' },
    { n: 152, type: 'ctx', text: '    return total;' },
    { n: 153, type: 'ctx', text: '  }' },
  ] as DiffLine[],
}
