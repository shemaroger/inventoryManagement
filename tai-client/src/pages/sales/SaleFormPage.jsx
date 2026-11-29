import { useEffect, useRef, useState } from 'react'
import { useNavigate, useParams, Link } from 'react-router-dom'
import { ArrowLeft, Plus, Trash2, AlertTriangle, UserPlus, Wallet, History } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import SearchableSelect from '../../components/ui/SearchableSelect'
import QuickCreateCustomerModal from './QuickCreateCustomerModal'
import PaidWithEditor from './PaidWithEditor'
import { validatePaidWith } from './paidWith'
import { accountsFor, useReceivingAccounts } from './receivingAccounts'
import { saleDraftKey, readDraft, writeDraft } from './saleDraft'
import { ErrorState } from '../../components/ui/ListStates'
import { todayIso } from '../../utils/dates'
import { money } from '../../utils/money'
import ProfitPanel from './ProfitPanel'

const emptyLine = { productId: '', quantity: '', unitPrice: '', discountPercent: '0' }
const emptyPart = { method: 'CASH', accountId: '', amount: '' }

// The sale's payment lines as the form edits them. On a cash sale the last line takes the rest,
// so changing the products doesn't leave the amounts out of step with the total.
function paidWithFromSale(sale) {
  const isCash = sale.paymentType === 'CASH'
  let parts = (sale.paidWith || []).map((p) => ({ method: p.method, accountId: p.accountId ? String(p.accountId) : '', amount: String(Number(p.amount)) }))
  if (parts.length === 0) {
    const deposit = Number(sale.depositAmount || 0)
    parts = [{ method: sale.depositMethod || 'CASH', accountId: sale.depositAccountId ? String(sale.depositAccountId) : '', amount: deposit > 0 ? String(deposit) : '' }]
  }
  if (isCash) parts[parts.length - 1] = { ...parts[parts.length - 1], amount: '' }
  return parts
}

const EDITABLE = ['QUOTATION', 'CONFIRMED']

const FORM_FIELDS = ['customerId', 'warehouseId', 'paymentType', 'saleDate', 'notes', 'paidWith', 'lines']

const sameForm = (a, b) => FORM_FIELDS.every((f) => JSON.stringify(a[f]) === JSON.stringify(b[f]))

