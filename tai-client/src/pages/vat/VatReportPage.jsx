import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { Download, Percent, AlertTriangle, CheckCircle2, Landmark } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import Input from '../../components/ui/Input'
import Button from '../../components/ui/Button'
import { ErrorState } from '../../components/ui/ListStates'
import Skeleton from '../../components/ui/Skeleton'
import Select from '../../components/ui/Select'
import { useAuth } from '../../context/AuthContext'
import { useToast } from '../../components/ui/ToastProvider'
import ReceivingAccountSelect from '../sales/ReceivingAccountSelect'
import { accountsFor, useReceivingAccounts } from '../sales/receivingAccounts'
import { todayIso, firstOfMonthIso } from '../../utils/dates'

function firstOfMonth() {
  return firstOfMonthIso()
}

const money = (n) => Number(n || 0).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })

export default function VatReportPage() {
  const [startDate, setStartDate] = useState(firstOfMonth())
  const [endDate, setEndDate] = useState(() => todayIso())
  const [report, setReport] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [reloadKey, setReloadKey] = useState(0)
  const { can } = useAuth()
  const { showToast } = useToast()
  const accounts = useReceivingAccounts()
  const [paying, setPaying] = useState(false)
  const [pay, setPay] = useState({ paymentDate: todayIso(), method: 'BANK_TRANSFER', accountId: '' })
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    let cancelled = false
    setLoading(true)
    setError(null)
    axiosClient
      .get('/reports/vat', { params: { startDate, endDate } })
      .then((res) => {
        if (!cancelled) setReport(res.data.data)
      })
      .catch((err) => {
        if (!cancelled) setError(err.response?.data?.message || 'Failed to load VAT report')
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [startDate, endDate, reloadKey])

  async function handleExport() {
    const res = await axiosClient.get('/reports/vat/export', { params: { startDate, endDate }, responseType: 'blob' })
    const url = window.URL.createObjectURL(new Blob([res.data]))
    const a = document.createElement('a')
    a.href = url
    a.download = `vat-report-${startDate}-to-${endDate}.csv`
    document.body.appendChild(a)
    a.click()
    a.remove()
    window.URL.revokeObjectURL(url)
  }

  const isRefund = report && Number(report.netVatPayable) < 0
  const today = todayIso()
  const due = report ? Number(report.balanceDue) : 0
  const canSettle = can('JOURNAL_POST') && report && !report.settledOn && endDate < today && due > 0
  const needsAccount = pay.method !== 'CASH' && accountsFor(accounts, pay.method, pay.accountId).length > 0

  async function recordPayment() {
    if (needsAccount && !pay.accountId) {
      showToast('Choose the account it was paid from', { type: 'error' })
      return
    }
    setSaving(true)
    try {
      await axiosClient.post('/reports/vat/settle', {
        startDate,
        endDate,
        paymentDate: pay.paymentDate,
        method: pay.method,
        accountId: needsAccount ? Number(pay.accountId) : null,
      })
      showToast('VAT payment recorded', { type: 'success' })
      setPaying(false)
      setReloadKey((k) => k + 1)
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not record the VAT payment', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <h2 className="text-2xl font-bold text-navy-800">VAT Report</h2>
          <p className="text-navy-400">Output VAT collected on sales, input VAT reclaimable on purchases, and the net amount owed to RRA — derived directly from the General Ledger's VAT control accounts.</p>
        </div>
        <Button variant="secondary" onClick={handleExport} disabled={loading || !report}>
          <Download size={16} /> Export CSV
        </Button>
      </div>

      <div className="flex flex-wrap items-end gap-3 rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
        <Input label="Start date" type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} className="w-44" />
        <Input label="End date" type="date" value={endDate} onChange={(e) => setEndDate(e.target.value)} className="w-44" />
      </div>

      {error && <ErrorState message={error} />}

      {loading ? (
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
          {[0, 1, 2].map((i) => (
            <Skeleton key={i} className="h-24 rounded-lg" />
          ))}
        </div>
      ) : (
        !error &&
        report && (
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            <div className="rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
              <p className="text-xs font-medium uppercase tracking-wide text-navy-400">Output VAT (on sales)</p>
              <p className="mt-1 text-2xl font-bold text-navy-800">{money(report.outputVat)}</p>
            </div>
            <div className="rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
              <p className="text-xs font-medium uppercase tracking-wide text-navy-400">Input VAT (on purchases)</p>
              <p className="mt-1 text-2xl font-bold text-navy-800">{money(report.inputVat)}</p>
            </div>
            <div className={`rounded-lg border p-4 shadow-sm ${isRefund ? 'border-green-200 bg-green-50' : 'border-orange-200 bg-orange-50'}`}>
              <p className="text-xs font-medium uppercase tracking-wide text-navy-400">
                {isRefund ? 'Net VAT refundable' : 'Net VAT payable to RRA'}
              </p>
              <p className={`mt-1 flex items-center gap-1 text-2xl font-bold ${isRefund ? 'text-green-700' : 'text-orange-700'}`}>
                {!isRefund && Number(report.netVatPayable) > 0 && <AlertTriangle size={18} />}
                {money(Math.abs(Number(report.netVatPayable)))}
              </p>
            </div>
          </div>
        )
      )}

      {!loading && !error && report && (
        <div className="space-y-3 rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
          <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between">
            <p className="flex items-center gap-2 text-sm text-navy-700">
              <Landmark size={16} className="text-navy-400" />
              {due > 0 ? (
                <>
                  Owed to RRA for everything up to {endDate}: <span className="font-semibold tabular-nums">{money(due)}</span>
                </>
              ) : due < 0 ? (
                <>
                  Input VAT credit carried forward at {endDate}: <span className="font-semibold tabular-nums">{money(Math.abs(due))}</span>
                </>
              ) : (
                <>Nothing owed to RRA up to {endDate}.</>
              )}
            </p>
            {report.settledOn ? (
              <p className="flex items-center gap-2 text-sm text-green-700">
                <CheckCircle2 size={16} /> Paid on {report.settledOn} ({money(report.settledAmount)})
                {report.settlementEntryId && (
                  <Link to={`/journal-entries?entry=${report.settlementEntryId}`} className="text-orange-600 hover:text-orange-700">
                    entry →
                  </Link>
                )}
              </p>
            ) : (
              canSettle &&
              !paying && (
                <Button onClick={() => setPaying(true)}>Record VAT payment</Button>
              )
            )}
          </div>
          {paying && (
            <div className="flex flex-wrap items-end gap-3 rounded-md bg-navy-50 p-3">
              <Input label="Paid on" type="date" min={endDate} max={today} value={pay.paymentDate} onChange={(e) => setPay({ ...pay, paymentDate: e.target.value })} className="w-44" />
              <div className="w-44">
                <Select label="Paid by" value={pay.method} onChange={(e) => setPay({ ...pay, method: e.target.value, accountId: '' })}>
                  <option value="BANK_TRANSFER">Bank transfer</option>
                  <option value="MOBILE_MONEY">Mobile money</option>
                  <option value="CASH">Cash</option>
                </Select>
              </div>
              <div className="w-56">
                <ReceivingAccountSelect accounts={accounts} method={pay.method} value={pay.accountId} onChange={(v) => setPay({ ...pay, accountId: v })} paying />
              </div>
              <Button variant="ghost" onClick={() => setPaying(false)} disabled={saving}>
                Cancel
              </Button>
              <Button onClick={recordPayment} loading={saving}>
                Record payment of {money(due)}
              </Button>
              <p className="w-full text-xs text-navy-500">
                VAT payable is cleared against input VAT; the difference leaves the account chosen. Pick the month as the start and end dates first.
              </p>
            </div>
          )}
        </div>
      )}

      {!loading && !error && report && Number(report.outputVat) === 0 && Number(report.inputVat) === 0 && (
        <p className="flex items-center gap-2 text-sm text-navy-400">
          <Percent size={14} /> No VAT activity posted for this period yet.
        </p>
      )}
    </div>
  )
}
