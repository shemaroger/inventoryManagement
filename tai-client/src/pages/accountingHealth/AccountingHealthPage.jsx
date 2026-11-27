import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { AlertOctagon, AlertTriangle, CheckCircle2, Info, RefreshCw, ShieldCheck, XCircle } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import { useToast } from '../../components/ui/ToastProvider'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import Tabs from '../../components/ui/Tabs'
import { TablePagination } from '../../components/ui/Table'
import { EmptyState, ErrorState } from '../../components/ui/ListStates'

const SEVERITY = {
  CRITICAL: { label: 'Critical', badge: 'danger', icon: AlertOctagon, tone: 'border-red-200 bg-red-50/50', iconTone: 'text-red-600' },
  WARNING: { label: 'Warning', badge: 'orange', icon: AlertTriangle, tone: 'border-orange-200 bg-orange-50/40', iconTone: 'text-orange-600' },
  INFO: { label: 'Info', badge: 'navy', icon: Info, tone: 'border-navy-100 bg-white', iconTone: 'text-navy-500' },
}

const TABS = [
  { key: 'open', label: 'Open problems' },
  { key: 'checks', label: 'What is checked' },
  { key: 'history', label: 'History' },
]

const money = (n) => Number(n).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const when = (iso) => (iso ? new Date(iso).toLocaleString() : '—')

function ago(iso) {
  if (!iso) return 'never'
  const mins = Math.round((Date.now() - new Date(iso).getTime()) / 60000)
  if (mins < 1) return 'just now'
  if (mins < 60) return `${mins} min ago`
  const h = Math.round(mins / 60)
  return h < 24 ? `${h} h ago` : new Date(iso).toLocaleDateString()
}

