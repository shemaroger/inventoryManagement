import { useState } from 'react'
import { Link } from 'react-router-dom'
import { BarChart3, Boxes, ChevronRight, History, FileBarChart, Landmark, ShoppingCart, Wallet } from 'lucide-react'
import { useAuth } from '../../context/AuthContext'
import TableSearchInput from '../../components/ui/TableSearchInput'
import Skeleton from '../../components/ui/Skeleton'
import { ErrorState } from '../../components/ui/ListStates'
import { reportPath } from './reportMenu'
import { useReportCatalog } from './useReportCatalog'
import { recentReports } from './recentReports'

const GROUP_ICON = { 'Sales reports': ShoppingCart, 'Stock & purchase reports': Boxes, 'Money reports': Wallet, Performance: BarChart3 }

// The reports that have their own pages, shown here too so everything is in one list.
const STATEMENTS = [
  {
    to: '/reports/business',
    title: 'Business report',
    description: 'Everything at a glance for a period, ready to send to the owner.',
    perm: 'FINANCIAL_REPORT_VIEW',
  },
  {
    to: '/reports/daily-records',
    title: 'Daily records',
    description: 'Each day’s sales and purchases, cash and credit.',
    perm: 'FINANCIAL_REPORT_VIEW',
  },
  { to: '/reports/profit-loss', title: 'Profit & Loss', description: 'Revenue, costs and profit from the books.', perm: 'FINANCIAL_REPORT_VIEW' },
  { to: '/reports/balance-sheet', title: 'Balance sheet', description: 'What the business owns and owes on a date.', perm: 'FINANCIAL_REPORT_VIEW' },
  { to: '/reports/cash-flow', title: 'Cash flow', description: 'Money in and out of cash and bank, from the books.', perm: 'FINANCIAL_REPORT_VIEW' },
  { to: '/reports/vat', title: 'VAT report', description: 'VAT collected and paid, what is owed to RRA.', perm: 'FINANCIAL_REPORT_VIEW' },
  {
    to: '/expenses/report',
    title: 'Expense report',
    description: 'Spending by category, payment method and who recorded it.',
    perm: ['EXPENSE_VIEW', 'EXPENSE_RECORD'],
  },
]

// Every report in one place, by group, with a search box.
export default function ReportsIndexPage() {
  const { can, user } = useAuth()
  const { catalog, error } = useReportCatalog()
  const [q, setQ] = useState('')
  const words = q.toLowerCase().split(/\s+/).filter(Boolean)
  const hit = (r) => words.every((w) => `${r.title} ${r.description} ${r.group ?? ''}`.toLowerCase().includes(w))

  const recent = recentReports(user?.userId)
    .map((k) => catalog?.find((d) => d.key === k))
    .filter(Boolean)
  const groups = []
  for (const r of (catalog ?? []).filter(hit)) {
    let g = groups.find((x) => x.name === r.group)
    if (!g) groups.push((g = { name: r.group, items: [] }))
    g.items.push({ to: reportPath(r.key), title: r.title, description: r.description })
  }
  const statements = STATEMENTS.filter((s) => can(s.perm)).filter(hit)
  if (statements.length) groups.push({ name: 'Financial statements', items: statements })

  return (
    <div className="space-y-6">
      <div className="flex flex-col gap-3 sm:flex-row sm:items-end sm:justify-between">
        <div>
          <h2 className="text-2xl font-bold text-navy-800">Reports</h2>
          <p className="text-navy-400">
            Every report, filtered by period, branch, customer, product or salesperson — to print, or save as PDF or Excel.
          </p>
        </div>
        <TableSearchInput value={q} onChange={setQ} placeholder="Find a report…" className="w-full sm:w-72" />
      </div>
      {catalog && !q && recent.length > 0 && (
        <div className="flex flex-wrap items-center gap-2">
          <span className="inline-flex items-center gap-1.5 text-sm font-medium text-navy-500">
            <History size={15} /> Recently opened:
          </span>
          {recent.map((r) => (
            <Link
              key={r.key}
              to={reportPath(r.key)}
              className="rounded-full border border-navy-200 bg-white px-3 py-1 text-sm text-navy-700 shadow-sm hover:border-orange-300 hover:text-orange-700"
            >
              {r.title}
            </Link>
          ))}
        </div>
      )}
      {error && <ErrorState message={error} />}
      {!catalog && !error && <Skeleton className="h-64 w-full rounded-lg" />}
      {catalog && groups.length === 0 && <p className="text-sm text-navy-500">No report matches “{q}”.</p>}
      <div className="grid grid-cols-1 gap-5 lg:grid-cols-2">
        {groups.map((g) => {
          const Icon = GROUP_ICON[g.name] || (g.name === 'Financial statements' ? Landmark : FileBarChart)
          return (
            <section key={g.name} className="rounded-lg border border-navy-100 bg-white shadow-sm">
              <h3 className="flex items-center gap-2 border-b border-navy-100 px-4 py-3 text-sm font-semibold text-navy-800">
                <Icon size={16} className="text-orange-500" /> {g.name}
              </h3>
              <ul className="divide-y divide-navy-50">
                {g.items.map((r) => (
                  <li key={r.to}>
                    <Link to={r.to} className="flex items-center gap-3 px-4 py-2.5 hover:bg-navy-50/60">
                      <span className="min-w-0 flex-1">
                        <span className="block text-sm font-medium text-navy-800">{r.title}</span>
                        <span className="block truncate text-xs text-navy-400">{r.description}</span>
                      </span>
                      <ChevronRight size={16} className="shrink-0 text-navy-300" />
                    </Link>
                  </li>
                ))}
              </ul>
            </section>
          )
        })}
      </div>
    </div>
  )
}
