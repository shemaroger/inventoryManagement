import { useEffect, useState } from 'react'
import axiosClient from '../../api/axiosClient'
import Modal from '../../components/ui/Modal'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import Button from '../../components/ui/Button'

export default function CreatePoFromRequestModal({ open, onClose, onSubmit, saving, request }) {
  const [suppliers, setSuppliers] = useState([])
  const [supplierId, setSupplierId] = useState('')
  const [paymentType, setPaymentType] = useState('CREDIT')
  const [unitCosts, setUnitCosts] = useState({})
  const [error, setError] = useState(null)

  const lines = (request?.lines || []).filter((l) => Number(l.approvedQuantity) > 0)

  useEffect(() => {
    if (!open || !request) return
    axiosClient.get('/suppliers').then((res) => setSuppliers(res.data.data.filter((s) => s.active))).catch(() => {})
    setSupplierId('')
    setPaymentType('CREDIT')
    setUnitCosts(Object.fromEntries(request.lines.map((l) => [l.id, String(Number(l.unitCost ?? 0))])))
    setError(null)
  }, [open, request])

  function handleSubmit(e) {
    e.preventDefault()
    if (!supplierId) {
      setError('Choose a supplier')
      return
    }
    onSubmit({
      supplierId: Number(supplierId),
      paymentType,
      lines: lines.map((l) => ({ lineId: l.id, unitCost: Number(unitCosts[l.id] || 0) })),
    })
  }

  const total = lines.reduce((sum, l) => sum + Number(l.approvedQuantity) * Number(unitCosts[l.id] || 0), 0)

  return (
    <Modal
      open={open}
      onClose={onClose}
      size="lg"
      title={`Purchase order from ${request?.requestNumber || ''}`}
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={saving}>
            Cancel
          </Button>
          <Button type="submit" form="po-from-request-form" loading={saving}>
            Create draft PO
          </Button>
        </>
      }
    >
      <form id="po-from-request-form" onSubmit={handleSubmit} className="space-y-4">
        <p className="text-sm text-navy-500">
          Creates a DRAFT purchase order for {request?.warehouseName} with the approved quantities. You'll still submit and receive it
          through Purchase Orders.
        </p>
        <div className="grid gap-4 sm:grid-cols-2">
          <Select label="Supplier" value={supplierId} onChange={(e) => setSupplierId(e.target.value)} error={error}>
            <option value="">— Select —</option>
            {suppliers.map((s) => (
              <option key={s.id} value={s.id}>{s.name}</option>
            ))}
          </Select>
          <Select label="Payment terms" value={paymentType} onChange={(e) => setPaymentType(e.target.value)}>
            <option value="CREDIT">On account (credit)</option>
            <option value="CASH">Cash</option>
          </Select>
        </div>
        <div className="space-y-2">
          {lines.map((l) => (
            <div key={l.id} className="flex items-center justify-between gap-3 rounded-md border border-navy-100 p-3">
              <div className="min-w-0">
                <p className="text-sm font-medium text-navy-800">{l.productName}</p>
                <p className="text-xs text-navy-400">{Number(l.approvedQuantity)} approved</p>
              </div>
              <Input
                aria-label={`Unit cost of ${l.productName}`}
                type="number"
                step="0.01"
                min="0"
                value={unitCosts[l.id] ?? ''}
                onChange={(e) => setUnitCosts((prev) => ({ ...prev, [l.id]: e.target.value }))}
                className="w-32"
              />
            </div>
          ))}
        </div>
        <p className="text-right text-sm text-navy-600">
          Order value: <span className="font-semibold tabular-nums text-navy-800">{total.toFixed(2)}</span> <span className="text-navy-400">excl. VAT</span>
        </p>
      </form>
    </Modal>
  )
}
