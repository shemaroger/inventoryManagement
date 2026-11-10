import { useEffect, useState } from 'react'
import Modal from '../../components/ui/Modal'
import Input from '../../components/ui/Input'
import Button from '../../components/ui/Button'

// The approver can lower (or zero, to drop) any line before approving.
export default function ApproveStockRequestModal({ open, onClose, onSubmit, saving, request }) {
  const [quantities, setQuantities] = useState({})
  const [note, setNote] = useState('')
  const [error, setError] = useState(null)

  useEffect(() => {
    if (!open || !request) return
    setQuantities(Object.fromEntries(request.lines.map((l) => [l.id, String(Number(l.requestedQuantity))])))
    setNote('')
    setError(null)
  }, [open, request])

  function handleSubmit(e) {
    e.preventDefault()
    const lines = request.lines.map((l) => ({ lineId: l.id, approvedQuantity: Number(quantities[l.id] || 0) }))
    if (lines.some((l) => l.approvedQuantity < 0)) {
      setError('Quantities cannot be negative')
      return
    }
    if (!lines.some((l) => l.approvedQuantity > 0)) {
      setError('Approve at least one line — or reject the request instead')
      return
    }
    onSubmit({ note: note.trim() || null, lines })
  }

  return (
    <Modal
      open={open}
      onClose={onClose}
      size="lg"
      title={`Approve ${request?.requestNumber || ''}`}
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={saving}>
            Cancel
          </Button>
          <Button type="submit" form="approve-stock-request-form" loading={saving}>
            Approve
          </Button>
        </>
      }
    >
      <form id="approve-stock-request-form" onSubmit={handleSubmit} className="space-y-4">
        <p className="text-sm text-navy-500">Adjust quantities if needed. Set a line to 0 to leave it out of the purchase order.</p>
        <div className="space-y-3">
          {request?.lines.map((l) => (
            <div key={l.id} className="flex flex-col gap-2 rounded-md border border-navy-100 p-3 sm:flex-row sm:items-center sm:justify-between">
              <div className="min-w-0">
                <p className="text-sm font-medium text-navy-800">{l.productName}</p>
                <p className="text-xs text-navy-400">
                  Requested {Number(l.requestedQuantity)} · in stock {Number(l.currentStock)} · reorder level {Number(l.reorderLevel ?? 0)}
                </p>
              </div>
              <Input
                aria-label={`Approved quantity of ${l.productName}`}
                type="number"
                step="0.01"
                min="0"
                value={quantities[l.id] ?? ''}
                onChange={(e) => setQuantities((prev) => ({ ...prev, [l.id]: e.target.value }))}
                className="w-28"
              />
            </div>
          ))}
        </div>
        <Input label="Note" value={note} onChange={(e) => setNote(e.target.value)} placeholder="Optional" maxLength={500} />
        {error && <p className="text-sm text-red-600">{error}</p>}
      </form>
    </Modal>
  )
}
