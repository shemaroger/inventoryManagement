import { useEffect, useState } from 'react'
import { FileDown, FileSpreadsheet, Printer, Paperclip } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import { ErrorState } from '../../components/ui/ListStates'
import Skeleton from '../../components/ui/Skeleton'
import { PAID_BY_LABEL, money, periodRange, today } from './expenseFormat'
import { exportExpenseReportExcel, exportExpenseReportPdf, filterLine } from './expenseReportExport'

const PERIODS = [
  ['TODAY', 'Today'],
  ['THIS_MONTH', 'This month'],
  ['LAST_MONTH', 'Last month'],
  ['THIS_YEAR', 'This year'],
  ['CUSTOM', 'Choose dates'],
]

const rangeFor = (p) => (p === 'TODAY' ? { from: today(), to: today() } : periodRange(p))

function GroupTable({ title, groups, total, count, onPick }) {
  return (
    <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
      <table className="w-full text-sm">
        <thead className="bg-navy-50 text-navy-500">
          <tr>
            <th className="px-4 py-2.5 text-left font-medium">{title}</th>
            <th className="px-3 py-2.5 text-right font-medium">Count</th>
            <th className="px-4 py-2.5 text-right font-medium">Amount</th>
          </tr>
        </thead>
        <tbody className="divide-y divide-navy-50">
          {groups.map((g) => (
            <tr key={g.key}>
              <td className="px-4 py-2 text-navy-700">
                {onPick ? (
                  <button type="button" onClick={() => onPick(g)} className="text-left hover:text-orange-600" title="Show only this">
                    {g.label}
                  </button>
                ) : (
                  g.label
                )}
              </td>
              <td className="px-3 py-2 text-right tabular-nums text-navy-500">{g.count}</td>
              <td className="px-4 py-2 text-right font-medium tabular-nums text-navy-800">{money(g.paid)}</td>
            </tr>
          ))}
        </tbody>
        <tfoot>
          <tr className="border-t-2 border-navy-200 bg-navy-50/60">
            <td className="px-4 py-2.5 font-semibold text-navy-800">Total</td>
            <td className="px-3 py-2.5 text-right tabular-nums text-navy-600">{count}</td>
            <td className="px-4 py-2.5 text-right font-bold tabular-nums text-navy-900">{money(total)} RWF</td>
          </tr>
        </tfoot>
      </table>
    </div>
  )
}

