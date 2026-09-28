import { useEffect, useState } from 'react'
import { AlertTriangle } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import Modal from '../../components/ui/Modal'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import Button from '../../components/ui/Button'

// Shows the server's own reversal preview (what goes back to stock, how much is cleared from the
// customer's account and how much must be refunded) before anything is posted.
export default function ReverseSaleModal({ open, onClose, onSubmit, saving, sale }) {
  const [preview, setPreview] = useState(null)
  const [previewError, setPreviewError] = useState(null)
  const [refundMethod, setRefundMethod] = useState('CASH')
  const [reason, setReason] = useState('')
  const [reversalDate, setReversalDate] = useState(() => new Date().toISOString().slice(0, 10))
  const [error, setError] = useState(null)

  useEffect(() => {
    if (!open) return
    setPreview(null)
    setPreviewError(null)
    setRefundMethod('CASH')
    setReason('')
    setReversalDate(new Date().toISOString().slice(0, 10))
    setError(null)
    axiosClient
      .get(`/sales/${sale.id}/reversal-preview`)
      .then((res) => setPreview(res.data.data))
      .catch((err) => setPreviewError(err.response?.data?.message || 'Failed to load reversal preview'))
  }, [open, sale.id])

  function handleSubmit(e) {
    e.preventDefault()
    if (!reason.trim()) {
      setError('Say why this sale is being reversed')
      return
    }
    onSubmit({
      reason: reason.trim(),
      reversalDate,
      refundMethod: preview?.refundRequired ? refundMethod : null,
    })
  }

  const money = (n) => Number(n).toFixed(2)

  return (
    <Modal
      open={open}
      onClose={onClose}
      size="lg"
      title={`Reverse ${sale.invoiceNumber || `Sale #${sale.id}`}`}
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={saving}>
            Cancel
          </Button>
          <Button type="submit" form="reverse-sale-form" variant="danger" loading={saving} disabled={!preview}>
            Reverse sale
          </Button>
        </>
      }
    >
      <form id="reverse-sale-form" onSubmit={handleSubmit} className="space-y-4">
        <p className="flex items-start gap-2 rounded-md border border-orange-200 bg-orange-50 px-3 py-2 text-sm text-orange-700">
          <AlertTriangle size={16} className="mt-0.5 shrink-0" />
          This cancels the whole sale with a credit note. It can't be undone — use it for sales recorded by mistake.
          For goods a customer brought back, use Return items instead.
        </p>

        {previewError && <p className="text-sm text-red-600">{previewError}</p>}
        {!preview && !previewError && <div className="h-24 animate-pulse rounded-md bg-navy-100" />}

        {preview && (
          <>
            <div>
              <p className="mb-2 text-sm font-medium text-navy-700">Goods returned to {sale.warehouseName}</p>
              <ul className="space-y-1 rounded-md border border-navy-100 p-3 text-sm text-navy-600">
                {preview.lines.map((l) => (
                  <li key={l.saleLineId} className="flex justify-between gap-3">
                    <span>{Number(l.quantity)} × {l.productName}</span>
                    <span className="tabular-nums">{money(l.lineTotal)}</span>
                  </li>
                ))}
              </ul>
            </div>

            <dl className="grid grid-cols-2 gap-x-4 gap-y-1 text-sm">
              <dt className="text-navy-500">Subtotal</dt>
              <dd className="text-right tabular-nums text-navy-700">{money(preview.subtotal)}</dd>
              <dt className="text-navy-500">VAT</dt>
              <dd className="text-right tabular-nums text-navy-700">{money(preview.vatAmount)}</dd>
              <dt className="font-medium text-navy-700">Credit note total</dt>
              <dd className="text-right font-semibold tabular-nums text-navy-800">{money(preview.totalAmount)}</dd>
              {Number(preview.creditedAmount) > 0 && (
                <>
                  <dt className="text-navy-500">Cleared from {sale.customerName}'s account</dt>
                  <dd className="text-right tabular-nums text-navy-700">{money(preview.creditedAmount)}</dd>
                </>
              )}
              {preview.refundRequired && (
                <>
                  <dt className="text-navy-500">Refunded to the customer</dt>
                  <dd className="text-right tabular-nums text-navy-700">{money(preview.refundAmount)}</dd>
                </>
              )}
            </dl>

            <div className="grid gap-4 sm:grid-cols-2">
              {preview.refundRequired && (
                <Select label="Refund by" value={refundMethod} onChange={(e) => setRefundMethod(e.target.value)}>
                  <option value="CASH">Cash</option>
                  <option value="MOBILE_MONEY">Mobile money</option>
                  <option value="BANK_TRANSFER">Bank transfer</option>
                </Select>
              )}
              <Input
                label="Reversal date"
                type="date"
                value={reversalDate}
                max={new Date().toISOString().slice(0, 10)}
                onChange={(e) => setReversalDate(e.target.value)}
              />
            </div>
            <Input
              label="Reason"
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              placeholder="e.g. Recorded against the wrong customer"
              maxLength={500}
              error={error}
            />
          </>
        )}
      </form>
    </Modal>
  )
}
