export const PAID_BY_LABEL = { CASH: 'Cash', MOBILE_MONEY: 'Mobile money', BANK_TRANSFER: 'Bank transfer' }

export const money = (n) => Number(n || 0).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })

const iso = (d) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`

export const today = () => iso(new Date())

// Start and end dates of a named period.
export function periodRange(period) {
  const now = new Date()
  const y = now.getFullYear()
  const m = now.getMonth()
  switch (period) {
    case 'LAST_MONTH':
      return { from: iso(new Date(y, m - 1, 1)), to: iso(new Date(y, m, 0)) }
    case 'THIS_YEAR':
      return { from: iso(new Date(y, 0, 1)), to: iso(new Date(y, 11, 31)) }
    case 'THIS_MONTH':
    default:
      return { from: iso(new Date(y, m, 1)), to: iso(new Date(y, m + 1, 0)) }
  }
}

// The VAT inside a VAT-inclusive amount at 18%.
export const vatIn = (amount) => Math.round((Number(amount) * 18 / 118) * 100) / 100