// What was spent in a period, by category (Transport 30,000 · Fuel 50,000 … Total), by how it
// was paid and by who recorded it, with every expense listed — to print, or save as PDF / Excel.
export default function ExpenseReportTab({ categories, onOpenExpense }) {
  const { showToast } = useToast()
  const [period, setPeriod] = useState('THIS_MONTH')
  const [range, setRange] = useState(() => rangeFor('THIS_MONTH'))
  const [categoryId, setCategoryId] = useState('')
  const [method, setMethod] = useState('')
  const [recordedById, setRecordedById] = useState('')
  const [recorders, setRecorders] = useState([])
  const [report, setReport] = useState(null)
  const [error, setError] = useState(null)
  const [exporting, setExporting] = useState(null)

  useEffect(() => {
    axiosClient
      .get('/expenses/recorders')
      .then((res) => setRecorders(res.data.data))
      .catch(() => {})
  }, [])

  useEffect(() => {
    if (!range.from || !range.to) return
    let cancelled = false
    setReport(null)
    setError(null)
    const params = { from: range.from, to: range.to }
    if (categoryId) params.categoryId = categoryId
    if (method) params.method = method
    if (recordedById) params.recordedById = recordedById
    axiosClient
      .get('/expenses/report', { params })
      .then((res) => !cancelled && setReport(res.data.data))
      .catch((err) => !cancelled && setError(err.response?.data?.message || 'Could not load the report'))
    return () => {
      cancelled = true
    }
  }, [range, categoryId, method, recordedById])

  function choosePeriod(p) {
    setPeriod(p)
    if (p !== 'CUSTOM') setRange(rangeFor(p))
  }

  const filters = {
    category: categories.find((c) => String(c.id) === String(categoryId))?.name,
    method: PAID_BY_LABEL[method],
    recorder: recorders.find((r) => String(r.id) === String(recordedById))?.fullName,
  }

  async function run(kind) {
    setExporting(kind)
    try {
      if (kind === 'excel') await exportExpenseReportExcel(report, filters)
      else await exportExpenseReportPdf(report, filters, kind)
    } catch {
      showToast('Could not create the file', { type: 'error' })
    } finally {
      setExporting(null)
    }
  }

  const select = 'rounded-md border border-navy-200 bg-white px-3 py-2 text-sm text-navy-700'

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-end gap-3">
        <div className="w-full sm:w-44">
          <Select label="Period" value={period} onChange={(e) => choosePeriod(e.target.value)}>
            {PERIODS.map(([v, l]) => (
              <option key={v} value={v}>
                {l}
              </option>
            ))}
          </Select>
        </div>
        {period === 'CUSTOM' && (
          <>
            <div className="w-[calc(50%-0.375rem)] sm:w-40">
              <Input label="From" type="date" value={range.from} onChange={(e) => setRange((r) => ({ ...r, from: e.target.value }))} />
            </div>
            <div className="w-[calc(50%-0.375rem)] sm:w-40">
              <Input label="To" type="date" value={range.to} onChange={(e) => setRange((r) => ({ ...r, to: e.target.value }))} />
            </div>
          </>
        )}
        <select value={categoryId} onChange={(e) => setCategoryId(e.target.value)} aria-label="Category" className={select}>
          <option value="">All categories</option>
          {categories.map((c) => (
            <option key={c.id} value={c.id}>
              {c.name}
            </option>
          ))}
        </select>
        <select value={method} onChange={(e) => setMethod(e.target.value)} aria-label="Paid by" className={select}>
          <option value="">Cash and bank</option>
          {Object.entries(PAID_BY_LABEL).map(([v, l]) => (
            <option key={v} value={v}>
              {l}
            </option>
          ))}
        </select>
        <select value={recordedById} onChange={(e) => setRecordedById(e.target.value)} aria-label="Recorded by" className={select}>
          <option value="">Anyone</option>
          {recorders.map((r) => (
            <option key={r.id} value={r.id}>
              Recorded by {r.fullName}
            </option>
          ))}
        </select>
      </div>

      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <p className="text-sm text-navy-500">
          {range.from} → {range.to}
          {filterLine(filters) && ` · ${filterLine(filters)}`} · voided expenses are left out
        </p>
        <div className="flex flex-wrap gap-2">
          <Button variant="secondary" onClick={() => run('print')} loading={exporting === 'print'} disabled={!report || report.count === 0}>
            <Printer size={15} /> Print
          </Button>
          <Button variant="secondary" onClick={() => run('download')} loading={exporting === 'download'} disabled={!report || report.count === 0}>
            <FileDown size={15} /> PDF
          </Button>
          <Button variant="secondary" onClick={() => run('excel')} loading={exporting === 'excel'} disabled={!report || report.count === 0}>
            <FileSpreadsheet size={15} /> Excel
          </Button>
        </div>
      </div>

      {error && <ErrorState message={error} />}
      {!report && !error && <Skeleton className="h-64 w-full rounded-lg" />}

      {report && report.count === 0 && (
        <p className="rounded-lg border border-navy-100 bg-white px-5 py-8 text-center text-sm text-navy-500">
          No expenses recorded for this period and filter.
        </p>
      )}

      {report && report.count > 0 && (
        <>
          <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
            {[
              ['Total spent', `${money(report.paid)} RWF`],
              ['Expenses', report.count],
              ['VAT reclaimable', money(report.vat)],
              ['With a receipt', `${report.withReceipts} of ${report.count}`],
            ].map(([label, value]) => (
              <div key={label} className="min-w-0 rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
                <p className="text-xs text-navy-500">{label}</p>
                <p className="mt-1 truncate text-lg font-bold tabular-nums text-navy-800" title={String(value)}>
                  {value}
                </p>
              </div>
            ))}
          </div>

          <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
            <div className="lg:col-span-2">
              <GroupTable
                title="Expense"
                groups={report.byCategory}
                total={report.paid}
                count={report.count}
                onPick={(g) => setCategoryId(String(categories.find((c) => c.code === g.key)?.id ?? ''))}
              />
            </div>
            <div className="space-y-4">
              <GroupTable title="Paid by" groups={report.byMethod} total={report.paid} count={report.count} onPick={(g) => setMethod(g.key)} />
              <GroupTable
                title="Recorded by"
                groups={report.byRecorder}
                total={report.paid}
                count={report.count}
                onPick={(g) => setRecordedById(g.key)}
              />
            </div>
          </div>

          <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
            <div className="border-b border-navy-100 px-4 py-3">
              <h3 className="text-sm font-semibold text-navy-700">Every expense ({report.count})</h3>
            </div>
            <div className="overflow-x-auto">
              <table className="w-full min-w-[44rem] text-left text-sm">
                <thead className="bg-navy-50 text-navy-500">
                  <tr>
                    <th className="px-4 py-2.5 font-medium">Date</th>
                    <th className="px-3 py-2.5 font-medium">Description</th>
                    <th className="px-3 py-2.5 font-medium">Category</th>
                    <th className="px-3 py-2.5 font-medium">Paid by</th>
                    <th className="px-3 py-2.5 font-medium">Recorded by</th>
                    <th className="px-4 py-2.5 text-right font-medium">Amount</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-navy-50">
                  {report.expenses.map((e) => (
                    <tr key={e.id} onClick={() => onOpenExpense(e)} className="cursor-pointer hover:bg-navy-50/60">
                      <td className="whitespace-nowrap px-4 py-2 text-navy-600">{e.expenseDate}</td>
                      <td className="px-3 py-2">
                        <span className="flex items-center gap-1.5 font-medium text-navy-800">
                          {e.description}
                          {e.receiptCount > 0 && <Paperclip size={13} className="shrink-0 text-navy-400" aria-label="Receipt attached" />}
                        </span>
                        {e.payee && <span className="block text-xs text-navy-400">{e.payee}</span>}
                      </td>
                      <td className="px-3 py-2 text-navy-600">{e.categoryName}</td>
                      <td className="px-3 py-2 text-navy-600">{PAID_BY_LABEL[e.paidMethod]}</td>
                      <td className="px-3 py-2 text-navy-600">{e.createdByName ?? '—'}</td>
                      <td className="whitespace-nowrap px-4 py-2 text-right font-medium tabular-nums text-navy-800">{money(e.amount)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
        </>
      )}
    </div>
  )
}
