import { useEffect, useMemo, useRef, useState } from 'react'
import { Link, useLocation, useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { ArrowDown, ArrowLeft, ArrowUp, Check, FileDown, Search, FileSpreadsheet, Info, Printer, Target, RotateCcw } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import SearchableSelect from '../../components/ui/SearchableSelect'
import Skeleton from '../../components/ui/Skeleton'
import { ErrorState } from '../../components/ui/ListStates'
import ReportChart from './ReportChart'
import TargetsModal from './TargetsModal'
import { PERIOD_PRESETS, formatCell, isNumeric, presetRange } from './reportFormat'
import { exportReportExcel, exportReportPdf } from './reportExport'
import { useReportCatalog, useReportOptions } from './useReportCatalog'
import { loadReportView, saveReportView } from './savedReportView'
import HighlightCards from './HighlightCards'
import ColumnPicker from './ColumnPicker'
import { noteReportOpened } from './recentReports'

const METHODS = [
  ['CASH', 'Cash'],
  ['MOBILE_MONEY', 'Mobile money'],
  ['BANK_TRANSFER', 'Bank transfer'],
]
const MOVEMENTS = [
  ['INCREASE', 'Received / added'],
  ['DECREASE', 'Sold / removed'],
  ['TRANSFER_IN', 'Transfer in'],
  ['TRANSFER_OUT', 'Transfer out'],
  ['RETURN_IN', 'Returned by customer'],
  ['RETURN_OUT', 'Returned to supplier'],
  ['DAMAGE', 'Damaged / lost'],
  ['RECOUNT', 'Stock count'],
]
const SOURCES = {
  'money-received': [
    ['CASH_SALE', 'Cash sales'],
    ['ON_ACCOUNT', 'Payments on account'],
    ['SUPPLIER_REFUND', 'Supplier refunds'],
  ],
  'money-paid': [
    ['EXPENSE', 'Expenses'],
    ['SUPPLIER_PAYMENT', 'Supplier payments'],
    ['CASH_PURCHASE', 'Cash purchases'],
    ['CUSTOMER_REFUND', 'Customer refunds'],
  ],
}
const ROWS_AT_ONCE = 200
// The URL holds every filter, so a report can be bookmarked or shared as it is.
const FILTER_PARAMS = [
  'warehouseId',
  'branchId',
  'customerId',
  'sellerId',
  'productId',
  'categoryId',
  'supplierId',
  'method',
  'accountId',
  'paymentType',
  'movementType',
  'groupBy',
  'source',
  'year',
  'onlyLow',
  'status',
]

export default function ReportPage() {
  const { key } = useParams()
  const navigate = useNavigate()
  const location = useLocation()
  // Set when this report was opened by clicking a line of another one.
  const cameFrom = location.state?.from
  const { can, user } = useAuth()
  const { showToast } = useToast()
  const [search, setSearch] = useSearchParams()
  const { catalog, error: catalogError } = useReportCatalog()
  const options = useReportOptions()
  const def = catalog?.find((d) => d.key === key)

  const [report, setReport] = useState(null)
  const [error, setError] = useState(null)
  const [loading, setLoading] = useState(false)
  const [shown, setShown] = useState(ROWS_AT_ONCE)
  const [exporting, setExporting] = useState(null)
  const [targetsOpen, setTargetsOpen] = useState(false)
  const [reloadKey, setReloadKey] = useState(0)

  // Sorting lives in the address with the filters, so the whole view is saved together.
  const sortKey = search.get('sort')
  const sortDir = search.get('dir') === 'asc' ? 'asc' : 'desc'
  const sort = useMemo(() => (sortKey ? { key: sortKey, dir: sortDir } : null), [sortKey, sortDir])
  function setSort(next) {
    const params = new URLSearchParams(search)
    params.set('sort', next.key)
    params.set('dir', next.dir)
    setSearch(params, { replace: true })
  }

  // Every change is saved for this report; opening it again without filters in the link
  // brings back the last view.
  const restoredFor = useRef(null)
  const query = search.toString()
  useEffect(() => {
    if (restoredFor.current !== key) {
      restoredFor.current = key
      const saved = loadReportView(user?.userId, key)
      if (!query && saved) {
        setSearch(new URLSearchParams(saved), { replace: true })
        return
      }
    }
    saveReportView(user?.userId, key, query)
  }, [key, query, user?.userId, setSearch])

  useEffect(() => {
    if (def) noteReportOpened(user?.userId, def.key)
  }, [def, user?.userId])

  // Searching the lines and hidden columns are part of the saved view too.
  const q = search.get('q') || ''
  const hidden = useMemo(() => (search.get('hide') ? search.get('hide').split(',') : []), [search])

  const has = (filter) => def?.filters.includes(filter)
  const preset = search.get('preset') || (def?.period && def.period !== 'NONE' ? def.period : 'THIS_MONTH')
  const range =
    preset === 'CUSTOM'
      ? { from: search.get('from') || presetRange('THIS_MONTH').from, to: search.get('to') || presetRange('THIS_MONTH').to }
      : presetRange(preset)

  function setParam(name, value) {
    const next = new URLSearchParams(search)
    if (value === '' || value === null || value === undefined || value === false) next.delete(name)
    else next.set(name, value)
    if (name === 'branchId') next.delete('warehouseId')
    if (name === 'method') next.delete('accountId')
    setSearch(next, { replace: true })
  }

  function choosePreset(value) {
    const next = new URLSearchParams(search)
    next.set('preset', value)
    if (value === 'CUSTOM') {
      next.set('from', range.from)
      next.set('to', range.to)
    } else {
      next.delete('from')
      next.delete('to')
    }
    setSearch(next, { replace: true })
  }

  const queryKey = JSON.stringify([key, has('period') ? range : null, FILTER_PARAMS.map((p) => search.get(p)), reloadKey])
  useEffect(() => {
    if (!def) return
    let cancelled = false
    setLoading(true)
    setError(null)
    const params = {}
    if (has('period')) Object.assign(params, range)
    FILTER_PARAMS.forEach((p) => search.get(p) && (params[p] = search.get(p)))
    axiosClient
      .get(`/reports/catalog/${key}`, { params })
      .then((res) => {
        if (cancelled) return
        setReport(res.data.data)
        setShown(ROWS_AT_ONCE)
      })
      .catch((err) => !cancelled && setError(err.response?.data?.message || 'Could not run the report'))
      .finally(() => !cancelled && setLoading(false))
    return () => {
      cancelled = true
    }
    // queryKey covers everything the request depends on.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [queryKey, def])

  const rows = useMemo(() => {
    if (!report) return []
    if (!sort) return report.rows
    const col = report.columns.find((c) => c.key === sort.key)
    if (!col) return report.rows
    const numeric = col && isNumeric(col.type)
    return [...report.rows].sort((a, b) => {
      const x = a[sort.key]
      const y = b[sort.key]
      if (x === null || x === undefined) return 1
      if (y === null || y === undefined) return -1
      const d = numeric ? Number(x) - Number(y) : String(x).localeCompare(String(y))
      return sort.dir === 'asc' ? d : -d
    })
  }, [report, sort])

  const columns = useMemo(() => (report ? report.columns.filter((c) => !hidden.includes(c.key)) : []), [report, hidden])
  // Lines matching the search (every word, in any shown column).
  const matching = useMemo(() => {
    const words = q.toLowerCase().split(/\s+/).filter(Boolean)
    if (!words.length || !report) return rows
    return rows.filter((r) => {
      const text = report.columns
        .map((c) => formatCell(r[c.key], c.type))
        .join(' ')
        .toLowerCase()
      return words.every((w) => text.includes(w))
    })
  }, [rows, q, report])
  // While searching, the totals are worked out for the matching lines only.
  const totals = useMemo(() => {
    if (!report || !q.trim()) return report?.totals ?? {}
    const out = {}
    report.columns.forEach((c) => {
      if (report.totals[c.key] !== undefined && c.type !== 'PERCENT') out[c.key] = matching.reduce((sum, r) => sum + (Number(r[c.key]) || 0), 0)
    })
    return out
  }, [report, matching, q])

  // "Kigali · Cash · Grace" — the filters in force, for the page and the printed copy.
  const name = (list, id) => list?.find((o) => String(o.id) === String(id))?.name
  const filterText = [
    name(options?.branches, search.get('branchId')),
    name(options?.warehouses, search.get('warehouseId')),
    name(options?.customers, search.get('customerId')),
    search.get('sellerId') && `Salesperson: ${name(options?.sellers, search.get('sellerId'))}`,
    name(options?.products, search.get('productId')),
    name(options?.categories, search.get('categoryId')),
    name(options?.suppliers, search.get('supplierId')),
    METHODS.find(([v]) => v === search.get('method'))?.[1],
    name(options?.accounts, search.get('accountId')),
    search.get('paymentType') && (search.get('paymentType') === 'CASH' ? 'Cash only' : 'Credit only'),
    MOVEMENTS.find(([v]) => v === search.get('movementType'))?.[1],
    SOURCES[key]?.find(([v]) => v === search.get('source'))?.[1],
    search.get('onlyLow') && 'Low and out of stock only',
    search.get('status') && (search.get('status') === 'OPEN' ? 'Still owed' : 'Fully paid'),
    has('year') && `Year ${search.get('year') || new Date().getFullYear()}`,
  ]
    .filter(Boolean)
    .join(' · ')

  async function exportAs(kind) {
    setExporting(kind)
    try {
      // What's on screen: shown columns, matching lines in their order, their totals.
      const view = { ...report, columns, rows: matching, totals }
      const text = [filterText, q.trim() && `lines matching “${q.trim()}”`].filter(Boolean).join(' · ')
      if (kind === 'excel') await exportReportExcel(view, text)
      else await exportReportPdf(view, text, kind)
    } catch {
      showToast('Could not create the file', { type: 'error' })
    } finally {
      setExporting(null)
    }
  }

  if (catalogError) return <ErrorState message={catalogError} />
  if (catalog && !def) {
    return (
      <div className="space-y-3">
        <ErrorState message="This report doesn't exist, or your role can't open it." />
        <Link to="/reports" className="text-sm font-medium text-orange-600">
          See all reports →
        </Link>
      </div>
    )
  }

  const filtersActive = FILTER_PARAMS.some((p) => search.get(p)) || search.get('preset') || search.get('sort') || q || hidden.length > 0
  const select = 'w-full'
  const yearNow = new Date().getFullYear()

  return (
    <div className="space-y-5">
      <div className="flex flex-col gap-3 lg:flex-row lg:items-end lg:justify-between">
        <div className="min-w-0">
          {cameFrom && (
            <Link to={cameFrom.path} className="mb-1 inline-flex items-center gap-1 text-sm text-navy-500 hover:text-orange-600">
              <ArrowLeft size={14} /> Back to {cameFrom.title}
            </Link>
          )}
          <p className="text-xs font-medium uppercase tracking-wide text-orange-600">{def?.group ?? 'Reports'}</p>
          <h2 className="text-2xl font-bold text-navy-800">{def?.title ?? <Skeleton className="h-8 w-64" />}</h2>
          <p className="text-navy-400">{def?.description}</p>
        </div>
        <div className="flex flex-wrap gap-2">
          {key === 'sales-targets' && can('TARGET_MANAGE') && (
            <Button variant="secondary" onClick={() => setTargetsOpen(true)}>
              <Target size={15} /> Set targets
            </Button>
          )}
          <Button variant="secondary" onClick={() => exportAs('print')} loading={exporting === 'print'} disabled={!report || !rows.length}>
            <Printer size={15} /> Print
          </Button>
          <Button variant="secondary" onClick={() => exportAs('download')} loading={exporting === 'download'} disabled={!report || !rows.length}>
            <FileDown size={15} /> PDF
          </Button>
          <Button variant="secondary" onClick={() => exportAs('excel')} loading={exporting === 'excel'} disabled={!report || !rows.length}>
            <FileSpreadsheet size={15} /> Excel
          </Button>
        </div>
      </div>

      {def && (
        <div className="grid grid-cols-2 gap-3 rounded-lg border border-navy-100 bg-white p-4 shadow-sm sm:grid-cols-3 lg:grid-cols-4 xl:grid-cols-6">
          {has('period') && (
            <Select label="Period" value={preset} onChange={(e) => choosePreset(e.target.value)} className={select}>
              {PERIOD_PRESETS.map(([v, l]) => (
                <option key={v} value={v}>
                  {l}
                </option>
              ))}
            </Select>
          )}
          {has('period') && preset === 'CUSTOM' && (
            <>
              <Input label="From" type="date" value={range.from} onChange={(e) => setParam('from', e.target.value)} />
              <Input label="To" type="date" value={range.to} onChange={(e) => setParam('to', e.target.value)} />
            </>
          )}
          {has('year') && (
            <Select label="Year" value={search.get('year') || yearNow} onChange={(e) => setParam('year', e.target.value)} className={select}>
              {Array.from({ length: 6 }, (_, i) => yearNow + 1 - i).map((y) => (
                <option key={y} value={y}>
                  {y}
                </option>
              ))}
            </Select>
          )}
          {has('groupBy') && (
            <Select label="Show by" value={search.get('groupBy') || ''} onChange={(e) => setParam('groupBy', e.target.value)} className={select}>
              <option value="">Automatic</option>
              <option value="day">Day</option>
              <option value="week">Week</option>
              <option value="month">Month</option>
            </Select>
          )}
          {has('branch') && (options?.branches?.length ?? 0) > 1 && (
            <Select label="Branch" value={search.get('branchId') || ''} onChange={(e) => setParam('branchId', e.target.value)} className={select}>
              <option value="">All branches</option>
              {options.branches.map((o) => (
                <option key={o.id} value={o.id}>
                  {o.name}
                </option>
              ))}
            </Select>
          )}
          {has('warehouse') && (
            <Select
              label="Store"
              value={search.get('warehouseId') || ''}
              onChange={(e) => setParam('warehouseId', e.target.value)}
              className={select}
            >
              <option value="">All stores</option>
              {(options?.warehouses ?? [])
                .filter((w) => !search.get('branchId') || String(w.branchId) === search.get('branchId'))
                .map((o) => (
                  <option key={o.id} value={o.id}>
                    {o.name}
                  </option>
                ))}
            </Select>
          )}
          {has('customer') && (
            <SearchableSelect
              label="Customer"
              value={search.get('customerId') || ''}
              onChange={(v) => setParam('customerId', v)}
              options={[{ value: '', label: 'All customers' }, ...(options?.customers ?? []).map((o) => ({ value: String(o.id), label: o.name }))]}
              placeholder="All customers"
            />
          )}
          {has('seller') && (
            <Select
              label="Salesperson"
              value={search.get('sellerId') || ''}
              onChange={(e) => setParam('sellerId', e.target.value)}
              className={select}
            >
              <option value="">{key === 'sales-targets' ? 'Whole business' : 'Everyone'}</option>
              {(options?.sellers ?? []).map((o) => (
                <option key={o.id} value={o.id}>
                  {o.name}
                </option>
              ))}
            </Select>
          )}
          {has('product') && (
            <SearchableSelect
              label="Product"
              value={search.get('productId') || ''}
              onChange={(v) => setParam('productId', v)}
              options={[
                { value: '', label: 'All products' },
                ...(options?.products ?? []).map((o) => ({ value: String(o.id), label: `${o.name} (${o.sku})` })),
              ]}
              placeholder="All products"
            />
          )}
          {has('category') && (
            <Select
              label="Category"
              value={search.get('categoryId') || ''}
              onChange={(e) => setParam('categoryId', e.target.value)}
              className={select}
            >
              <option value="">All categories</option>
              {(options?.categories ?? []).map((o) => (
                <option key={o.id} value={o.id}>
                  {o.name}
                </option>
              ))}
            </Select>
          )}
          {has('supplier') && (
            <SearchableSelect
              label="Supplier"
              value={search.get('supplierId') || ''}
              onChange={(v) => setParam('supplierId', v)}
              options={[{ value: '', label: 'All suppliers' }, ...(options?.suppliers ?? []).map((o) => ({ value: String(o.id), label: o.name }))]}
              placeholder="All suppliers"
            />
          )}
          {has('paymentType') && (
            <Select
              label="Payment"
              value={search.get('paymentType') || ''}
              onChange={(e) => setParam('paymentType', e.target.value)}
              className={select}
            >
              <option value="">Cash and credit</option>
              <option value="CASH">Cash</option>
              <option value="CREDIT">Credit / partial</option>
            </Select>
          )}
          {has('method') && (
            <Select label="Paid by" value={search.get('method') || ''} onChange={(e) => setParam('method', e.target.value)} className={select}>
              <option value="">Any way</option>
              {METHODS.map(([v, l]) => (
                <option key={v} value={v}>
                  {l}
                </option>
              ))}
            </Select>
          )}
          {has('account') && (options?.accounts?.length ?? 0) > 0 && (
            <Select
              label="Number / account"
              value={search.get('accountId') || ''}
              onChange={(e) => setParam('accountId', e.target.value)}
              className={select}
            >
              <option value="">All</option>
              {options.accounts
                .filter((a) => !search.get('method') || a.method === search.get('method'))
                .map((o) => (
                  <option key={o.id} value={o.id}>
                    {o.name}
                  </option>
                ))}
            </Select>
          )}
          {has('source') && SOURCES[key] && (
            <Select label="What" value={search.get('source') || ''} onChange={(e) => setParam('source', e.target.value)} className={select}>
              <option value="">Everything</option>
              {SOURCES[key].map(([v, l]) => (
                <option key={v} value={v}>
                  {l}
                </option>
              ))}
            </Select>
          )}
          {has('movementType') && (
            <Select
              label="Movement"
              value={search.get('movementType') || ''}
              onChange={(e) => setParam('movementType', e.target.value)}
              className={select}
            >
              <option value="">All movements</option>
              {MOVEMENTS.map(([v, l]) => (
                <option key={v} value={v}>
                  {l}
                </option>
              ))}
            </Select>
          )}
          {has('status') && (
            <Select label="Show" value={search.get('status') || ''} onChange={(e) => setParam('status', e.target.value)} className={select}>
              <option value="">All credit sales</option>
              <option value="OPEN">Still owed</option>
              <option value="PAID">Fully paid</option>
            </Select>
          )}
          {has('onlyLow') && (
            <label className="flex items-end gap-2 pb-2 text-sm text-navy-700">
              <input
                type="checkbox"
                checked={search.get('onlyLow') === 'true'}
                onChange={(e) => setParam('onlyLow', e.target.checked ? 'true' : '')}
              />
              Low & out of stock only
            </label>
          )}
          {filtersActive && (
            <div className="flex items-end gap-3 pb-2 text-sm">
              <span className="inline-flex items-center gap-1 text-green-700" title="This report will open like this next time">
                <Check size={14} /> Saved
              </span>
              <button
                type="button"
                onClick={() => {
                  saveReportView(user?.userId, key, '')
                  setSearch(new URLSearchParams(), { replace: true })
                }}
                className="inline-flex items-center gap-1 font-medium text-navy-500 hover:text-orange-600"
                title="Back to the report's default period and no filters"
              >
                <RotateCcw size={14} /> Reset
              </button>
            </div>
          )}
        </div>
      )}

      <p className="text-sm text-navy-500">
        {[
          report?.from ? `${report.from} → ${report.to}` : def?.period === 'NONE' && !has('year') ? 'As of now' : null,
          filterText || null,
          report ? `${report.rows.length.toLocaleString()} line${report.rows.length === 1 ? '' : 's'}` : null,
          report && q.trim() ? `${matching.length.toLocaleString()} matching “${q.trim()}”` : null,
        ]
          .filter(Boolean)
          .join(' · ')}
      </p>

      {error && <ErrorState message={error} />}
      {(loading || !def) && !error && <Skeleton className="h-80 w-full rounded-lg" />}

      {!loading && report && !error && (
        <>
          <HighlightCards highlights={report.highlights} previousFrom={report.previousFrom} previousTo={report.previousTo} />

          {report.chart && rows.length > 0 && <ReportChart chart={report.chart} rows={report.rows} columns={report.columns} />}

          {report.notes.length > 0 && (
            <div className="space-y-1 rounded-md bg-navy-50 px-4 py-2.5 text-xs text-navy-600">
              {report.notes.map((n) => (
                <p key={n} className="flex items-start gap-1.5">
                  <Info size={13} className="mt-0.5 shrink-0 text-navy-400" /> {n}
                </p>
              ))}
            </div>
          )}

          {rows.length === 0 ? (
            <p className="rounded-lg border border-navy-100 bg-white px-5 py-10 text-center text-sm text-navy-500">
              Nothing to show for this period and these filters.
            </p>
          ) : (
            <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
              <div className="flex flex-col gap-2 border-b border-navy-100 px-3 py-2.5 sm:flex-row sm:items-center sm:justify-between">
                <label className="relative block w-full sm:w-72">
                  <span className="sr-only">Search these lines</span>
                  <Search size={15} className="pointer-events-none absolute left-2.5 top-1/2 -translate-y-1/2 text-navy-300" />
                  <input
                    type="search"
                    value={q}
                    onChange={(e) => setParam('q', e.target.value)}
                    placeholder="Search these lines…"
                    className="w-full rounded-md border border-navy-200 py-2 pl-8 pr-3 text-sm focus:border-orange-400 focus:outline-none focus:ring-1 focus:ring-orange-400"
                  />
                </label>
                <div className="flex items-center justify-between gap-3 sm:justify-end">
                  {rows.some((r) => r._link) && <span className="text-xs text-navy-400">Click a line to see what's behind it</span>}
                  <ColumnPicker columns={report.columns} hidden={hidden} onChange={(next) => setParam('hide', next.join(','))} />
                </div>
              </div>
              {matching.length === 0 ? (
                <p className="px-5 py-10 text-center text-sm text-navy-500">No line matches “{q}”.</p>
              ) : (
                <div className="max-h-[70vh] overflow-auto">
                  <table className="w-full text-left text-sm">
                    <thead className="sticky top-0 z-10 bg-navy-50 text-navy-500">
                      <tr>
                        {columns.map((c) => {
                          const active = sort?.key === c.key
                          return (
                            <th
                              key={c.key}
                              scope="col"
                              className={`whitespace-nowrap px-3 py-2.5 font-medium ${isNumeric(c.type) ? 'text-right' : ''}`}
                            >
                              <button
                                type="button"
                                onClick={() => setSort(active && sort.dir === 'desc' ? { key: c.key, dir: 'asc' } : { key: c.key, dir: 'desc' })}
                                className={`inline-flex items-center gap-1 hover:text-navy-800 ${active ? 'text-navy-800' : ''}`}
                              >
                                {c.label}
                                {active && (sort.dir === 'asc' ? <ArrowUp size={12} /> : <ArrowDown size={12} />)}
                              </button>
                            </th>
                          )
                        })}
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-navy-50">
                      {matching.slice(0, shown).map((r, i) => (
                        <tr
                          key={i}
                          onClick={
                            r._link
                              ? () => navigate(r._link, { state: { from: { title: def.title, path: location.pathname + location.search } } })
                              : undefined
                          }
                          className={r._link ? 'cursor-pointer hover:bg-orange-50/60' : undefined}
                        >
                          {columns.map((c, ci) => {
                            const v = r[c.key]
                            const negative = isNumeric(c.type) && Number(v) < 0
                            return (
                              <td
                                key={c.key}
                                className={`px-3 py-2 ${isNumeric(c.type) ? 'whitespace-nowrap text-right tabular-nums' : ''} ${
                                  negative ? 'text-red-600' : c.type === 'TEXT' && ci === 0 ? 'font-medium text-navy-800' : 'text-navy-700'
                                } ${c.type === 'DATE' ? 'whitespace-nowrap' : ''}`}
                              >
                                {formatCell(v, c.type)}
                              </td>
                            )
                          })}
                        </tr>
                      ))}
                    </tbody>
                    {Object.keys(totals).length > 0 && (
                      <tfoot className="sticky bottom-0 bg-navy-50 font-semibold text-navy-900">
                        <tr className="border-t-2 border-navy-200">
                          {columns.map((c, i) => (
                            <td key={c.key} className={`px-3 py-2.5 ${isNumeric(c.type) ? 'whitespace-nowrap text-right tabular-nums' : ''}`}>
                              {i === 0
                                ? q.trim()
                                  ? 'Total (matching)'
                                  : 'Total'
                                : totals[c.key] !== undefined
                                  ? formatCell(totals[c.key], c.type)
                                  : ''}
                            </td>
                          ))}
                        </tr>
                      </tfoot>
                    )}
                  </table>
                </div>
              )}
              {matching.length > shown && (
                <div className="flex items-center justify-between border-t border-navy-100 px-4 py-2 text-sm text-navy-500">
                  <span>
                    Showing {shown.toLocaleString()} of {matching.length.toLocaleString()} — the totals and the files include them all.
                  </span>
                  <button type="button" onClick={() => setShown(matching.length)} className="font-medium text-orange-600 hover:text-orange-700">
                    Show all
                  </button>
                </div>
              )}
            </div>
          )}
        </>
      )}

      {key === 'sales-targets' && (
        <TargetsModal
          open={targetsOpen}
          onClose={() => setTargetsOpen(false)}
          year={Number(search.get('year') || yearNow)}
          sellers={options?.sellers ?? []}
          initialUserId={search.get('sellerId') || ''}
          onSaved={() => {
            setTargetsOpen(false)
            setReloadKey((k) => k + 1)
          }}
        />
      )}
    </div>
  )
}
