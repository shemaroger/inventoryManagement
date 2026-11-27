export const STATUS = {
  IN_USE: ['success', 'In use'],
  DISPOSED: ['neutral', 'Disposed'],
  VOIDED: ['danger', 'Deleted'],
}

export const PAID_BY_LABEL = { CASH: 'Cash', MOBILE_MONEY: 'Mobile money', BANK_TRANSFER: 'Bank transfer' }

export const money = (n) => Number(n || 0).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })

// "2026-11" → "November 2026"
export function monthLabel(ym) {
  if (!ym) return ''
  const [y, m] = String(ym).split('-').map(Number)
  return new Date(y, m - 1, 1).toLocaleDateString('en-GB', { month: 'long', year: 'numeric' })
}

// 48 → "4 years", 30 → "2 years 6 months"
export function lifeLabel(months) {
  if (!months) return 'Not depreciated'
  const y = Math.floor(months / 12)
  const m = months % 12
  return [y && `${y} year${y === 1 ? '' : 's'}`, m && `${m} month${m === 1 ? '' : 's'}`].filter(Boolean).join(' ')
}

export const todayIso = () => {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}
