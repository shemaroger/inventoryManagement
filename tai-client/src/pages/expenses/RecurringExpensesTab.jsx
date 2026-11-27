import { useEffect, useState } from 'react'
import { CalendarClock, Pencil, Plus } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import Badge from '../../components/ui/Badge'
import Button from '../../components/ui/Button'
import { SkeletonRows } from '../../components/ui/Skeleton'
import { EmptyState, ErrorState } from '../../components/ui/ListStates'
import RecurringExpenseModal from './RecurringExpenseModal'
import { PAID_BY_LABEL, money, today } from './expenseFormat'

// The expenses that repeat, set up once. What falls due shows on the Expenses tab.
export default function RecurringExpensesTab({ categories, canManage, onChanged }) {
  const [items, setItems] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [editing, setEditing] = useState(null) // null closed, {} new, item edit

  function load() {
    setLoading(true)
    axiosClient
      .get('/recurring-expenses')
      .then((res) => setItems(res.data.data))
      .catch((err) => setError(err.response?.data?.message || 'Could not load regular expenses'))
      .finally(() => setLoading(false))
  }

  useEffect(() => {
    load()
  }, [])

  const now = today()

  return (
    <div className="space-y-4">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <p className="text-sm text-navy-500">
          Rent, salaries, casual wages, subscriptions… Set each one up once — when it falls due it appears on the Expenses tab to record or skip.
        </p>
        {canManage && (
          <Button onClick={() => setEditing({})} className="shrink-0">
            <Plus size={16} /> New regular expense
          </Button>
        )}
      </div>

      {error && <ErrorState message={error} />}

      <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="bg-navy-50 text-navy-500">
              <tr>
                <th className="px-4 py-3 font-medium">Name</th>
                <th className="px-4 py-3 font-medium">When</th>
                <th className="px-4 py-3 text-right font-medium">Amount</th>
                <th className="px-4 py-3 font-medium">Paid by</th>
                <th className="px-4 py-3 font-medium">Next due</th>
                {canManage && <th className="w-12 px-4 py-3" />}
              </tr>
            </thead>
            {loading ? (
              <SkeletonRows rows={4} columns={canManage ? 6 : 5} />
            ) : (
              <tbody className="divide-y divide-navy-100">
                {items.map((r) => (
                  <tr key={r.id} className={r.active ? '' : 'opacity-60'}>
                    <td className="px-4 py-3">
                      <p className="font-medium text-navy-800">{r.name}</p>
                      <p className="text-xs text-navy-400">
                        {r.categoryName}
                        {r.payee && ` · ${r.payee}`}
                      </p>
                    </td>
                    <td className="px-4 py-3 text-navy-600">
                      {r.schedule}
                      {r.endDate && <span className="block text-xs text-navy-400">until {r.endDate}</span>}
                    </td>
                    <td className="whitespace-nowrap px-4 py-3 text-right">
                      <span className="font-medium tabular-nums text-navy-800">{money(r.variableAmount && r.lastAmount ? r.lastAmount : r.amount)}</span>
                      <span className="block text-xs text-navy-400">{r.variableAmount ? (r.lastAmount ? 'varies · last paid' : 'varies · usual') : 'fixed'}</span>
                    </td>
                    <td className="px-4 py-3 text-navy-600">
                      {PAID_BY_LABEL[r.paidMethod]}
                      {r.paidAccountLabel && <span className="block text-xs text-navy-400">{r.paidAccountLabel}</span>}
                    </td>
                    <td className="whitespace-nowrap px-4 py-3">
                      {!r.active ? (
                        <Badge>Paused</Badge>
                      ) : r.nextDueDate ? (
                        <>
                          <span className="text-navy-700">{r.nextDueDate}</span>
                          {r.nextDueDate < now && <Badge variant="danger" className="ml-2">Overdue</Badge>}
                          {r.nextDueDate === now && <Badge variant="orange" className="ml-2">Today</Badge>}
                        </>
                      ) : (
                        <span className="text-navy-400">Finished</span>
                      )}
                    </td>
                    {canManage && (
                      <td className="px-4 py-3">
                        <button
                          type="button"
                          onClick={() => setEditing(r)}
                          className="rounded p-1.5 text-navy-400 hover:bg-navy-50 hover:text-navy-700"
                          aria-label={`Edit ${r.name}`}
                        >
                          <Pencil size={16} />
                        </button>
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            )}
          </table>
        </div>
        {!loading && !error && items.length === 0 && (
          <EmptyState icon={CalendarClock} title="No regular expenses yet" description="Add rent, salaries or daily wages once, and stop re-typing them." />
        )}
      </div>

      <RecurringExpenseModal
        open={editing !== null}
        existing={editing?.id ? editing : null}
        categories={categories}
        onClose={() => setEditing(null)}
        onSaved={() => {
          load()
          onChanged()
        }}
      />
    </div>
  )
}
