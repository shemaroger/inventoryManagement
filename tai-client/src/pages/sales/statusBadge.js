export const SALE_STATUS_VARIANT = {
  QUOTATION: 'neutral',
  CONFIRMED: 'navy',
  COMPLETED: 'success',
  CANCELLED: 'danger',
  REVERSED: 'orange',
}

export const SALE_STATUS_LABEL = {
  QUOTATION: 'Quotation',
  CONFIRMED: 'Confirmed',
  COMPLETED: 'Completed',
  CANCELLED: 'Cancelled',
  REVERSED: 'Reversed',
}

export const PAYMENT_TYPE_VARIANT = {
  CASH: 'success',
  CREDIT: 'orange',
  PARTIAL: 'navy',
}

// A credit sale with part paid straight away shows as "Partial".
export function paymentKind(sale) {
  if (sale.paymentType === 'CREDIT' && Number(sale.depositAmount) > 0) return 'PARTIAL'
  return sale.paymentType
}

export const PAYMENT_TYPE_LABEL = { CASH: 'Cash', CREDIT: 'Credit', PARTIAL: 'Partial' }

export const METHOD_LABEL = { CASH: 'cash', MOBILE_MONEY: 'mobile money', BANK_TRANSFER: 'bank transfer' }

// Nothing has moved yet, so the sale can still be changed.
export const isEditable = (sale) => sale.status === 'QUOTATION' || sale.status === 'CONFIRMED'
