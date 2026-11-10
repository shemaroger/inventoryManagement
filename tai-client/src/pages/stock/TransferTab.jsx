import { useEffect, useState } from 'react'
import { ArrowLeftRight, ArrowRight } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useToast } from '../../components/ui/ToastProvider'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import SearchableSelect from '../../components/ui/SearchableSelect'
import Button from '../../components/ui/Button'

// Moves a quantity of one product between two warehouses. The backend does both sides in one
// transaction (TRANSFER_OUT from the source, TRANSFER_IN to the destination), so either both
// warehouses change or neither does.
export default function TransferTab({ products, warehouses, canTransfer, onTransferred }) {
  const { showToast } = useToast()
  const [productId, setProductId] = useState('')
  const [sourceId, setSourceId] = useState('')
  const [destinationId, setDestinationId] = useState('')
  const [quantity, setQuantity] = useState('')
  const [reason, setReason] = useState('')
  const [error, setError] = useState(null)
  const [saving, setSaving] = useState(false)
  // Quantity of the chosen product in each warehouse, keyed by warehouse id.
  const [onHand, setOnHand] = useState({})

  useEffect(() => {
    if (!productId) return
    let cancelled = false
    axiosClient
      .get(`/stock/product/${productId}`)
      .then((res) => {
        if (cancelled) return
        const map = {}
        res.data.data.forEach((item) => {
          map[item.warehouseId] = Number(item.quantity)
        })
        setOnHand(map)
      })
      .catch(() => !cancelled && setOnHand({}))
    return () => {
      cancelled = true
    }
  }, [productId])

  const available = sourceId ? onHand[sourceId] ?? 0 : null
  const destinationNow = destinationId ? onHand[destinationId] ?? 0 : null
  const qty = Number(quantity)

  function chooseProduct(id) {
    setProductId(id)
    setOnHand({})
    setError(null)
  }

  function swap() {
    setSourceId(destinationId)
    setDestinationId(sourceId)
  }

  async function handleSubmit(e) {
    e.preventDefault()
    if (!productId || !sourceId || !destinationId) {
      setError('Choose a product, where it comes from and where it goes')
      return
    }
    if (sourceId === destinationId) {
      setError('The two warehouses must be different')
      return
    }
    if (!qty || qty <= 0) {
      setError('Enter a quantity greater than zero')
      return
    }
    if (available != null && qty > available) {
      setError(`Only ${available} available in the source warehouse`)
      return
    }
    setError(null)
    setSaving(true)
    try {
      await axiosClient.post('/stock/transfers', {
        productId: Number(productId),
        sourceWarehouseId: Number(sourceId),
        destinationWarehouseId: Number(destinationId),
        quantity: qty,
        reason: reason.trim() || null,
      })
      const from = warehouses.find((w) => String(w.id) === sourceId)?.name
      const to = warehouses.find((w) => String(w.id) === destinationId)?.name
      showToast(`Moved ${qty} from ${from} to ${to}`, { type: 'success' })
      setOnHand((m) => ({ ...m, [sourceId]: (m[sourceId] ?? 0) - qty, [destinationId]: (m[destinationId] ?? 0) + qty }))
      setQuantity('')
      setReason('')
      onTransferred?.()
    } catch (err) {
      setError(err.response?.data?.message || 'Transfer failed')
    } finally {
      setSaving(false)
    }
  }

  if (!canTransfer) {
    return (
      <div className="rounded-lg border border-navy-100 bg-white p-8 text-center text-sm text-navy-500">
        You don't have permission to move stock between warehouses. Ask an administrator for the "Adjust and transfer stock" permission.
      </div>
    )
  }

  if (warehouses.length < 2) {
    return (
      <div className="rounded-lg border border-navy-100 bg-white p-8 text-center text-sm text-navy-500">
        You need at least two warehouses to transfer stock. Add another one on the Warehouses page.
      </div>
    )
  }

  const warehouseOptions = (exclude) =>
    warehouses
      .filter((w) => String(w.id) !== exclude)
      .map((w) => (
        <option key={w.id} value={String(w.id)}>
          {w.name}
          {productId ? ` — ${onHand[w.id] ?? 0} in stock` : ''}
        </option>
      ))

  return (
    <form onSubmit={handleSubmit} className="max-w-2xl space-y-5 rounded-2xl border border-navy-100 bg-white p-5 shadow-sm sm:p-6">
      <div className="flex items-start gap-3">
        <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-orange-50 text-orange-600">
          <ArrowLeftRight size={20} />
        </span>
        <div>
          <h3 className="font-semibold text-navy-800">Transfer stock between warehouses</h3>
          <p className="text-sm text-navy-400">Both warehouses are updated together — if anything fails, nothing moves.</p>
        </div>
      </div>

      <SearchableSelect
        label="Product"
        value={productId}
        onChange={chooseProduct}
        options={products.map((p) => ({ value: String(p.id), label: `${p.name} (${p.sku})` }))}
        placeholder="Search products…"
      />

      <div className="grid grid-cols-1 items-end gap-3 sm:grid-cols-[1fr_auto_1fr]">
        <Select label="From" value={sourceId} onChange={(e) => setSourceId(e.target.value)}>
          <option value="">Choose warehouse…</option>
          {warehouseOptions(destinationId)}
        </Select>
        <button
          type="button"
          onClick={swap}
          disabled={!sourceId && !destinationId}
          className="mx-auto mb-1 flex h-9 w-9 items-center justify-center rounded-full text-navy-400 transition-colors hover:bg-navy-50 hover:text-navy-700 disabled:opacity-40"
          aria-label="Swap warehouses"
          title="Swap"
        >
          <ArrowRight size={18} className="rotate-90 sm:rotate-0" />
        </button>
        <Select label="To" value={destinationId} onChange={(e) => setDestinationId(e.target.value)}>
          <option value="">Choose warehouse…</option>
          {warehouseOptions(sourceId)}
        </Select>
      </div>

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
        <Input
          label="Quantity"
          type="number"
          min="0"
          step="any"
          value={quantity}
          onChange={(e) => setQuantity(e.target.value)}
          placeholder="0"
        />
        <Input label="Reason (optional)" value={reason} onChange={(e) => setReason(e.target.value)} placeholder="e.g. Restock Huye branch" />
      </div>

      {productId && sourceId && destinationId && (
        <div className="grid grid-cols-2 gap-3 rounded-xl bg-navy-50/70 p-4 text-sm">
          <div>
            <p className="text-navy-400">From warehouse after</p>
            <p className={`text-lg font-semibold tabular-nums ${qty > available ? 'text-red-600' : 'text-navy-800'}`}>
              {available} → {Math.max(available - (qty || 0), 0)}
            </p>
          </div>
          <div>
            <p className="text-navy-400">To warehouse after</p>
            <p className="text-lg font-semibold tabular-nums text-navy-800">
              {destinationNow} → {destinationNow + (qty || 0)}
            </p>
          </div>
        </div>
      )}

      {error && <p className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700">{error}</p>}

      <div className="flex justify-end">
        <Button type="submit" loading={saving}>
          <ArrowLeftRight size={16} /> Transfer stock
        </Button>
      </div>
    </form>
  )
}
