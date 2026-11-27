// Checks the lines; returns { key: message } for anything wrong.
export function validatePaidWith(parts, { cashSale, total, needsAccount }) {
  const errs = {}
  parts.forEach((p, i) => {
    if (needsAccount(p) && !p.accountId) {
      errs[`paid-${i}-account`] = p.method === 'MOBILE_MONEY' ? 'Choose the number that received it' : 'Choose the account that received it'
    }
  })
  const total2 = Math.round(total * 100) / 100
  const entered = parts.reduce((sum, p) => sum + (Number(p.amount) || 0), 0)
  const blanks = parts.map((p, i) => (p.amount === '' || p.amount == null ? i : -1)).filter((i) => i >= 0)

  if (cashSale) {
    if (parts.length === 1) return errs
    parts.forEach((p, i) => {
      if (p.amount !== '' && Number(p.amount) <= 0) errs[`paid-${i}-amount`] = 'Must be more than 0'
    })
    blanks.slice(1).forEach((i) => (errs[`paid-${i}-amount`] = 'Enter an amount — only one line can take the rest'))
    if (blanks.length === 0 && Math.abs(entered - total2) > 0.005) {
      errs.paidWith = `The payments add up to ${entered.toFixed(2)} but the total is ${total2.toFixed(2)} — leave one amount empty to take the rest, or use Partial`
    } else if (blanks.length > 0 && entered >= total2 - 0.005) {
      errs.paidWith = `The amounts entered already cover the total of ${total2.toFixed(2)} — remove the empty line`
    }
    return errs
  }

  parts.forEach((p, i) => {
    if (!(Number(p.amount) > 0)) errs[`paid-${i}-amount`] = 'Enter how much'
  })
  if (entered >= total2 - 0.005 && entered > 0) {
    errs.paidWith = 'What is paid now must be less than the total — use Cash if paid in full'
  }
  return errs
}
