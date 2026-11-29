import { useEffect, useState } from 'react'
import { useParams, useSearchParams } from 'react-router-dom'
import { Paperclip, Plus, Receipt } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import TableSearchInput from '../../components/ui/TableSearchInput'
import { SkeletonRows } from '../../components/ui/Skeleton'
import { EmptyState, ErrorState } from '../../components/ui/ListStates'
import { TablePagination } from '../../components/ui/Table'
import useDebouncedValue from '../../hooks/useDebouncedValue'
import RecordExpenseModal from './RecordExpenseModal'
import DueExpensesPanel from './DueExpensesPanel'
import RecurringExpensesTab from './RecurringExpensesTab'
import ExpenseDrawer from './ExpenseDrawer'
import ExpenseReportTab from './ExpenseReportTab'
import { PAID_BY_LABEL, money, periodRange } from './expenseFormat'

// The three parts of Expenses, opened from the side menu (Expenses › Expenses / Regular
// expenses / Report) — there are no tabs on the page, so the menu is the one place to switch.
const SECTIONS = {
  expenses: { title: 'Expenses', intro: 'Everything the business spends money on. Each expense is posted to the accounts automatically.' },
  regular: {
    title: 'Regular expenses',
    intro: 'Rent, salaries, casual wages, subscriptions… Set each one up once — when it falls due it appears under Expenses to record or skip.',
  },
  report: { title: 'Expense report', intro: 'What was spent in a period, by category, payment method and who recorded it — to print or save.' },
}

const PERIODS = [
  ['THIS_MONTH', 'This month'],
  ['LAST_MONTH', 'Last month'],
  ['THIS_YEAR', 'This year'],
  ['CUSTOM', 'Choose dates'],
]

