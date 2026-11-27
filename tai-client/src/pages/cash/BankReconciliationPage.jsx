import { useEffect, useMemo, useState } from 'react'
import { CheckCircle2, Circle, Landmark, AlertTriangle, ListChecks } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Input from '../../components/ui/Input'
import Select from '../../components/ui/Select'
import TableSearchInput from '../../components/ui/TableSearchInput'
import { SkeletonRows } from '../../components/ui/Skeleton'
import { ErrorState, EmptyState } from '../../components/ui/ListStates'
import { todayIso } from '../../utils/dates'

const PAGE = 200
const money = (n) => Number(n || 0).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })

// Match-and-tick reconciliation against a bank or cash statement: choose the statement's date,
// tick each line that appears on it (or all of them at once), then compare the reconciled balance
// with the statement's closing balance. Unreconciled lines are shown first; a year of activity
// is thousands of lines, so the list is narrowed and shown in chunks.
export default function BankReconciliationPage() {
  const { can } = useAuth()
  const canReconcile = can('CASH_MANAGE')
  const { showToast } = useToast()

  const [accounts, setAccounts] = useState([])
  const [accountId, setAccountId] = useState('')
  const [statementDate, setStatementDate] = useState(todayIso())
  const [statementBalance, setStatementBalance] = useState('')
  const [show, setShow] = useState('UNRECONCILED')
  const [from, setFrom] = useState('')
  const [search, setSearch] = useState('')
  const [limit, setLimit] = useState(PAGE)

  const [ledger, setLedger] = useState(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState(null)
  const [togglingId, setTogglingId] = useState(null)
  const [bulkSaving, setBulkSaving] = useState(false)

  useEffect(() => {
    axiosClient
      .get('/accounts')
      .then((res) => {
        const cashLike = res.data.data.filter((a) => a.code === '1000' || a.code === '1010')
        setAccounts(cashLike)
        if (cashLike.length > 0) setAccountId(String(cashLike.find((a) => a.code === '1010')?.id ?? cashLike[0].id))
      })
      .catch(() => {})
  }, [])

  useEffect(() => {
    if (!accountId || !statementDate) return
    let cancelled = false
    setLoading(true)
    setError(null)
    axiosClient
      .get(`/accounts/${accountId}/ledger`, { params: { endDate: statementDate } })
      .then((res) => !cancelled && setLedger(res.data.data))
      .catch((err) => !cancelled && setError(err.response?.data?.message || 'Failed to load ledger'))
      .finally(() => !cancelled && setLoading(false))
    return () => {
      cancelled = true
    }
  }, [accountId, statementDate])

  useEffect(() => {
    setLimit(PAGE)
  }, [accountId, statementDate, show, from, search])

  const lines = useMemo(() => ledger?.lines ?? [], [ledger])
  const reconciledTotal = useMemo(
    () => Number(ledger?.openingBalance ?? 0) + lines.filter((l) => l.reconciled).reduce((sum, l) => sum + Number(l.netAmount), 0),
    [ledger, lines],
  )
  const unreconciled = lines.filter((l) => !l.reconciled)
  const unreconciledNet = unreconciled.reduce((sum, l) => sum + Number(l.netAmount), 0)
  const statementDiff = statementBalance !== '' ? Number(statementBalance) - reconciledTotal : null

  const shown = useMemo(() => {
    const q = search.trim().toLowerCase()
    return lines
      .filter((l) => (show === 'ALL' ? true : show === 'RECONCILED' ? l.reconciled : !l.reconciled))
      .filter((l) => !from || l.date >= from)
      .filter((l) => !q || `${l.description} ${l.reference || ''}`.toLowerCase().includes(q) || money(Math.abs(l.netAmount)).includes(q))
      .slice()
      .reverse() // newest first
  }, [lines, show, from, search])

  function markLocally(ids, reconciled) {
    const set = new Set(ids)
    setLedger((prev) => ({ ...prev, lines: prev.lines.map((l) => (set.has(l.lineId) ? { ...l, reconciled } : l)) }))
  }

  async function toggleReconciled(line) {
    setTogglingId(line.lineId)
    try {
      await axiosClient.patch(`/accounts/ledger-lines/${line.lineId}/${line.reconciled ? 'unreconcile' : 'reconcile'}`)
      markLocally([line.lineId], !line.reconciled)
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to update reconciliation status', { type: 'error' })
    } finally {
      setTogglingId(null)
    }
  }

  async function tickAllShown() {
    const ids = shown.filter((l) => !l.reconciled).map((l) => l.lineId)
    if (ids.length === 0) return
    if (!window.confirm(`Tick ${ids.length} line(s) as appearing on the statement?`)) return
    setBulkSaving(true)
    try {
      await axiosClient.post('/accounts/ledger-lines/reconcile', { lineIds: ids, reconciled: true })
      markLocally(ids, true)
      showToast(`${ids.length} line(s) ticked`, { type: 'success' })
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not tick the lines', { type: 'error' })
    } finally {
      setBulkSaving(false)
    }
  }

  const untickedShown = shown.filter((l) => !l.reconciled).length

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-2xl font-bold text-navy-800">Bank Reconciliation</h2>
        <p className="text-navy-400">
          Pick your statement&apos;s date, tick each line that appears on it, then check the reconciled balance against the statement&apos;s closing balance.
        </p>
      </div>

      <div className="flex flex-wrap items-end gap-3 rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
        <Select label="Account" value={accountId} onChange={(e) => setAccountId(e.target.value)} className="w-48">
          {accounts.map((a) => (
            <option key={a.id} value={a.id}>
              {a.code} — {a.name}
            </option>
          ))}
        </Select>
        <Input label="Statement date" type="date" max={todayIso()} value={statementDate} onChange={(e) => setStatementDate(e.target.value)} className="w-44" />
        <Input
          label="Statement closing balance"
          type="number"
          step="0.01"
          value={statementBalance}
          onChange={(e) => setStatementBalance(e.target.value)}
          className="w-56"
        />
      </div>

      {error && <ErrorState message={error} />}

      {!error && ledger && (
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
          <div className="rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
            <p className="text-xs font-medium uppercase tracking-wide text-navy-400">Reconciled balance</p>
            <p className="mt-1 text-xl font-bold tabular-nums text-navy-800">{money(reconciledTotal)}</p>
          </div>
          <div className="rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
            <p className="text-xs font-medium uppercase tracking-wide text-navy-400">Books on {statementDate}</p>
            <p className="mt-1 text-xl font-bold tabular-nums text-navy-800">{money(ledger.closingBalance)}</p>
          </div>
          <div className="rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
            <p className="text-xs font-medium uppercase tracking-wide text-navy-400">Not ticked yet</p>
            <p className="mt-1 text-xl font-bold tabular-nums text-navy-800">{unreconciled.length}</p>
            <p className="text-xs text-navy-400">net {money(unreconciledNet)}</p>
          </div>
          <div
            className={`rounded-lg border p-4 shadow-sm ${
              statementDiff === null ? 'border-navy-100 bg-white' : Math.abs(statementDiff) < 0.005 ? 'border-green-200 bg-green-50' : 'border-orange-200 bg-orange-50'
            }`}
          >
            <p className="text-xs font-medium uppercase tracking-wide text-navy-400">Difference vs. statement</p>
            <p
              className={`mt-1 flex items-center gap-1 text-xl font-bold tabular-nums ${
                statementDiff === null ? 'text-navy-800' : Math.abs(statementDiff) < 0.005 ? 'text-green-700' : 'text-orange-700'
              }`}
            >
              {statementDiff !== null && Math.abs(statementDiff) >= 0.005 && <AlertTriangle size={18} />}
              {statementDiff === null ? '—' : money(statementDiff)}
            </p>
            {statementDiff === null && <p className="text-xs text-navy-400">Enter the statement&apos;s closing balance</p>}
          </div>
        </div>
      )}

      <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
        <div className="flex flex-wrap items-end gap-3 border-b border-navy-100 px-4 py-3">
          <Select label="Show" value={show} onChange={(e) => setShow(e.target.value)} className="w-44">
            <option value="UNRECONCILED">Not ticked yet</option>
            <option value="RECONCILED">Ticked</option>
            <option value="ALL">All lines</option>
          </Select>
          <Input label="From" type="date" value={from} max={statementDate} onChange={(e) => setFrom(e.target.value)} className="w-44" />
          <TableSearchInput value={search} onChange={setSearch} placeholder="Description, reference or amount…" className="w-full sm:w-64" />
          {canReconcile && untickedShown > 0 && (
            <Button variant="secondary" onClick={tickAllShown} loading={bulkSaving} className="ml-auto">
              <ListChecks size={16} /> Tick all {untickedShown} shown
            </Button>
          )}
        </div>
        <div className="overflow-x-auto">
          {loading ? (
            <table className="w-full text-left text-sm">
              <SkeletonRows rows={5} columns={6} />
            </table>
          ) : !error && shown.length > 0 ? (
            <table className="w-full text-left text-sm">
              <thead className="bg-navy-50 text-navy-500">
                <tr>
                  <th className="px-4 py-3 font-medium">Ticked</th>
                  <th className="px-4 py-3 font-medium">Date</th>
                  <th className="px-4 py-3 font-medium">Description</th>
                  <th className="px-4 py-3 text-right font-medium">In</th>
                  <th className="px-4 py-3 text-right font-medium">Out</th>
                  <th className="px-4 py-3 text-right font-medium">Balance</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-navy-100">
                {shown.slice(0, limit).map((l) => (
                  <tr key={l.lineId} className={l.reconciled ? 'bg-green-50/40' : ''}>
                    <td className="px-4 py-2.5">
                      <button
                        type="button"
                        onClick={() => toggleReconciled(l)}
                        disabled={!canReconcile || togglingId === l.lineId}
                        aria-label={l.reconciled ? 'Mark unreconciled' : 'Mark reconciled'}
                        className="text-navy-400 hover:text-orange-600 disabled:opacity-50"
                      >
                        {l.reconciled ? <CheckCircle2 size={18} className="text-green-600" /> : <Circle size={18} />}
                      </button>
                    </td>
                    <td className="whitespace-nowrap px-4 py-2.5 text-navy-600">{l.date}</td>
                    <td className="px-4 py-2.5 text-navy-800">
                      {l.description}
                      {l.reference && <span className="block text-xs text-navy-400">{l.reference}</span>}
                    </td>
                    <td className="px-4 py-2.5 text-right tabular-nums text-navy-600">{Number(l.debit) > 0 ? money(l.debit) : '—'}</td>
                    <td className="px-4 py-2.5 text-right tabular-nums text-navy-600">{Number(l.credit) > 0 ? money(l.credit) : '—'}</td>
                    <td className="px-4 py-2.5 text-right font-medium tabular-nums text-navy-800">{money(l.runningBalance)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          ) : (
            !error && (
              <EmptyState
                icon={Landmark}
                title={lines.length === 0 ? 'No activity to reconcile' : show === 'UNRECONCILED' ? 'Everything up to this date is ticked' : 'No lines match'}
                description={lines.length === 0 ? 'This account has no entries up to the statement date.' : 'Change the filters to see other lines.'}
              />
            )
          )}
        </div>
        {!loading && shown.length > limit && (
          <button
            type="button"
            onClick={() => setLimit((n) => n + PAGE)}
            className="w-full border-t border-navy-100 py-2.5 text-sm font-medium text-orange-600 hover:bg-orange-50/50"
          >
            Show {Math.min(PAGE, shown.length - limit)} more of {shown.length - limit} remaining
          </button>
        )}
      </div>
    </div>
  )
}
