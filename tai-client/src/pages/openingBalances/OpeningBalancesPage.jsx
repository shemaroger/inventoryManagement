import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { Banknote, CheckCircle2, Landmark, Package, Undo2 } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import TableSearchInput from '../../components/ui/TableSearchInput'
import { ErrorState } from '../../components/ui/ListStates'
import { useReceivingAccounts } from '../sales/receivingAccounts'
import { todayIso } from '../../utils/dates'

const DRAFT_KEY = 'tai.openingBalancesDraft'
const money = (n) => Number(n || 0).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const today = () => todayIso()

function readDraft() {
  try {
    return JSON.parse(localStorage.getItem(DRAFT_KEY)) || null
  } catch {
    return null
  }
}
function writeDraft(value) {
  try {
    if (value) localStorage.setItem(DRAFT_KEY, JSON.stringify(value))
    else localStorage.removeItem(DRAFT_KEY)
  } catch {
    // storage unavailable — the form still works, it just isn't kept
  }
}

function Section({ icon: Icon, title, hint, total, children }) {
  return (
    <section className="space-y-3 rounded-lg border border-navy-100 bg-white p-5 shadow-sm">
      <div className="flex items-start justify-between gap-3">
        <div>
          <h3 className="flex items-center gap-2 font-semibold text-navy-800">
            <Icon size={18} className="text-orange-600" /> {title}
          </h3>
          {hint && <p className="text-sm text-navy-500">{hint}</p>}
        </div>
        <p className="shrink-0 font-semibold tabular-nums text-navy-800">{money(total)}</p>
      </div>
      {children}
    </section>
  )
}

