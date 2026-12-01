import { isoDate } from '../../utils/dates'

const num = (n, digits) => Number(n).toLocaleString(undefined, { minimumFractionDigits: digits, maximumFractionDigits: digits })

// A cell as people read it: 1,250,000.00 · 12.5 · 18.2% · 2026-11-28 14:05.
export function formatCell(value, type) {
  if (value === null || value === undefined || value === '') return type === 'TEXT' ? '' : '—'
  switch (type) {
    case 'MONEY':
      return num(value, 2)
    case 'QTY':
      return Number(value).toLocaleString(undefined, { maximumFractionDigits: 2 })
    case 'INT':
      return Number(value).toLocaleString(undefined, { maximumFractionDigits: 0 })
    case 'PERCENT':
      return `${num(value, 1)}%`
    case 'DATE':
      return String(value).replace('T', ' ').slice(0, 16)
    default:
      return String(value)
  }
}

export const isNumeric = (type) => ['MONEY', 'QTY', 'INT', 'PERCENT'].includes(type)

// Named periods → dates. Weeks start on Monday.
export const PERIOD_PRESETS = [
  ['TODAY', 'Today'],
  ['YESTERDAY', 'Yesterday'],
  ['THIS_WEEK', 'This week'],
  ['THIS_MONTH', 'This month'],
  ['LAST_MONTH', 'Last month'],
  ['THIS_QUARTER', 'This quarter'],
  ['THIS_YEAR', 'This year'],
  ['LAST_YEAR', 'Last year'],
  ['CUSTOM', 'Choose dates'],
]

export function presetRange(preset) {
  const now = new Date()
  const y = now.getFullYear()
  const m = now.getMonth()
  const d = now.getDate()
  const day = (yy, mm, dd) => isoDate(new Date(yy, mm, dd))
  switch (preset) {
    case 'TODAY':
      return { from: day(y, m, d), to: day(y, m, d) }
    case 'YESTERDAY':
      return { from: day(y, m, d - 1), to: day(y, m, d - 1) }
    case 'THIS_WEEK': {
      const back = (now.getDay() + 6) % 7
      return { from: day(y, m, d - back), to: day(y, m, d) }
    }
    case 'LAST_MONTH':
      return { from: day(y, m - 1, 1), to: day(y, m, 0) }
    case 'THIS_QUARTER':
      return { from: day(y, Math.floor(m / 3) * 3, 1), to: day(y, m, d) }
    case 'THIS_YEAR':
      return { from: day(y, 0, 1), to: day(y, m, d) }
    case 'LAST_YEAR':
      return { from: day(y - 1, 0, 1), to: day(y - 1, 11, 31) }
    case 'THIS_MONTH':
    default:
      return { from: day(y, m, 1), to: day(y, m, d) }
  }
}

// How a figure moved since the period before: "▲ 12.4%". Percentages compare as points.
export function change(h) {
  if (h.previous === null || h.previous === undefined || h.value === null || h.value === undefined) return null
  const now = Number(h.value)
  const before = Number(h.previous)
  const diff = now - before
  if (diff === 0) return { diff: 0, text: 'no change' }
  if (h.type === 'PERCENT') return { diff, text: `${Math.abs(diff).toFixed(1)} pts` }
  if (before === 0) return { diff, text: 'new' }
  // A loss turning into a profit (or the reverse) isn't a percentage change.
  if (before < 0 !== now < 0) return { diff, text: now >= 0 ? 'back above zero' : 'now below zero' }
  const ratio = Math.abs(now / before)
  if (ratio >= 10) return { diff, text: `×${ratio.toLocaleString(undefined, { maximumFractionDigits: 0 })}` }
  if (ratio <= 0.1) return { diff, text: `÷${(1 / ratio).toLocaleString(undefined, { maximumFractionDigits: 0 })}` }
  return { diff, text: `${Math.abs((diff / Math.abs(before)) * 100).toFixed(1)}%` }
}
