import { useEffect, useState } from 'react'
import { CalendarClock, Check, SkipForward } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useToast } from '../../components/ui/ToastProvider'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import { PAID_BY_LABEL, money, today } from './expenseFormat'

const WHEN = { OVERDUE: ['danger', 'Overdue'], TODAY: ['orange', 'Today'], UPCOMING: ['neutral', 'Upcoming'] }
const SHOW = 8

const addDays = (iso, n) => {
  const d = new Date(`${iso}T00:00:00`)
  d.setDate(d.getDate() + n)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}
const key = (d) => `${d.recurringExpenseId}|${d.dueDate}`

// Regular expenses that have fallen due: record each (the amount can be changed first), record
// them all at once, or skip one that wasn't paid. Hidden when nothing is due.
export default function DueExpensesPanel({ reloadKey, canRecord, onRecorded }) {
  const { showToast } = useToast()
  const [due, setDue] = useState([])
  const [ahead, setAhead] = useState(false)
  const [amounts, setAmounts] = useState({})
  const [busy, setBusy] = useState(null) // key being saved, or 'ALL'
  const [skipping, setSkipping] = useState(null)
  const [skipReason, setSkipReason] = useState('')
  const [showAll, setShowAll] = useState(false)

  function load() {
    axiosClient
      .get('/recurring-expenses/due', { params: { through: ahead ? addDays(today(), 7) : today() } })
      .then((res) => {
        setDue(res.data.data)
        setAmounts((prev) => {
          const next = {}
          res.data.data.forEach((d) => (next[key(d)] = prev[key(d)] ?? String(Number(d.suggestedAmount))))
          return next
        })
      })
      .catch(() => {})
  }

  useEffect(() => {
    load()
    // load reads `ahead`; reloadKey asks for a refresh after changes elsewhere.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [ahead, reloadKey])

  async function record(d) {
    const amount = Number(amounts[key(d)])
    if (!(amount > 0)) {
      showToast(`Enter the amount paid for ${d.name}`, { type: 'error' })
      return false
    }
    await axiosClient.post(`/recurring-expenses/${d.recurringExpenseId}/record`, { dueDate: d.dueDate, amount })
    return true
  }

  async function recordOne(d) {
    setBusy(key(d))
    try {
      if (await record(d)) {
        showToast(`${d.name} recorded`, { type: 'success' })
        load()
        onRecorded()
      }
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not record it', { type: 'error' })
    } finally {
      setBusy(null)
    }
  }

  // Only what's due by today — upcoming ones are paid when they come.
  const payable = due.filter((d) => d.when !== 'UPCOMING')

  async function recordAll() {
    setBusy('ALL')
    let done = 0
    for (const d of payable) {
      try {
        if (await record(d)) done += 1
      } catch (err) {
        showToast(`${d.name} (${d.dueDate}): ${err.response?.data?.message || 'not recorded'}`, { type: 'error' })
      }
    }
    setBusy(null)
    if (done) showToast(`${done} expense${done === 1 ? '' : 's'} recorded`, { type: 'success' })
    load()
    onRecorded()
  }

  async function confirmSkip(d) {
    setBusy(key(d))
    try {
      await axiosClient.post(`/recurring-expenses/${d.recurringExpenseId}/skip`, { dueDate: d.dueDate, reason: skipReason || null })
      showToast(`${d.name} on ${d.dueDate} skipped`, { type: 'success' })
      setSkipping(null)
      setSkipReason('')
      load()
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not skip it', { type: 'error' })
    } finally {
      setBusy(null)
    }
  }

  if (due.length === 0 && !ahead) return null

  const total = payable.reduce((sum, d) => sum + (Number(amounts[key(d)]) || 0), 0)
  const shown = showAll ? due : due.slice(0, SHOW)

  return (
    <div className="overflow-hidden rounded-lg border border-orange-200 bg-white shadow-sm">
      <div className="flex flex-col gap-2 border-b border-orange-100 bg-orange-50/60 px-4 py-3 sm:flex-row sm:items-center sm:justify-between">
        <p className="flex items-center gap-2 text-sm font-semibold text-navy-800">
          <CalendarClock size={16} className="text-orange-600" />
          {payable.length > 0 ? `${payable.length} regular expense${payable.length === 1 ? '' : 's'} due` : 'Nothing due today'}
          {payable.length > 0 && <span className="font-normal text-navy-500">· {money(total)}</span>}
        </p>
        <div className="flex flex-wrap items-center gap-3">
          <label className="flex items-center gap-2 text-xs text-navy-600">
            <input type="checkbox" checked={ahead} onChange={(e) => setAhead(e.target.checked)} />
            Also show the next 7 days
          </label>
          {canRecord && payable.length > 1 && (
            <Button onClick={recordAll} loading={busy === 'ALL'} disabled={busy !== null}>
              <Check size={16} /> Record all {payable.length} as paid
            </Button>
          )}
        </div>
      </div>

      <ul className="divide-y divide-navy-100">
        {shown.map((d) => {
          const k = key(d)
          const [variant, label] = WHEN[d.when]
          return (
            <li key={k} className="px-4 py-3">
              <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
                <div className="min-w-0 flex-1">
                  <p className="flex flex-wrap items-center gap-2 text-sm font-medium text-navy-800">
                    {d.name} <Badge variant={variant}>{label}</Badge>
                  </p>
                  <p className="text-xs text-navy-500">
                    {d.dueDate} · {d.categoryName} · {PAID_BY_LABEL[d.paidMethod]}
                    {d.paidAccountLabel && ` from ${d.paidAccountLabel}`}
                    {d.variableAmount && <span className="text-orange-700"> · amount varies — check it</span>}
                  </p>
                </div>
                {canRecord && (
                  <div className="flex items-center gap-2">
                    <input
                      type="number"
                      step="0.01"
                      min="0"
                      value={amounts[k] ?? ''}
                      onChange={(e) => setAmounts((a) => ({ ...a, [k]: e.target.value }))}
                      aria-label={`Amount for ${d.name} on ${d.dueDate}`}
                      className="w-32 rounded-md border border-navy-200 px-2 py-1.5 text-right text-sm tabular-nums focus:border-orange-500 focus:outline-none focus:ring-1 focus:ring-orange-500"
                    />
                    <Button onClick={() => recordOne(d)} loading={busy === k} disabled={busy !== null}>
                      Record
                    </Button>
                    <button
                      type="button"
                      onClick={() => {
                        setSkipping(skipping === k ? null : k)
                        setSkipReason('')
                      }}
                      disabled={busy !== null}
                      className="rounded p-2 text-navy-400 hover:bg-navy-50 hover:text-navy-700"
                      title="Skip — not paid this time"
                      aria-label={`Skip ${d.name} on ${d.dueDate}`}
                    >
                      <SkipForward size={16} />
                    </button>
                  </div>
                )}
              </div>
              {skipping === k && (
                <div className="mt-2 flex flex-col gap-2 rounded-md bg-navy-50 p-2 sm:flex-row sm:items-center">
                  <input
                    value={skipReason}
                    onChange={(e) => setSkipReason(e.target.value)}
                    placeholder="Why not paid? (optional) e.g. no workers that day"
                    className="flex-1 rounded-md border border-navy-200 px-2 py-1.5 text-sm"
                    autoFocus
                  />
                  <div className="flex gap-2">
                    <Button variant="ghost" onClick={() => setSkipping(null)}>
                      Cancel
                    </Button>
                    <Button variant="secondary" onClick={() => confirmSkip(d)} loading={busy === k}>
                      Skip this one
                    </Button>
                  </div>
                </div>
              )}
            </li>
          )
        })}
      </ul>
      {due.length > SHOW && (
        <button type="button" onClick={() => setShowAll(!showAll)} className="w-full border-t border-navy-100 py-2 text-sm font-medium text-orange-600 hover:bg-orange-50/50">
          {showAll ? 'Show fewer' : `Show all ${due.length}`}
        </button>
      )}
    </div>
  )
}
