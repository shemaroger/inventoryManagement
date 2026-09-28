import { useEffect, useState } from 'react'
import Modal from '../../components/ui/Modal'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import Button from '../../components/ui/Button'
import { CONDITION_LABEL } from './returnLabels'

/**
 * Shared by customer returns (with a per-line RESTOCK/DAMAGED condition) and returns to
 * suppliers (no condition — the goods leave). `lines` are
 * { id, productName, productSku, returnable, unitAmount }.
 */
export default function ReturnGoodsModal({
  open,
  onClose,
  onSubmit,
  saving,
  title,
  intro,
  lines,
  showCondition,
  refundOptions,
  refundLabel,
  submitLabel,
}) {
  const returnableLines = lines.filter((l) => l.returnable > 0)
  const [quantities, setQuantities] = useState({})
  const [conditions, setConditions] = useState({})
  const [refundMethod, setRefundMethod] = useState('')
  const [reason, setReason] = useState('')
  const [returnDate, setReturnDate] = useState(() => new Date().toISOString().slice(0, 10))
  const [error, setError] = useState(null)

  useEffect(() => {
    if (open) {
      setQuantities({})
      setConditions({})
      setRefundMethod(refundOptions[0]?.value || '')
      setReason('')
      setReturnDate(new Date().toISOString().slice(0, 10))
      setError(null)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open])

  const selected = returnableLines
    .map((l) => ({ line: l, quantity: Number(quantities[l.id] || 0) }))
    .filter((s) => s.quantity > 0)
  const estimatedNet = selected.reduce((sum, s) => sum + s.quantity * s.line.unitAmount, 0)

  function handleSubmit(e) {
    e.preventDefault()
    if (selected.length === 0) {
      setError('Enter a quantity for at least one line')
      return
    }
    for (const { line, quantity } of selected) {
      if (quantity > line.returnable) {
        setError(`Only ${line.returnable} of ${line.productName} can still be returned`)
        return
      }
    }
    if (!reason.trim()) {
      setError('Give a reason for the return')
      return
    }
    onSubmit({
      returnDate,
      refundMethod,
      reason: reason.trim(),
      lines: selected.map(({ line, quantity }) => ({
        lineId: line.id,
        quantity,
        condition: conditions[line.id] || 'RESTOCK',
      })),
    })
  }

  return (
    <Modal
      open={open}
      onClose={onClose}
      size="lg"
      title={title}
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={saving}>
            Cancel
          </Button>
          <Button type="submit" form="return-goods-form" loading={saving}>
            {submitLabel}
          </Button>
        </>
      }
    >
      <form id="return-goods-form" onSubmit={handleSubmit} className="space-y-4">
        {intro && <p className="text-sm text-navy-500">{intro}</p>}

        {returnableLines.length === 0 ? (
          <p className="rounded-md bg-navy-50 px-3 py-4 text-center text-sm text-navy-500">Everything on this document has already been returned.</p>
        ) : (
          <div className="space-y-3">
            {returnableLines.map((l) => (
              <div key={l.id} className="flex flex-col gap-3 rounded-md border border-navy-100 p-3 sm:flex-row sm:items-center sm:justify-between">
                <div className="min-w-0">
                  <p className="text-sm font-medium text-navy-800">{l.productName}</p>
                  <p className="text-xs text-navy-400">
                    {l.productSku} · up to {l.returnable} returnable · {Number(l.unitAmount).toFixed(2)} each (excl. VAT)
                  </p>
                </div>
                <div className="flex gap-2">
                  {showCondition && (
                    <Select
                      aria-label={`Condition of ${l.productName}`}
                      value={conditions[l.id] || 'RESTOCK'}
                      onChange={(e) => setConditions((prev) => ({ ...prev, [l.id]: e.target.value }))}
                      className="w-48"
                    >
                      {Object.entries(CONDITION_LABEL).map(([value, label]) => (
                        <option key={value} value={value}>{label}</option>
                      ))}
                    </Select>
                  )}
                  <Input
                    aria-label={`Quantity of ${l.productName} to return`}
                    type="number"
                    step="0.01"
                    min="0"
                    max={l.returnable}
                    placeholder="0"
                    value={quantities[l.id] ?? ''}
                    onChange={(e) => setQuantities((prev) => ({ ...prev, [l.id]: e.target.value }))}
                    className="w-24"
                  />
                </div>
              </div>
            ))}
          </div>
        )}

        <div className="grid gap-4 sm:grid-cols-2">
          <Select label={refundLabel} value={refundMethod} onChange={(e) => setRefundMethod(e.target.value)}>
            {refundOptions.map((o) => (
              <option key={o.value} value={o.value}>{o.label}</option>
            ))}
          </Select>
          <Input label="Return date" type="date" value={returnDate} max={new Date().toISOString().slice(0, 10)} onChange={(e) => setReturnDate(e.target.value)} />
        </div>
        <Input label="Reason" value={reason} onChange={(e) => setReason(e.target.value)} placeholder="e.g. Wrong size delivered" maxLength={500} />

        {selected.length > 0 && (
          <p className="text-right text-sm text-navy-600">
            Estimated value: <span className="font-semibold tabular-nums text-navy-800">{(estimatedNet * 1.18).toFixed(2)}</span>{' '}
            <span className="text-navy-400">incl. 18% VAT</span>
          </p>
        )}
        {error && <p className="text-sm text-red-600">{error}</p>}
      </form>
    </Modal>
  )
}
