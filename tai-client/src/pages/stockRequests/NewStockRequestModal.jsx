import { useEffect, useState } from 'react'
import { Plus, Trash2 } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import Modal from '../../components/ui/Modal'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import SearchableSelect from '../../components/ui/SearchableSelect'
import Button from '../../components/ui/Button'

const emptyLine = { productId: '', quantity: '' }

// With `request`, edits that pending request instead: same form, warehouse fixed, lines prefilled.
export default function NewStockRequestModal({ open, onClose, onSubmit, saving, request = null }) {
  const editing = request != null
  const [warehouses, setWarehouses] = useState([])
  const [products, setProducts] = useState([])
  const [stock, setStock] = useState([])
  const [warehouseId, setWarehouseId] = useState('')
  const [lines, setLines] = useState([{ ...emptyLine }])
  const [notes, setNotes] = useState('')
  const [error, setError] = useState(null)

  useEffect(() => {
    if (!open) return
    setWarehouseId(editing ? String(request.warehouseId) : '')
    setLines(
      editing
        ? request.lines.map((l) => ({ productId: String(l.productId), quantity: String(Number(l.requestedQuantity)) }))
        : [{ ...emptyLine }],
    )
    setNotes(editing ? request.notes || '' : '')
    setError(null)
    axiosClient.get('/warehouses').then((res) => setWarehouses(res.data.data.filter((w) => w.active))).catch(() => {})
    axiosClient
      .get('/products', { params: { size: 500 } })
      .then((res) => setProducts(res.data.data.content.filter((p) => p.active !== false)))
      .catch(() => {})
  }, [open]) // eslint-disable-line react-hooks/exhaustive-deps

  // Current stock in the chosen warehouse, so the requester can see what's actually on the shelf.
  useEffect(() => {
    if (!warehouseId) {
      setStock([])
      return
    }
    axiosClient.get(`/stock/warehouse/${warehouseId}`).then((res) => setStock(res.data.data)).catch(() => setStock([]))
  }, [warehouseId])

  function stockFor(productId) {
    const item = stock.find((s) => String(s.productId) === String(productId))
    return item ? Number(item.quantity) : 0
  }

  function updateLine(index, field, value) {
    setLines((prev) => prev.map((l, i) => (i === index ? { ...l, [field]: value } : l)))
  }

  function handleSubmit(e) {
    e.preventDefault()
    if (!warehouseId) {
      setError('Choose the warehouse that needs the stock')
      return
    }
    const filled = lines.filter((l) => l.productId)
    if (filled.length === 0) {
      setError('Add at least one product')
      return
    }
    if (filled.some((l) => !(Number(l.quantity) > 0))) {
      setError('Every product needs a quantity above zero')
      return
    }
    if (new Set(filled.map((l) => l.productId)).size !== filled.length) {
      setError('Each product can only appear once')
      return
    }
    onSubmit({
      warehouseId: Number(warehouseId),
      notes: notes.trim() || null,
      lines: filled.map((l) => ({ productId: Number(l.productId), quantity: Number(l.quantity) })),
    })
  }

  const productOptions = products.map((p) => ({ value: String(p.id), label: `${p.name} (${p.sku})` }))

  return (
    <Modal
      open={open}
      onClose={onClose}
      size="lg"
      title={editing ? `Edit ${request.requestNumber}` : 'New stock request'}
      footer={
        <>
          <Button variant="ghost" onClick={onClose} disabled={saving}>
            Cancel
          </Button>
          <Button type="submit" form="new-stock-request-form" loading={saving}>
            {editing ? 'Save changes' : 'Submit for approval'}
          </Button>
        </>
      }
    >
      <form id="new-stock-request-form" onSubmit={handleSubmit} className="space-y-4">
        {editing ? (
          <div className="rounded-md bg-navy-50 px-3 py-2 text-sm text-navy-600">
            Warehouse: <span className="font-medium text-navy-800">{request.warehouseName}</span>
            <span className="block text-xs text-navy-400">Change quantities, add or remove products, then save. It stays waiting for approval.</span>
          </div>
        ) : (
          <Select label="Warehouse" value={warehouseId} onChange={(e) => setWarehouseId(e.target.value)}>
            <option value="">— Select —</option>
            {warehouses.map((w) => (
              <option key={w.id} value={w.id}>{w.name}</option>
            ))}
          </Select>
        )}

        <div className="space-y-3">
          {lines.map((line, i) => {
            const product = products.find((p) => String(p.id) === String(line.productId))
            return (
              <div key={i} className="rounded-md border border-navy-100 p-3">
                <div className="grid grid-cols-1 gap-2 sm:grid-cols-[2fr_1fr_auto] sm:items-end">
                  <SearchableSelect
                    id={`sr-line-product-${i}`}
                    label={i === 0 ? 'Product' : undefined}
                    value={line.productId}
                    onChange={(value) => updateLine(i, 'productId', value)}
                    options={productOptions}
                    placeholder="Search products…"
                  />
                  <Input
                    id={`sr-line-qty-${i}`}
                    label={i === 0 ? 'Quantity' : undefined}
                    type="number"
                    step="0.01"
                    min="0"
                    value={line.quantity}
                    onChange={(e) => updateLine(i, 'quantity', e.target.value)}
                  />
                  <Button
                    type="button"
                    variant="ghost"
                    aria-label="Remove line"
                    onClick={() => setLines((prev) => prev.filter((_, idx) => idx !== i))}
                    disabled={lines.length === 1}
                    className="px-2"
                  >
                    <Trash2 size={14} />
                  </Button>
                </div>
                {product && warehouseId && (
                  <p className="mt-1 text-xs text-navy-400">
                    In stock: {stockFor(product.id)} · reorder level: {Number(product.reorderLevel ?? 0)}
                  </p>
                )}
              </div>
            )
          })}
          <Button type="button" variant="secondary" onClick={() => setLines((prev) => [...prev, { ...emptyLine }])} className="px-3 py-1.5 text-xs">
            <Plus size={14} /> Add product
          </Button>
        </div>

        <Input label="Notes" value={notes} onChange={(e) => setNotes(e.target.value)} placeholder="Optional — e.g. needed for the Kicukiro site order" maxLength={1000} />
        {error && <p className="text-sm text-red-600">{error}</p>}
      </form>
    </Modal>
  )
}