// Starting the books: what the business has on day one — cash, money in each bank account and
// mobile money number, and stock counted on the shelves — balanced by the owner's capital.
export default function OpeningBalancesPage() {
  const { can } = useAuth()
  const canPost = can('JOURNAL_POST')
  const { showToast } = useToast()
  const accounts = useReceivingAccounts()

  const [status, setStatus] = useState(null)
  const [error, setError] = useState(null)
  const [products, setProducts] = useState([])
  const [warehouses, setWarehouses] = useState([])
  const [draft] = useState(readDraft)
  const [asOfDate, setAsOfDate] = useState(draft?.asOfDate || today())
  const [cash, setCash] = useState(draft?.cash || '')
  const [banks, setBanks] = useState(draft?.banks || {}) // accountId | 'other' -> amount
  const [stock, setStock] = useState(draft?.stock || {}) // `${productId}:${warehouseId}` -> { qty, cost }
  const [warehouseId, setWarehouseId] = useState(draft?.warehouseId || '')
  const [search, setSearch] = useState('')
  const [confirming, setConfirming] = useState(false)
  const [saving, setSaving] = useState(false)

  function load() {
    axiosClient
      .get('/opening-balances')
      .then((res) => setStatus(res.data.data))
      .catch((err) => setError(err.response?.data?.message || 'Could not load opening balances'))
  }

  useEffect(() => {
    load()
    axiosClient.get('/products', { params: { size: 1000 } }).then((res) => setProducts(res.data.data.content.filter((p) => p.active !== false))).catch(() => {})
    axiosClient
      .get('/warehouses')
      .then((res) => {
        const active = res.data.data.filter((w) => w.active)
        setWarehouses(active)
        setWarehouseId((w) => w || (active[0] ? String(active[0].id) : ''))
      })
      .catch(() => {})
  }, [])

  useEffect(() => {
    if (status?.posted) return
    writeDraft({ asOfDate, cash, banks, stock, warehouseId })
  }, [asOfDate, cash, banks, stock, warehouseId, status])

  const activeAccounts = accounts.filter((a) => a.active)
  const bankTotal = Object.values(banks).reduce((sum, v) => sum + (Number(v) || 0), 0)
  const stockLines = Object.entries(stock)
    .map(([key, v]) => ({ key, productId: Number(key.split(':')[0]), warehouseId: Number(key.split(':')[1]), qty: Number(v.qty), cost: v.cost === '' ? null : Number(v.cost) }))
    .filter((l) => l.qty > 0)
  const costOf = (productId) => Number(products.find((p) => p.id === productId)?.costPrice || 0)
  const stockTotal = stockLines.reduce((sum, l) => sum + l.qty * (l.cost ?? costOf(l.productId)), 0)
  const capital = (Number(cash) || 0) + bankTotal + stockTotal

  const shown = products.filter((p) => !search.trim() || `${p.name} ${p.sku}`.toLowerCase().includes(search.trim().toLowerCase()))
  const linesInOtherWarehouses = stockLines.filter((l) => String(l.warehouseId) !== warehouseId).length

  function setStockValue(productId, field, value) {
    const key = `${productId}:${warehouseId}`
    setStock((s) => ({ ...s, [key]: { qty: s[key]?.qty ?? '', cost: s[key]?.cost ?? '', [field]: value } }))
  }

  async function post() {
    setSaving(true)
    try {
      await axiosClient.post('/opening-balances', {
        asOfDate,
        cash: Number(cash) || 0,
        banks: Object.entries(banks)
          .filter(([, v]) => Number(v) > 0)
          .map(([k, v]) => ({ paymentAccountId: k === 'other' ? null : Number(k), amount: Number(v) })),
        stock: stockLines.map((l) => ({ productId: l.productId, warehouseId: l.warehouseId, quantity: l.qty, unitCost: l.cost })),
      })
      writeDraft(null)
      showToast('Opening balances posted — the books have started', { type: 'success' })
      setConfirming(false)
      load()
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not post opening balances', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  async function undo() {
    if (!window.confirm('Take the opening balances back out so they can be entered again?')) return
    try {
      await axiosClient.delete('/opening-balances')
      showToast('Opening balances undone', { type: 'success' })
      load()
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not undo them', { type: 'error' })
    }
  }

  if (error) return <ErrorState message={error} />
  if (!status) return <p className="text-sm text-navy-400">Loading…</p>

  if (status.posted) {
    const o = status.openingBalance
    return (
      <div className="max-w-3xl space-y-6">
        <div>
          <h2 className="text-2xl font-bold text-navy-800">Opening Balances</h2>
          <p className="text-navy-400">What the business had when it started using TAI.</p>
        </div>
        <div className="flex items-center gap-3 rounded-lg border border-green-200 bg-green-50 p-4">
          <CheckCircle2 size={20} className="text-green-600" />
          <p className="text-sm text-navy-800">
            Posted for <span className="font-semibold">{o.asOfDate}</span>
            {o.createdByName && ` by ${o.createdByName}`}. Owner&apos;s capital: <span className="font-semibold tabular-nums">{money(o.capital)}</span>
          </p>
        </div>
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
          {[
            ['Cash', o.cash],
            ['Bank & mobile money', o.bankTotal],
            ['Stock', o.stockTotal],
          ].map(([label, value]) => (
            <div key={label} className="rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
              <p className="text-sm text-navy-500">{label}</p>
              <p className="mt-1 text-xl font-bold tabular-nums text-navy-800">{money(value)}</p>
            </div>
          ))}
        </div>
        {o.lines.length > 0 && (
          <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
            <table className="w-full text-left text-sm">
              <thead className="bg-navy-50 text-navy-500">
                <tr>
                  <th className="px-4 py-2 font-medium">Item</th>
                  <th className="px-4 py-2 text-right font-medium">Quantity × cost</th>
                  <th className="px-4 py-2 text-right font-medium">Amount</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-navy-100">
                {o.lines.map((l, i) => (
                  <tr key={i}>
                    <td className="px-4 py-2 text-navy-700">{l.label}</td>
                    <td className="px-4 py-2 text-right tabular-nums text-navy-500">{l.kind === 'STOCK' ? `${Number(l.quantity)} × ${money(l.unitCost)}` : '—'}</td>
                    <td className="px-4 py-2 text-right tabular-nums font-medium text-navy-800">{money(l.amount)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <div className="flex flex-wrap items-center gap-4">
          {o.journalEntryId && (
            <Link to={`/journal-entries?entry=${o.journalEntryId}`} className="text-sm font-medium text-orange-600 hover:text-orange-700">
              See the accounting entry →
            </Link>
          )}
          {canPost &&
            (o.canUndo ? (
              <Button variant="ghost" onClick={undo}>
                <Undo2 size={16} /> Undo, to enter them again
              </Button>
            ) : (
              <p className="text-xs text-navy-500">Other transactions have been posted since, so corrections are made with a journal entry.</p>
            ))}
        </div>
      </div>
    )
  }

  return (
    <div className="max-w-4xl space-y-6">
      <div>
        <h2 className="text-2xl font-bold text-navy-800">Opening Balances</h2>
        <p className="text-navy-400">
          Start the books with what the business has today: count the cash, check each bank and mobile money balance, and count the stock.
          The total is recorded as the owner&apos;s capital. Your entries are kept on this computer until you post them.
        </p>
      </div>

      {status.otherEntries > 0 && (
        <p className="rounded-md border border-orange-200 bg-orange-50 px-4 py-3 text-sm text-navy-700">
          The books already have {status.otherEntries} entries. Opening balances are meant for a fresh start — they will be added on top of what&apos;s there.
        </p>
      )}

      <div className="max-w-xs">
        <Input label="Figures as of" type="date" max={today()} value={asOfDate} onChange={(e) => setAsOfDate(e.target.value)} />
      </div>

      <Section icon={Banknote} title="Cash" hint="Counted in the drawer(s) and safe." total={Number(cash) || 0}>
        <div className="max-w-xs">
          <Input label="Cash on hand" type="number" step="0.01" min="0" value={cash} onChange={(e) => setCash(e.target.value)} placeholder="0.00" />
        </div>
      </Section>

      <Section icon={Landmark} title="Bank & mobile money" hint="The balance on each statement or MoMo account today." total={bankTotal}>
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
          {activeAccounts.map((a) => (
            <Input
              key={a.id}
              label={a.label}
              type="number"
              step="0.01"
              min="0"
              value={banks[a.id] ?? ''}
              onChange={(e) => setBanks((b) => ({ ...b, [a.id]: e.target.value }))}
              placeholder="0.00"
            />
          ))}
          <Input
            label={activeAccounts.length ? 'Other bank account (not listed)' : 'Bank balance'}
            type="number"
            step="0.01"
            min="0"
            value={banks.other ?? ''}
            onChange={(e) => setBanks((b) => ({ ...b, other: e.target.value }))}
            placeholder="0.00"
          />
        </div>
        {activeAccounts.length === 0 && (
          <p className="text-xs text-navy-500">
            Add your MoMo numbers and bank accounts in <Link to="/settings/company" className="text-orange-600">Settings</Link> to enter each one separately.
          </p>
        )}
      </Section>

      <Section icon={Package} title="Stock" hint="Count what is on the shelves in each warehouse. Leave a product empty if there is none." total={stockTotal}>
        <div className="flex flex-wrap items-end gap-3">
          <div className="w-56">
            <Select label="Warehouse" value={warehouseId} onChange={(e) => setWarehouseId(e.target.value)}>
              {warehouses.map((w) => (
                <option key={w.id} value={w.id}>
                  {w.name}
                </option>
              ))}
            </Select>
          </div>
          <TableSearchInput value={search} onChange={setSearch} placeholder="Find a product…" className="w-full sm:w-64" />
          {linesInOtherWarehouses > 0 && <p className="pb-2 text-xs text-navy-500">+ {linesInOtherWarehouses} product(s) counted in other warehouses</p>}
        </div>
        <div className="max-h-[28rem] overflow-y-auto rounded-md border border-navy-100">
          <table className="w-full text-left text-sm">
            <thead className="sticky top-0 bg-navy-50 text-navy-500">
              <tr>
                <th className="px-3 py-2 font-medium">Product</th>
                <th className="w-28 px-3 py-2 font-medium">Counted</th>
                <th className="w-32 px-3 py-2 font-medium">Cost each</th>
                <th className="w-32 px-3 py-2 text-right font-medium">Value</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-navy-50">
              {shown.map((p) => {
                const v = stock[`${p.id}:${warehouseId}`] || { qty: '', cost: '' }
                const value = (Number(v.qty) || 0) * (v.cost === '' ? Number(p.costPrice || 0) : Number(v.cost))
                return (
                  <tr key={p.id}>
                    <td className="px-3 py-1.5">
                      <p className="text-navy-800">{p.name}</p>
                      <p className="text-xs text-navy-400">{p.sku}</p>
                    </td>
                    <td className="px-3 py-1.5">
                      <input
                        type="number"
                        min="0"
                        step="0.01"
                        value={v.qty}
                        onChange={(e) => setStockValue(p.id, 'qty', e.target.value)}
                        aria-label={`Counted ${p.name}`}
                        className="w-full rounded border border-navy-200 px-2 py-1 text-right tabular-nums"
                      />
                    </td>
                    <td className="px-3 py-1.5">
                      <input
                        type="number"
                        min="0"
                        step="0.01"
                        value={v.cost}
                        placeholder={Number(p.costPrice || 0).toFixed(2)}
                        onChange={(e) => setStockValue(p.id, 'cost', e.target.value)}
                        aria-label={`Cost of ${p.name}`}
                        className="w-full rounded border border-navy-200 px-2 py-1 text-right tabular-nums"
                      />
                    </td>
                    <td className="px-3 py-1.5 text-right tabular-nums text-navy-700">{value ? money(value) : '—'}</td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
        <p className="text-xs text-navy-500">Cost each defaults to the product&apos;s cost price (what you paid, before VAT). A different cost becomes its new cost price.</p>
      </Section>

      <div className="space-y-3 rounded-lg border border-navy-200 bg-navy-50 p-5">
        <div className="grid grid-cols-2 gap-y-1 text-sm sm:max-w-md">
          <span className="text-navy-600">Cash</span>
          <span className="text-right tabular-nums">{money(cash)}</span>
          <span className="text-navy-600">Bank & mobile money</span>
          <span className="text-right tabular-nums">{money(bankTotal)}</span>
          <span className="text-navy-600">Stock ({stockLines.length} lines)</span>
          <span className="text-right tabular-nums">{money(stockTotal)}</span>
          <span className="border-t border-navy-200 pt-1 font-semibold text-navy-800">Owner&apos;s capital</span>
          <span className="border-t border-navy-200 pt-1 text-right font-semibold tabular-nums text-navy-800">{money(capital)}</span>
        </div>
        {canPost &&
          (confirming ? (
            <div className="flex flex-wrap items-center gap-3">
              <p className="text-sm text-navy-700">Post these as the starting figures for {asOfDate}? Stock is added to the warehouses.</p>
              <Button variant="ghost" onClick={() => setConfirming(false)} disabled={saving}>
                Not yet
              </Button>
              <Button onClick={post} loading={saving}>
                Yes, post them
              </Button>
            </div>
          ) : (
            <Button onClick={() => setConfirming(true)} disabled={capital <= 0}>
              Post opening balances
            </Button>
          ))}
      </div>
    </div>
  )
}