// Every business expense — rent, salaries, fuel, bills… — recorded once, with its accounting
// entry posted automatically, and what was spent per category for the chosen period.
export default function ExpensesPage() {
  const { can } = useAuth()
  const canRecord = can('EXPENSE_RECORD')

  const [period, setPeriod] = useState('THIS_MONTH')
  const [range, setRange] = useState(() => periodRange('THIS_MONTH'))
  const [categoryId, setCategoryId] = useState('')
  const [method, setMethod] = useState('')
  const [status, setStatus] = useState('')
  const [search, setSearch] = useState('')
  const [recordedById, setRecordedById] = useState('')
  const [recorders, setRecorders] = useState([])
  const q = useDebouncedValue(search, 300)
  const [page, setPage] = useState(0)

  const [categories, setCategories] = useState([])
  const [data, setData] = useState({
    content: [],
    totalPages: 0,
    totalElements: 0,
  })
  const [summary, setSummary] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [reloadKey, setReloadKey] = useState(0)
  const [recording, setRecording] = useState(false)
  const [selected, setSelected] = useState(null)
  // Which part is shown comes from the address: /expenses, /expenses/regular, /expenses/report.
  const { tab: tabParam } = useParams()
  const tab = SECTIONS[tabParam] ? tabParam : 'expenses'
  // "+ New → Record expense" lands here with ?record=1.
  const [searchParams, setSearchParams] = useSearchParams()
  useEffect(() => {
    if (searchParams.get('record') !== '1') return
    // The link already points at the Expenses page; just open the form.
    if (canRecord) setRecording(true)
    setSearchParams({}, { replace: true })
  }, [searchParams, canRecord, setSearchParams])

  useEffect(() => {
    axiosClient
      .get('/expenses/categories')
      .then((res) => setCategories(res.data.data))
      .catch(() => {})
    axiosClient
      .get('/expenses/recorders')
      .then((res) => setRecorders(res.data.data))
      .catch(() => {})
  }, [])

  function choosePeriod(p) {
    setPeriod(p)
    if (p !== 'CUSTOM') setRange(periodRange(p))
    setPage(0)
  }

  useEffect(() => {
    setPage(0)
  }, [categoryId, method, status, q, recordedById])

  useEffect(() => {
    if (!range.from || !range.to) return
    let cancelled = false
    setLoading(true)
    setError(null)
    const params = { from: range.from, to: range.to, page, size: 20 }
    if (categoryId) params.categoryId = categoryId
    if (method) params.method = method
    if (status) params.status = status
    if (q.trim()) params.q = q.trim()
    if (recordedById) params.recordedById = recordedById
    Promise.all([
      axiosClient.get('/expenses', { params }),
      axiosClient.get('/expenses/summary', {
        params: { from: range.from, to: range.to },
      }),
    ])
      .then(([list, sum]) => {
        if (cancelled) return
        setData(list.data.data)
        setSummary(sum.data.data)
      })
      .catch((err) => !cancelled && setError(err.response?.data?.message || 'Could not load expenses'))
      .finally(() => !cancelled && setLoading(false))
    return () => {
      cancelled = true
    }
  }, [range, categoryId, method, status, q, recordedById, page, reloadKey])

  const reload = () => setReloadKey((k) => k + 1)
  const expenses = data.content

  return (
    <div className="space-y-6">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <h2 className="text-2xl font-bold text-navy-800">{SECTIONS[tab].title}</h2>
          <p className="text-navy-400">{SECTIONS[tab].intro}</p>
        </div>
        {canRecord && tab === 'expenses' && (
          <Button onClick={() => setRecording(true)} className="shrink-0">
            <Plus size={16} /> Record expense
          </Button>
        )}
      </div>


      {tab === 'regular' ? (
        <RecurringExpensesTab categories={categories} canManage={canRecord} onChanged={reload} />
      ) : tab === 'report' ? (
        <ExpenseReportTab key={reloadKey} categories={categories} onOpenExpense={setSelected} />
      ) : (
        <>
          <DueExpensesPanel reloadKey={reloadKey} canRecord={canRecord} onRecorded={reload} />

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
            <p className="pb-2 text-sm text-navy-500">
              {range.from} → {range.to}
            </p>
          </div>

          {summary && (
            <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
              <div className="rounded-lg border border-navy-100 bg-white p-5 shadow-sm">
                <p className="text-sm text-navy-500">Spent in this period</p>
                <p className="mt-1 text-3xl font-bold tabular-nums text-navy-800">{money(summary.total)}</p>
                <p className="mt-1 text-xs text-navy-400">
                  {summary.count} expense{summary.count === 1 ? '' : 's'} · before reclaimed VAT · voided ones not counted
                </p>
              </div>
              <div className="rounded-lg border border-navy-100 bg-white p-5 shadow-sm lg:col-span-2">
                <p className="mb-2 text-sm font-semibold text-navy-700">By category</p>
                {summary.categories.length === 0 ? (
                  <p className="text-sm text-navy-400">Nothing spent in this period.</p>
                ) : (
                  <table className="w-full text-sm">
                    <tbody className="divide-y divide-navy-50">
                      {summary.categories.map((c) => (
                        <tr key={c.categoryId}>
                          <td className="py-1.5">
                            <button
                              type="button"
                              onClick={() => setCategoryId(String(c.categoryId))}
                              className="text-left text-navy-700 hover:text-orange-600"
                              title="Show only this category"
                            >
                              {c.name}
                            </button>
                          </td>
                          <td className="py-1.5 text-right text-xs text-navy-400">{c.count}×</td>
                          <td className="w-16 py-1.5 text-right text-xs tabular-nums text-navy-500">
                            {Number(summary.total) > 0 ? Math.round((Number(c.total) / Number(summary.total)) * 100) : 0}%
                          </td>
                          <td className="w-32 py-1.5 text-right font-medium tabular-nums text-navy-800">{money(c.total)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </div>
            </div>
          )}

          <div className="flex flex-wrap items-center gap-3">
            <TableSearchInput
              value={search}
              onChange={setSearch}
              placeholder="Search description, paid to, receipt no.…"
              className="w-full sm:w-72"
            />
            <select
              value={categoryId}
              onChange={(e) => setCategoryId(e.target.value)}
              aria-label="Category"
              className="rounded-md border border-navy-200 bg-white px-3 py-2 text-sm text-navy-700"
            >
              <option value="">All categories</option>
              {categories.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.name}
                </option>
              ))}
            </select>
            <select
              value={method}
              onChange={(e) => setMethod(e.target.value)}
              aria-label="Paid by"
              className="rounded-md border border-navy-200 bg-white px-3 py-2 text-sm text-navy-700"
            >
              <option value="">Any payment</option>
              {Object.entries(PAID_BY_LABEL).map(([v, l]) => (
                <option key={v} value={v}>
                  {l}
                </option>
              ))}
            </select>
            <select
              value={status}
              onChange={(e) => setStatus(e.target.value)}
              aria-label="Status"
              className="rounded-md border border-navy-200 bg-white px-3 py-2 text-sm text-navy-700"
            >
              <option value="">Recorded and voided</option>
              <option value="RECORDED">Recorded only</option>
              <option value="VOIDED">Voided only</option>
            </select>
            <select
              value={recordedById}
              onChange={(e) => setRecordedById(e.target.value)}
              aria-label="Recorded by"
              className="rounded-md border border-navy-200 bg-white px-3 py-2 text-sm text-navy-700"
            >
              <option value="">Recorded by anyone</option>
              {recorders.map((r) => (
                <option key={r.id} value={r.id}>
                  {r.fullName}
                </option>
              ))}
            </select>
          </div>

          {error && <ErrorState message={error} />}

          <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
            {/* Phones: one card per expense */}
            <ul className="divide-y divide-navy-100 sm:hidden">
              {!loading &&
                expenses.map((e) => (
                  <li key={e.id}>
                    <button
                      type="button"
                      onClick={() => setSelected(e)}
                      className="flex w-full items-start justify-between gap-3 px-4 py-3 text-left"
                    >
                      <div className="min-w-0">
                        <p className={`truncate font-medium ${e.status === 'VOIDED' ? 'text-navy-400 line-through' : 'text-navy-800'}`}>
                          {e.description}
                        </p>
                        <p className="flex items-center gap-1 truncate text-xs text-navy-500">
                          {e.receiptCount > 0 && <Paperclip size={12} className="shrink-0" aria-label="Receipt attached" />}
                          {e.expenseDate} · {e.categoryName} · {PAID_BY_LABEL[e.paidMethod]}
                          {e.createdByName && ` · ${e.createdByName}`}
                        </p>
                      </div>
                      <div className="shrink-0 text-right">
                        <p className="font-medium tabular-nums text-navy-800">{money(e.amount)}</p>
                        {e.status === 'VOIDED' && <Badge variant="danger">Voided</Badge>}
                      </div>
                    </button>
                  </li>
                ))}
            </ul>

            <div className="hidden overflow-x-auto sm:block">
              <table className="w-full text-left text-sm">
                <thead className="bg-navy-50 text-navy-500">
                  <tr>
                    <th className="px-4 py-3 font-medium">Date</th>
                    <th className="px-4 py-3 font-medium">No.</th>
                    <th className="px-4 py-3 font-medium">Description</th>
                    <th className="px-4 py-3 font-medium">Category</th>
                    <th className="px-4 py-3 font-medium">Paid by</th>
                    <th className="px-4 py-3 font-medium">Recorded by</th>
                    <th className="px-4 py-3 text-right font-medium">Amount</th>
                  </tr>
                </thead>
                {loading ? (
                  <SkeletonRows rows={6} columns={7} />
                ) : (
                  <tbody className="divide-y divide-navy-100">
                    {expenses.map((e) => {
                      const voided = e.status === 'VOIDED'
                      return (
                        <tr key={e.id} onClick={() => setSelected(e)} className="cursor-pointer hover:bg-navy-50/60">
                          <td className="whitespace-nowrap px-4 py-3 text-navy-600">{e.expenseDate}</td>
                          <td className="whitespace-nowrap px-4 py-3 text-navy-500">{e.expenseNumber}</td>
                          <td className="px-4 py-3">
                            <p className={`flex items-center gap-1.5 font-medium ${voided ? 'text-navy-400 line-through' : 'text-navy-800'}`}>
                              {e.description}
                              {e.receiptCount > 0 && (
                                <Paperclip size={13} className="shrink-0 text-navy-400" aria-label={`${e.receiptCount} receipt${e.receiptCount === 1 ? '' : 's'} attached`} />
                              )}
                            </p>
                            {(e.payee || voided) && (
                              <p className="text-xs text-navy-400">
                                {e.payee}
                                {voided && (
                                  <>
                                    {e.payee && ' · '}
                                    <span className="text-red-600">Voided</span>
                                  </>
                                )}
                              </p>
                            )}
                          </td>
                          <td className="px-4 py-3 text-navy-600">{e.categoryName}</td>
                          <td className="px-4 py-3 text-navy-600">
                            {PAID_BY_LABEL[e.paidMethod]}
                            {e.paidAccountLabel && <span className="block text-xs text-navy-400">{e.paidAccountLabel}</span>}
                          </td>
                          <td className="px-4 py-3 text-navy-600">{e.createdByName ?? '—'}</td>
                          <td className="whitespace-nowrap px-4 py-3 text-right">
                            <span className={`font-medium tabular-nums ${voided ? 'text-navy-400 line-through' : 'text-navy-800'}`}>
                              {money(e.amount)}
                            </span>
                            {Number(e.vatAmount) > 0 && <span className="block text-xs text-navy-400">incl. VAT {money(e.vatAmount)}</span>}
                          </td>
                        </tr>
                      )
                    })}
                  </tbody>
                )}
              </table>
            </div>

            {!loading && !error && expenses.length === 0 && (
              <EmptyState
                icon={Receipt}
                title="No expenses in this period"
                description={canRecord ? 'Record rent, salaries, fuel, bills — anything the business pays for.' : 'Try another period or filter.'}
              />
            )}
            {!loading && !error && data.totalElements > 0 && <TablePagination page={page} totalPages={data.totalPages} onPageChange={setPage} />}
          </div>
        </>
      )}

      <RecordExpenseModal open={recording} onClose={() => setRecording(false)} onSaved={reload} categories={categories} />
      <ExpenseDrawer
        expense={selected}
        canVoid={canRecord}
        onClose={() => setSelected(null)}
        onChanged={(updated) => {
          setSelected(updated)
          reload()
        }}
        onReceiptsChanged={(count) => {
          setSelected((s) => (s ? { ...s, receiptCount: count } : s))
          setData((d) => ({ ...d, content: d.content.map((x) => (x.id === selected?.id ? { ...x, receiptCount: count } : x)) }))
        }}
      />
    </div>
  )
}
