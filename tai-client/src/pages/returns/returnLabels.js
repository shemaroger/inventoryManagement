export const REFUND_METHOD_LABEL = {
  CASH: 'Cash',
  MOBILE_MONEY: 'Mobile money',
  BANK_TRANSFER: 'Bank transfer',
  ACCOUNT_CREDIT: 'Account credit',
}

export const CONDITION_LABEL = {
  RESTOCK: 'Back to stock',
  DAMAGED: 'Damaged — write off',
}

// Account credit only exists where there's a receivable/payable to credit against: CREDIT sales
// and CREDIT purchase orders. The backend enforces this too; this just avoids offering it.
export function refundOptions(paymentType) {
  const money = ['CASH', 'MOBILE_MONEY', 'BANK_TRANSFER']
  const all = paymentType === 'CREDIT' ? ['ACCOUNT_CREDIT', ...money] : money
  return all.map((value) => ({ value, label: REFUND_METHOD_LABEL[value] }))
}

// A reversal of a part-paid CREDIT sale settles two ways at once; everything else one way.
// Supplier returns have no credited/refunded split, so fall back to the refund method.
export function settlementLabel(r) {
  const credited = Number(r.creditedAmount ?? 0)
  const refunded = Number(r.refundedAmount ?? 0)
  if (credited > 0 && refunded > 0) return `Account credit + ${REFUND_METHOD_LABEL[r.refundMethod]}`
  return REFUND_METHOD_LABEL[r.refundMethod]
}

export function returnedByLine(returns, lineKey) {
  const totals = {}
  for (const r of returns) {
    for (const l of r.lines) {
      totals[l[lineKey]] = (totals[l[lineKey]] || 0) + Number(l.quantity)
    }
  }
  return totals
}
