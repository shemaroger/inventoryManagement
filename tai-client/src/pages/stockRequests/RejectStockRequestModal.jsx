import { useEffect, useState } from 'react'
import Modal from '../../components/ui/Modal'
import Input from '../../components/ui/Input'
import Button from '../../components/ui/Button'

export default function RejectStockRequestModal({ open, onClose, onSubmit, saving, request }) {
  const [reason, setReason] = useState('')
  const [error, setError] = useState(null)

  useEffect(() => {
    if (open) {
      setReason('')
      setError(null)
    }
  }, [open])

  function handleSubmit(e) {
    e.preventDefault()
    if (!reason.trim()) {
      setError('Give the requester a reason')
      return
    }
    onSubmit({ reason: reason.trim() })
  }

  return (
    <Modal
      open={open}
      onClose={onClose}
      title={`Reject ${request?.requestNumber || ''}`}
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={saving}>
            Cancel
          </Button>
          <Button type="submit" form="reject-stock-request-form" variant="danger" loading={saving}>
            Reject
          </Button>
        </>
      }
    >
      <form id="reject-stock-request-form" onSubmit={handleSubmit} className="space-y-4">
        {request?.source === 'AUTO' && (
          <p className="text-sm text-navy-500">
            The matching reorder suggestions are dismissed, and these products won't be auto-requested again for a week.
          </p>
        )}
        <Input label="Reason" value={reason} onChange={(e) => setReason(e.target.value)} error={error} maxLength={500} placeholder="e.g. Enough stock arriving on PO #41" />
      </form>
    </Modal>
  )
}