function AlertCard({ alert, canDismiss, onChanged }) {
  const { showToast } = useToast()
  const [dismissing, setDismissing] = useState(false)
  const [reason, setReason] = useState('')
  const [saving, setSaving] = useState(false)
  const s = SEVERITY[alert.severity]
  const Icon = s.icon

  async function dismiss() {
    if (!reason.trim()) return
    setSaving(true)
    try {
      await axiosClient.post(`/accounting-health/alerts/${alert.id}/dismiss`, { reason })
      showToast('Alert dismissed', { type: 'success' })
      onChanged()
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not dismiss it', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  return (
    <li className={`rounded-lg border p-4 ${s.tone}`}>
      <div className="flex gap-3">
        <Icon size={20} className={`mt-0.5 shrink-0 ${s.iconTone}`} aria-hidden="true" />
        <div className="min-w-0 flex-1 space-y-1">
          <div className="flex flex-wrap items-center gap-2">
            <p className="font-semibold text-navy-800">{alert.title}</p>
            <Badge variant={s.badge}>{s.label}</Badge>
          </div>
          <p className="text-sm text-navy-700">{alert.details}</p>
          <p className="text-xs text-navy-500">
            {alert.checkName} · found {when(alert.firstDetectedAt)}
            {alert.timesDetected > 1 && ` · still there after ${alert.timesDetected} checks`}
            {alert.amount != null && ` · ${money(alert.amount)}`}
          </p>
          <div className="flex flex-wrap items-center gap-3 pt-1">
            {alert.link && (
              <Link to={alert.link} className="text-sm font-medium text-orange-600 hover:text-orange-700">
                Look into it →
              </Link>
            )}
            {canDismiss && alert.severity !== 'CRITICAL' && !dismissing && (
              <button type="button" onClick={() => setDismissing(true)} className="text-sm text-navy-500 hover:text-navy-800">
                Dismiss — it&apos;s fine
              </button>
            )}
          </div>
          {dismissing && (
            <div className="mt-2 flex flex-col gap-2 sm:flex-row">
              <input
                value={reason}
                onChange={(e) => setReason(e.target.value)}
                placeholder="Why is it fine? e.g. two trucks were filled that day"
                className="flex-1 rounded-md border border-navy-200 px-3 py-1.5 text-sm"
                autoFocus
              />
              <div className="flex gap-2">
                <Button variant="ghost" onClick={() => setDismissing(false)}>
                  Cancel
                </Button>
                <Button variant="secondary" onClick={dismiss} loading={saving} disabled={!reason.trim()}>
                  Dismiss
                </Button>
              </div>
            </div>
          )}
        </div>
      </div>
    </li>
  )
}

// The accounting watchdog: checks the books every hour and lists what doesn't add up.
export default function AccountingHealthPage() {
  const { can } = useAuth()
  const canDismiss = can('JOURNAL_POST')
  const { showToast } = useToast()
  const [tab, setTab] = useState('open')
  const [summary, setSummary] = useState(null)
  const [alerts, setAlerts] = useState([])
  const [history, setHistory] = useState({ content: [], totalPages: 0 })
  const [historyPage, setHistoryPage] = useState(0)
  const [error, setError] = useState(null)
  const [runningChecks, setRunningChecks] = useState(false)

  const load = useCallback(() => {
    Promise.all([axiosClient.get('/accounting-health/summary'), axiosClient.get('/accounting-health/alerts')])
      .then(([s, a]) => {
        setSummary(s.data.data)
        setAlerts(a.data.data)
        setError(null)
      })
      .catch((err) => setError(err.response?.data?.message || 'Could not load accounting health'))
  }, [])

  useEffect(() => {
    load()
  }, [load])

  useEffect(() => {
    if (tab !== 'history') return
    axiosClient
      .get('/accounting-health/alerts/history', { params: { page: historyPage, size: 20 } })
      .then((res) => setHistory(res.data.data))
      .catch(() => {})
  }, [tab, historyPage, summary])

  async function runNow() {
    setRunningChecks(true)
    try {
      await axiosClient.post('/accounting-health/run')
      showToast('Checks finished', { type: 'success' })
      load()
    } catch (err) {
      showToast(err.response?.data?.message || 'Checks could not run', { type: 'error' })
    } finally {
      setRunningChecks(false)
    }
  }

  async function reopen(id) {
    try {
      await axiosClient.post(`/accounting-health/alerts/${id}/reopen`)
      load()
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not reopen it', { type: 'error' })
    }
  }

  const healthy = summary && summary.critical === 0 && summary.warning === 0

  return (
    <div className="space-y-6">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <h2 className="text-2xl font-bold text-navy-800">Accounting Health</h2>
          <p className="text-navy-400">The books are checked every hour. Anything that doesn&apos;t add up is listed here and sent as a notification.</p>
        </div>
        <Button onClick={runNow} loading={runningChecks} className="shrink-0">
          <RefreshCw size={16} /> Run checks now
        </Button>
      </div>

      {error && <ErrorState message={error} />}

      {summary && (
        <div
          className={`flex flex-col gap-2 rounded-lg border p-4 sm:flex-row sm:items-center sm:justify-between ${
            healthy ? 'border-green-200 bg-green-50' : summary.critical > 0 ? 'border-red-200 bg-red-50' : 'border-orange-200 bg-orange-50'
          }`}
        >
          <p className="flex items-center gap-2 font-semibold text-navy-800">
            {healthy ? <ShieldCheck size={20} className="text-green-600" /> : <AlertTriangle size={20} className={summary.critical ? 'text-red-600' : 'text-orange-600'} />}
            {healthy
              ? 'The books add up'
              : [summary.critical && `${summary.critical} critical`, summary.warning && `${summary.warning} warning${summary.warning === 1 ? '' : 's'}`]
                  .filter(Boolean)
                  .join(' · ')}
            {summary.info > 0 && <span className="font-normal text-navy-500">· {summary.info} to look at</span>}
          </p>
          <p className="text-sm text-navy-500">
            Last checked {ago(summary.lastRunAt)}
            {summary.dismissed > 0 && ` · ${summary.dismissed} dismissed`}
          </p>
        </div>
      )}

      <Tabs tabs={TABS} value={tab} onChange={setTab} />

      {tab === 'open' &&
        (alerts.length === 0 ? (
          <EmptyState icon={CheckCircle2} title="No open problems" description={summary?.lastRunAt ? 'Every check passed on the last run.' : 'Run the checks to see the state of the books.'} />
        ) : (
          <ul className="space-y-3">
            {alerts.map((a) => (
              <AlertCard key={a.id} alert={a} canDismiss={canDismiss} onChanged={load} />
            ))}
          </ul>
        ))}

      {tab === 'checks' && summary && (
        <ul className="grid grid-cols-1 gap-3 md:grid-cols-2">
          {summary.checks.map((c) => {
            const ok = c.status === 'OK'
            const Icon = c.status === 'ERROR' ? XCircle : ok ? CheckCircle2 : c.status === 'NOT_RUN' ? Info : AlertTriangle
            return (
              <li key={c.code} className="flex gap-3 rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
                <Icon size={18} className={`mt-0.5 shrink-0 ${ok ? 'text-green-600' : c.status === 'NOT_RUN' ? 'text-navy-400' : c.status === 'ERROR' ? 'text-red-600' : 'text-orange-600'}`} />
                <div>
                  <p className="font-medium text-navy-800">{c.name}</p>
                  <p className="text-sm text-navy-500">{c.description}</p>
                  <p className="mt-1 text-xs text-navy-400">
                    {ok ? 'Passed' : c.status === 'NOT_RUN' ? 'Not run yet' : c.status === 'ERROR' ? `Couldn't run: ${c.error}` : `${c.openAlerts || 'Has'} open problem${c.openAlerts === 1 ? '' : 's'}`}
                  </p>
                </div>
              </li>
            )
          })}
        </ul>
      )}

      {tab === 'history' && (
        <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
          {history.content.length === 0 ? (
            <EmptyState icon={ShieldCheck} title="Nothing yet" description="Problems that were fixed or dismissed appear here." />
          ) : (
            <ul className="divide-y divide-navy-100">
              {history.content.map((a) => (
                <li key={a.id} className="flex flex-col gap-2 px-4 py-3 sm:flex-row sm:items-start sm:justify-between">
                  <div className="min-w-0">
                    <p className="text-sm font-medium text-navy-800">{a.title}</p>
                    <p className="text-xs text-navy-500">
                      {a.status === 'RESOLVED'
                        ? `Fixed — no longer found since ${when(a.resolvedAt)}`
                        : `Dismissed by ${a.dismissedByName || 'someone'} on ${when(a.dismissedAt)}: “${a.dismissReason}”`}
                    </p>
                  </div>
                  <div className="flex shrink-0 items-center gap-2">
                    <Badge variant={a.status === 'RESOLVED' ? 'success' : 'neutral'}>{a.status === 'RESOLVED' ? 'Fixed' : 'Dismissed'}</Badge>
                    {a.status === 'DISMISSED' && canDismiss && (
                      <button type="button" onClick={() => reopen(a.id)} className="text-xs font-medium text-orange-600 hover:text-orange-700">
                        Reopen
                      </button>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          )}
          {history.totalPages > 1 && <TablePagination page={historyPage} totalPages={history.totalPages} onPageChange={setHistoryPage} />}
        </div>
      )}
    </div>
  )
}