// Creates a quotation, or edits one (/sales/:id/edit) while nothing has moved yet.
// "Partial" is a credit sale where part is paid straight away; it is sent as paymentType CREDIT
// with paidWith lines, which the server records as payments when the sale is completed.
// paidWith is one line per way the customer pays now (part cash, part MoMo…).
export default function SaleFormPage() {
  const navigate = useNavigate()
  const { id } = useParams()
  const isEdit = Boolean(id)
  const { showToast } = useToast()
  const { user, can } = useAuth()
  const draftKey = saleDraftKey(user?.userId, isEdit ? id : null)
  const baseline = useRef(null) // the form as it was before any typing
  const [draftReady, setDraftReady] = useState(false)
  const [restoredAt, setRestoredAt] = useState(null)
  const [loadError, setLoadError] = useState(null)
  const [loadingSale, setLoadingSale] = useState(isEdit)
  const [saleLabel, setSaleLabel] = useState('')

  const [customers, setCustomers] = useState([])
  const [warehouses, setWarehouses] = useState([])
  const [products, setProducts] = useState([])
  const [stockCache, setStockCache] = useState({}) // productId -> [{warehouseId, quantity}]

  const [customerId, setCustomerId] = useState('')
  const [warehouseId, setWarehouseId] = useState('')
  const [paymentType, setPaymentType] = useState('CASH')
  const [saleDate, setSaleDate] = useState(() => todayIso())
  const [notes, setNotes] = useState('')
  const [paidWith, setPaidWith] = useState([{ ...emptyPart }])
  const receivingAccounts = useReceivingAccounts()
  const [lines, setLines] = useState([{ ...emptyLine }])
  const [errors, setErrors] = useState({})
  const [saving, setSaving] = useState(false)
  // Expected profit, worked out by the server as the lines are typed (the same rule that decides
  // whether the sale needs a manager's approval at completion).
  const [preview, setPreview] = useState(null) // { lines: [index], summary }
  const [previewLoading, setPreviewLoading] = useState(false)

  const [customerModalOpen, setCustomerModalOpen] = useState(false)
  const [creatingCustomer, setCreatingCustomer] = useState(false)

  const form = { customerId, warehouseId, paymentType, saleDate, notes, paidWith, lines }

  function applyForm(f) {
    setCustomerId(f.customerId)
    setWarehouseId(f.warehouseId)
    setPaymentType(f.paymentType)
    setSaleDate(f.saleDate)
    setNotes(f.notes)
    setPaidWith(f.paidWith)
    setLines(f.lines)
    f.lines.forEach((l) => ensureStockLoaded(l.productId))
  }

  // Takes `start` (an empty form, or the sale as loaded) as the baseline, and puts back a saved
  // draft on top of it if there is one.
  function startFrom(start) {
    baseline.current = start
    const draft = readDraft(draftKey)
    if (draft && FORM_FIELDS.every((f) => f in draft) && !sameForm(draft, start)) {
      applyForm(draft)
      setRestoredAt(draft.savedAt || '')
    } else {
      applyForm(start)
    }
    setDraftReady(true)
  }

  function discardDraft() {
    writeDraft(draftKey, null)
    setRestoredAt(null)
    setErrors({})
    if (baseline.current) applyForm(baseline.current)
  }

  // Save on every change, so even the last keystroke before leaving is kept. Nothing changed
  // from the baseline means no draft.
  const formJson = JSON.stringify(form)
  useEffect(() => {
    if (!draftReady || !baseline.current) return
    const current = JSON.parse(formJson)
    writeDraft(draftKey, sameForm(current, baseline.current) ? null : { ...current, savedAt: new Date().toISOString() })
  }, [formJson, draftReady, draftKey])

  useEffect(() => {
    if (isEdit) return
    startFrom({ customerId: '', warehouseId: '', paymentType: 'CASH', saleDate: todayIso(), notes: '', paidWith: [{ ...emptyPart }], lines: [{ ...emptyLine }] })
    // Runs once for a new quotation; startFrom only reads storage and sets state.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isEdit, draftKey])

  useEffect(() => {
    axiosClient.get('/customers').then((res) => setCustomers(res.data.data.filter((c) => c.active))).catch(() => {})
    axiosClient.get('/warehouses').then((res) => setWarehouses(res.data.data.filter((w) => w.active))).catch(() => {})
    axiosClient.get('/products', { params: { size: 500 } }).then((res) => setProducts(res.data.data.content)).catch(() => {})
  }, [])

  useEffect(() => {
    if (!isEdit) return
    axiosClient
      .get(`/sales/${id}`)
      .then((res) => {
        const sale = res.data.data
        if (!EDITABLE.includes(sale.status)) {
          setLoadError(`Sale #${sale.id} is ${sale.status.toLowerCase()} and can no longer be edited.`)
          return
        }
        setSaleLabel(`Sale #${sale.id}`)
        const deposit = Number(sale.depositAmount || 0)
        startFrom({
          customerId: String(sale.customerId),
          warehouseId: String(sale.warehouseId),
          paymentType: sale.paymentType === 'CREDIT' && deposit > 0 ? 'PARTIAL' : sale.paymentType,
          paidWith: paidWithFromSale(sale),
          saleDate: sale.saleDate,
          notes: sale.notes || '',
          lines: sale.lines.map((l) => ({
            productId: String(l.productId),
            quantity: String(Number(l.quantity)),
            unitPrice: String(Number(l.unitPrice)),
            discountPercent: String(Number(l.discountPercent)),
          })),
        })
        // The sale's customer may since have been deactivated; keep them selectable here.
        setCustomers((prev) => (prev.some((c) => c.id === sale.customerId) ? prev : [...prev, { id: sale.customerId, name: sale.customerName }]))
      })
      .catch((err) => setLoadError(err.response?.data?.message || 'Could not load this sale'))
      .finally(() => setLoadingSale(false))
    // ensureStockLoaded only fills a cache; running this once per sale id is what matters.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id, isEdit])

  function productPrice(productId) {
    const product = products.find((p) => String(p.id) === String(productId))
    return product ? product.sellingPrice : null
  }

  function stockFor(productId) {
    if (!productId || !warehouseId) return null
    const entries = stockCache[productId]
    if (!entries) return undefined // not yet loaded
    const match = entries.find((e) => String(e.warehouseId) === String(warehouseId))
    return match ? match.quantity : 0
  }

  function ensureStockLoaded(productId) {
    if (!productId || stockCache[productId]) return
    axiosClient
      .get(`/stock/product/${productId}`)
      .then((res) => setStockCache((prev) => ({ ...prev, [productId]: res.data.data })))
      .catch(() => {})
  }

  function updateLine(index, field, value) {
    setLines((prev) =>
      prev.map((line, i) => {
        if (i !== index) return line
        const next = { ...line, [field]: value }
        if (field === 'productId') {
          ensureStockLoaded(value)
          if (!line.unitPrice) {
            const price = productPrice(value)
            if (price != null) next.unitPrice = String(price)
          }
        }
        return next
      })
    )
  }

  async function handleCreateCustomer(payload, setModalError) {
    setCreatingCustomer(true)
    try {
      const res = await axiosClient.post('/customers', payload)
      const created = res.data.data
      setCustomers((prev) => [...prev, created])
      setCustomerId(String(created.id))
      setCustomerModalOpen(false)
      showToast('Customer created', { type: 'success' })
    } catch (err) {
      setModalError(err.response?.data?.message || 'Failed to create customer')
    } finally {
      setCreatingCustomer(false)
    }
  }

  function focusProductField(index) {
    requestAnimationFrame(() => {
      document.getElementById(`line-product-${index}`)?.focus()
    })
  }

  function addLine(focusNew = false) {
    setLines((prev) => {
      const newIndex = prev.length
      if (focusNew) focusProductField(newIndex)
      return [...prev, { ...emptyLine }]
    })
  }

  function removeLine(index) {
    setLines((prev) => prev.filter((_, i) => i !== index))
  }

  // Enter on Quantity moves to Discount (the next logical field in the row); Enter on Discount
  // — the row's last field — either jumps to the next row's product picker or, on the last row,
  // adds a fresh row and focuses it, so a fast-moving sales team never has to reach for the mouse.
  function handleQuantityKeyDown(e, index) {
    if (e.key !== 'Enter') return
    e.preventDefault()
    document.getElementById(`line-discount-${index}`)?.focus()
  }

  function handleDiscountKeyDown(e, index) {
    if (e.key !== 'Enter') return
    e.preventDefault()
    if (index === lines.length - 1) {
      addLine(true)
    } else {
      focusProductField(index + 1)
    }
  }

  function lineSubtotal(l) {
    return (Number(l.quantity) || 0) * (Number(l.unitPrice) || 0)
  }

  function lineDiscountAmount(l) {
    return lineSubtotal(l) * ((Number(l.discountPercent) || 0) / 100)
  }

  function lineTotal(l) {
    return lineSubtotal(l) - lineDiscountAmount(l)
  }

  const priced = lines
    .map((l, index) => ({ l, index }))
    .filter(({ l }) => l.productId && Number(l.quantity) > 0 && l.unitPrice !== '' && Number(l.unitPrice) >= 0)
  const previewKey = JSON.stringify(priced.map(({ l }) => [l.productId, l.quantity, l.unitPrice, l.discountPercent]))
  useEffect(() => {
    const items = JSON.parse(previewKey)
    if (items.length === 0) {
      setPreview(null)
      return
    }
    let cancelled = false
    setPreviewLoading(true)
    const timer = setTimeout(() => {
      axiosClient
        .post('/sales/profit-preview', {
          lines: items.map(([productId, quantity, unitPrice, discountPercent]) => ({
            productId: Number(productId),
            quantity: Number(quantity),
            unitPrice: Number(unitPrice),
            discountPercent: Number(discountPercent) || 0,
          })),
        })
        .then((res) => !cancelled && setPreview({ key: previewKey, data: res.data.data }))
        .catch(() => !cancelled && setPreview(null))
        .finally(() => !cancelled && setPreviewLoading(false))
    }, 250)
    return () => {
      cancelled = true
      clearTimeout(timer)
    }
  }, [previewKey])
  // Line index -> its profit, while the preview still matches what's on screen.
  const lineProfit = {}
  if (preview) priced.forEach(({ index }, i) => (lineProfit[index] = preview.data.lines[i]))
  const productName = (productId) => products.find((p) => String(p.id) === String(productId))?.name ?? 'Product'

  const subtotal = lines.reduce((sum, l) => sum + lineSubtotal(l), 0)
  const discountTotal = lines.reduce((sum, l) => sum + lineDiscountAmount(l), 0)
  const netTotal = subtotal - discountTotal
  const vatAmount = netTotal * 0.18
  const grandTotal = netTotal + vatAmount
  const isPartial = paymentType === 'PARTIAL'
  const deposit = isPartial ? paidWith.reduce((sum, p) => sum + (Number(p.amount) || 0), 0) : 0
  const remaining = Math.max(grandTotal - deposit, 0)
  // A number or account must be chosen once the company has listed any for that method.
  const needsAccount = (p) => accountsFor(receivingAccounts, p.method, p.accountId).length > 0

  function validate() {
    const next = {}
    if (!customerId) next.customerId = 'Customer is required'
    if (!warehouseId) next.warehouseId = 'Warehouse is required'
    if (lines.length === 0) next.lines = 'At least one line item is required'
    lines.forEach((l, i) => {
      if (!l.productId) next[`line-${i}-product`] = 'Required'
      if (!l.quantity || Number(l.quantity) <= 0) next[`line-${i}-qty`] = 'Required'
    })
    if (isPartial || paymentType === 'CASH') {
      Object.assign(next, validatePaidWith(paidWith, { cashSale: paymentType === 'CASH', total: grandTotal, needsAccount }))
    }
    setErrors(next)
    return Object.keys(next).length === 0
  }

  async function handleSubmit(e) {
    e.preventDefault()
    if (!validate()) return

    setSaving(true)
    try {
      const payload = {
        customerId: Number(customerId),
        warehouseId: Number(warehouseId),
        saleDate,
        paymentType: isPartial ? 'CREDIT' : paymentType,
        // How the money paid now arrives: the whole of a cash sale, or the partial amount — split
        // across as many methods as the customer used.
        paidWith:
          isPartial || paymentType === 'CASH'
            ? paidWith.map((p) => ({
                method: p.method,
                accountId: needsAccount(p) && p.accountId ? Number(p.accountId) : null,
                amount: paymentType === 'CASH' && (paidWith.length === 1 || p.amount === '') ? null : Number(p.amount),
              }))
            : [],
        notes: notes.trim() || null,
        lines: lines.map((l) => ({
          productId: Number(l.productId),
          quantity: Number(l.quantity),
          unitPrice: l.unitPrice !== '' ? Number(l.unitPrice) : null,
          discountPercent: l.discountPercent !== '' ? Number(l.discountPercent) : 0,
        })),
      }
      const res = isEdit ? await axiosClient.put(`/sales/${id}`, payload) : await axiosClient.post('/sales', payload)
      writeDraft(draftKey, null)
      baseline.current = null // stop the autosave from writing it back while we leave
      showToast(isEdit ? 'Sale updated' : 'Quotation created', { type: 'success' })
      navigate(`/sales/${res.data.data.id}`)
    } catch (err) {
      showToast(err.response?.data?.message || (isEdit ? 'Failed to save changes' : 'Failed to create sale'), { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  if (loadError) {
    return (
      <div className="mx-auto max-w-3xl space-y-4">
        <Link to={`/sales/${id}`} className="inline-flex items-center gap-1 text-sm text-navy-500 hover:text-navy-700">
          <ArrowLeft size={14} /> Back to sale
        </Link>
        <ErrorState message={loadError} />
      </div>
    )
  }
  if (loadingSale) return <p className="py-10 text-center text-sm text-navy-400">Loading sale…</p>

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <div>
        <Link to={isEdit ? `/sales/${id}` : '/sales'} className="inline-flex items-center gap-1 text-sm text-navy-500 hover:text-navy-700">
          <ArrowLeft size={14} /> {isEdit ? 'Back to sale' : 'Back to sales'}
        </Link>
        <h2 className="mt-2 text-2xl font-bold text-navy-800">{isEdit ? `Edit ${saleLabel}` : 'New sale'}</h2>
        <p className="text-navy-400">
          {isEdit
            ? 'Nothing has moved yet, so everything can still change.'
            : "Starts as a quotation — stock isn't touched until it's confirmed and completed."}
        </p>
      </div>

      {restoredAt !== null && (
        <div className="animate-tai-fade-in flex flex-col gap-2 rounded-lg border border-orange-200 bg-orange-50 px-4 py-3 text-sm text-orange-800 sm:flex-row sm:items-center sm:justify-between">
          <p className="flex items-center gap-2">
            <History size={16} className="shrink-0" />
            <span>
              Picked up where you left off
              {restoredAt ? ` — unsaved changes from ${new Date(restoredAt).toLocaleString()}` : ''}.
            </span>
          </p>
          <button type="button" onClick={discardDraft} className="self-start font-medium text-orange-700 underline-offset-2 hover:underline sm:self-auto">
            {isEdit ? 'Discard these changes' : 'Start over'}
          </button>
        </div>
      )}

      <form onSubmit={handleSubmit} className="space-y-6 rounded-lg border border-navy-100 bg-white p-6 shadow-sm">
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
          <div>
            <div className="flex items-end gap-2">
              <div className="flex-1">
                <SearchableSelect
                  label="Customer"
                  value={customerId}
                  onChange={setCustomerId}
                  options={customers.map((c) => ({ value: String(c.id), label: c.name }))}
                  placeholder="Search customers…"
                  error={errors.customerId}
                />
              </div>
              <Button
                type="button"
                variant="secondary"
                onClick={() => setCustomerModalOpen(true)}
                className="px-3 py-2 text-xs"
                aria-label="New customer"
              >
                <UserPlus size={14} /> New
              </Button>
            </div>
          </div>
          <Select label="Warehouse" value={warehouseId} onChange={(e) => setWarehouseId(e.target.value)} error={errors.warehouseId}>
            <option value="">— Select —</option>
            {warehouses.map((w) => (
              <option key={w.id} value={w.id}>{w.name}</option>
            ))}
          </Select>
          <Select label="Payment type" value={paymentType} onChange={(e) => setPaymentType(e.target.value)}>
            <option value="CASH">Cash — paid in full</option>
            <option value="PARTIAL">Partial — part now, rest on account</option>
            <option value="CREDIT">Credit — all on account</option>
          </Select>
          <Input label="Sale date" type="date" value={saleDate} onChange={(e) => setSaleDate(e.target.value)} />
        </div>

        {paymentType === 'CASH' && (
          <div className="animate-tai-fade-in-up space-y-2">
            <PaidWithEditor parts={paidWith} onChange={setPaidWith} cashSale total={grandTotal} accounts={receivingAccounts} errors={errors} />
            <p className="text-xs text-navy-500">
              Mobile money and bank transfers are recorded in the Bank account, cash in the Cash account.
            </p>
          </div>
        )}

        {isPartial && (
          <div className="animate-tai-fade-in-up rounded-xl border border-orange-200 bg-orange-50/60 p-4">
            <p className="flex items-center gap-2 text-sm font-semibold text-navy-800">
              <Wallet size={16} className="text-orange-600" /> Partial payment
            </p>
            <div className="mt-3">
              <PaidWithEditor parts={paidWith} onChange={setPaidWith} cashSale={false} total={grandTotal} accounts={receivingAccounts} errors={errors} />
            </div>
            <p className="mt-2 text-xs text-navy-500">
              Recorded as received when the sale is completed. The rest goes on the customer's account and counts against their credit limit.
            </p>
          </div>
        )}

        <Input label="Notes" value={notes} onChange={(e) => setNotes(e.target.value)} placeholder="Optional" />

        <div className="space-y-3">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-semibold text-navy-700">Line items</h3>
            <Button type="button" variant="secondary" onClick={() => addLine(true)} className="px-3 py-1.5 text-xs">
              <Plus size={14} /> Add line
            </Button>
          </div>

          <div className="space-y-3">
            {lines.map((line, i) => {
              const available = stockFor(line.productId)
              const requested = Number(line.quantity) || 0
              const short = warehouseId && line.productId && available != null && available !== undefined && requested > available
              return (
                <div key={i} className="rounded-md border border-navy-100 p-3">
                  <div className="grid grid-cols-1 gap-2 sm:grid-cols-[2fr_1fr_1fr_1fr_1fr_auto] sm:items-end">
                    <SearchableSelect
                      id={`line-product-${i}`}
                      label={i === 0 ? 'Product' : undefined}
                      value={line.productId}
                      onChange={(value) => updateLine(i, 'productId', value)}
                      options={products.map((p) => ({ value: String(p.id), label: `${p.name} (${p.sku})` }))}
                      placeholder="Search products…"
                      error={errors[`line-${i}-product`]}
                    />
                    <Input
                      id={`line-qty-${i}`}
                      label={i === 0 ? 'Quantity' : undefined}
                      type="number"
                      step="0.01"
                      min="0"
                      value={line.quantity}
                      onChange={(e) => updateLine(i, 'quantity', e.target.value)}
                      onKeyDown={(e) => handleQuantityKeyDown(e, i)}
                      error={errors[`line-${i}-qty`]}
                    />
                    <Input
                      label={i === 0 ? 'Unit price' : undefined}
                      type="number"
                      step="0.01"
                      min="0"
                      value={line.unitPrice}
                      onChange={(e) => updateLine(i, 'unitPrice', e.target.value)}
                    />
                    <Input
                      id={`line-discount-${i}`}
                      label={i === 0 ? 'Discount %' : undefined}
                      type="number"
                      step="0.01"
                      min="0"
                      max="100"
                      value={line.discountPercent}
                      onChange={(e) => updateLine(i, 'discountPercent', e.target.value)}
                      onKeyDown={(e) => handleDiscountKeyDown(e, i)}
                    />
                    <div className={i === 0 ? 'space-y-1' : ''}>
                      {i === 0 && <p className="block text-sm font-medium text-navy-700">Line total</p>}
                      <p className="px-1 py-2 text-right text-sm font-medium tabular-nums text-navy-800">
                        {lineTotal(line).toFixed(2)}
                      </p>
                    </div>
                    <Button
                      type="button"
                      variant="ghost"
                      onClick={() => removeLine(i)}
                      disabled={lines.length === 1}
                      aria-label="Remove line"
                      className="px-2 py-2 text-red-500 hover:bg-red-50"
                    >
                      <Trash2 size={14} />
                    </Button>
                  </div>
                  {line.productId && warehouseId && (
                    <p className={`mt-2 flex items-center gap-1 text-xs ${short ? 'text-orange-600' : 'text-navy-400'}`}>
                      {short && <AlertTriangle size={12} />}
                      {available === undefined
                        ? 'Checking stock…'
                        : `${available} in stock at the selected warehouse`}
                      {short && ' — exceeds what is currently available'}
                    </p>
                  )}
                  {lineProfit[i] && !lineProfit[i].costMissing && (
                    <p className={`mt-1 flex flex-wrap items-center gap-x-1 text-xs ${lineProfit[i].belowMinimum ? 'font-medium text-orange-700' : Number(lineProfit[i].profit) < 0 ? 'text-red-600' : 'text-green-700'}`}>
                      {lineProfit[i].belowMinimum && <AlertTriangle size={12} />}
                      Profit {money(lineProfit[i].profit)} ({Number(lineProfit[i].marginPercent ?? 0).toFixed(1)}%)
                      {lineProfit[i].belowMinimum
                        ? ` — below the minimum. Lowest price without approval: ${money(lineProfit[i].minUnitPrice)} per unit`
                        : ` · cost ${money(lineProfit[i].unitCost)} per unit`}
                    </p>
                  )}
                </div>
              )
            })}
          </div>

          <div className="ml-auto w-full space-y-1 rounded-md bg-navy-50 px-4 py-3 text-sm sm:w-64">
            <div className="flex justify-between text-navy-500">
              <span>Subtotal</span>
              <span className="tabular-nums">{subtotal.toFixed(2)}</span>
            </div>
            {discountTotal > 0 && (
              <div className="flex justify-between text-orange-600">
                <span>Discounts</span>
                <span className="tabular-nums">−{discountTotal.toFixed(2)}</span>
              </div>
            )}
            <div className="flex justify-between text-navy-500">
              <span>VAT (18%)</span>
              <span className="tabular-nums">{vatAmount.toFixed(2)}</span>
            </div>
            <div className="flex justify-between border-t border-navy-200 pt-1 font-semibold text-navy-800">
              <span>Total</span>
              <span className="tabular-nums">{grandTotal.toFixed(2)}</span>
            </div>
            {isPartial && (
              <>
                <div className="flex justify-between text-green-700">
                  <span>Paid now</span>
                  <span className="tabular-nums">−{deposit.toFixed(2)}</span>
                </div>
                <div className="flex justify-between font-semibold text-orange-700">
                  <span>Balance on account</span>
                  <span className="tabular-nums">{remaining.toFixed(2)}</span>
                </div>
              </>
            )}
          </div>
        </div>

        <ProfitPanel
          live
          loading={previewLoading}
          summary={preview?.data}
          canApprove={can('SALE_PRICE_APPROVE')}
          lines={priced.map(({ l, index }) => ({ key: index, name: productName(l.productId), profit: lineProfit[index] }))}
        />

        <div className="flex justify-end gap-2 border-t border-navy-100 pt-4">
          <Button
            type="button"
            variant="ghost"
            onClick={() => {
              writeDraft(draftKey, null)
              baseline.current = null
              navigate(isEdit ? `/sales/${id}` : '/sales')
            }}
            disabled={saving}
          >
            {isEdit ? 'Discard changes' : 'Cancel'}
          </Button>
          <Button type="submit" loading={saving}>
            {isEdit ? 'Save changes' : 'Create quotation'}
          </Button>
        </div>
      </form>

      <QuickCreateCustomerModal
        open={customerModalOpen}
        onClose={() => setCustomerModalOpen(false)}
        onCreated={handleCreateCustomer}
        saving={creatingCustomer}
      />
    </div>
  )
}
