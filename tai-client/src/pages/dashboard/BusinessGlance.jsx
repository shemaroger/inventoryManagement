import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { CalendarDays, CalendarRange, CalendarClock, Calendar, TrendingUp, Scale, AlertTriangle, PackageCheck, ArrowRight } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import Skeleton from '../../components/ui/Skeleton'

const money = (n) => Number(n ?? 0).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const compact = (n) => Number(n ?? 0).toLocaleString(undefined, { notation: 'compact', maximumFractionDigits: 1 })
const qty = (n) => Number(n ?? 0).toLocaleString(undefined, { maximumFractionDigits: 2 })

function Panel({ title, icon: Icon, action, children }) {
  return (
    <div className="flex min-w-0 flex-col rounded-2xl border border-navy-100 bg-white p-5 shadow-sm">
      <div className="mb-3 flex items-center justify-between gap-2">
        <h3 className="flex items-center gap-2 text-[15px] font-semibold text-navy-800">
          <Icon size={17} className="text-orange-500" /> {title}
        </h3>
        {action}
      </div>
      {children}
    </div>
  )
}

function SalesTile({ icon: Icon, label, period }) {
  return (
    <div className="min-w-0 rounded-2xl border border-navy-100 bg-white p-4 shadow-sm">
      <p className="flex items-center gap-2 text-sm font-medium text-navy-500">
        <Icon size={15} className="text-orange-500" aria-hidden="true" /> {label}
      </p>
      {period ? (
        <>
          <p className="mt-2 truncate text-2xl font-bold tabular-nums text-navy-900" title={money(period.amount)}>
            {compact(period.amount)}
          </p>
          <p className="text-xs text-navy-400">
            {period.count} sale{period.count === 1 ? '' : 's'} · {money(period.amount)}
          </p>
        </>
      ) : (
        <Skeleton className="mt-2 h-10 w-full" />
      )}
    </div>
  )
}

// Revenue → gross profit → net profit, from the books (the same figures as the Profit & Loss).
function ProfitCard({ position }) {
  const [range, setRange] = useState('month')
  const p = position?.[range === 'month' ? 'thisMonth' : 'thisYear']
  const net = Number(p?.netProfit ?? 0)
  const rows = p
    ? [
        { label: 'Sales (before VAT, after returns)', value: p.revenue },
        { label: 'Cost of the goods sold', value: -Number(p.costOfGoods), muted: true },
        { label: 'Gross profit', value: p.grossProfit, strong: true },
        { label: 'Expenses', value: -Number(p.expenses), muted: true, to: '/expenses' },
      ]
    : []
  return (
    <Panel
      title="Profit"
      icon={TrendingUp}
      action={
        <div className="flex rounded-full border border-navy-100 p-0.5 text-xs" role="group" aria-label="Profit period">
          {[
            ['month', 'This month'],
            ['year', 'This year'],
          ].map(([key, label]) => (
            <button
              key={key}
              type="button"
              onClick={() => setRange(key)}
              aria-pressed={range === key}
              className={`rounded-full px-2.5 py-1 font-medium ${range === key ? 'bg-navy-800 text-white' : 'text-navy-500 hover:bg-navy-50'}`}
            >
              {label}
            </button>
          ))}
        </div>
      }
    >
      {!p ? (
        <Skeleton className="h-40 w-full rounded" />
      ) : (
        <>
          <dl className="space-y-1.5 text-sm">
            {rows.map((r) => (
              <div
                key={r.label}
                className={`flex justify-between gap-3 ${r.strong ? 'border-t border-navy-100 pt-1.5 font-semibold text-navy-800' : ''}`}
              >
                <dt className={r.muted ? 'text-navy-500' : 'text-navy-600'}>
                  {r.to ? (
                    <Link to={r.to} className="hover:text-orange-600">
                      {r.label}
                    </Link>
                  ) : (
                    r.label
                  )}
                </dt>
                <dd className="tabular-nums">{money(r.value)}</dd>
              </div>
            ))}
          </dl>
          <div className={`mt-3 flex items-baseline justify-between rounded-xl px-3 py-2.5 ${net < 0 ? 'bg-red-50' : 'bg-green-50'}`}>
            <span className={`text-sm font-medium ${net < 0 ? 'text-red-700' : 'text-green-800'}`}>{net < 0 ? 'Net loss' : 'Net profit'}</span>
            <span className={`text-xl font-bold tabular-nums ${net < 0 ? 'text-red-700' : 'text-green-800'}`}>{money(net)}</span>
          </div>
          <Link
            to="/reports/profit-loss"
            className="mt-2 inline-flex items-center gap-1 self-end text-xs font-medium text-navy-500 hover:text-orange-600"
          >
            Profit &amp; Loss report <ArrowRight size={12} />
          </Link>
        </>
      )}
    </Panel>
  )
}

function PositionCard({ position }) {
  const rows = position
    ? [
        { label: 'Stock value (at cost)', value: position.stockValue, to: '/stock' },
        position.customersOwe !== null && {
          label: 'Customers owe you',
          sub: `${position.customersOwing} customer${position.customersOwing === 1 ? '' : 's'} with a balance`,
          value: position.customersOwe,
          to: '/customers',
          tone: 'text-orange-700',
        },
        position.owedToSuppliers !== null && {
          label: 'You owe suppliers',
          sub: 'Unpaid purchase orders',
          value: position.owedToSuppliers,
          to: '/purchase-orders',
          tone: 'text-red-700',
        },
      ].filter(Boolean)
    : []
  return (
    <Panel title="Stock and balances" icon={Scale}>
      {!position ? (
        <Skeleton className="h-40 w-full rounded" />
      ) : (
        <ul className="divide-y divide-navy-50">
          {rows.map((r) => (
            <li key={r.label}>
              <Link to={r.to} className="-mx-2 flex items-center justify-between gap-3 rounded-lg px-2 py-2.5 hover:bg-navy-50/60">
                <span className="min-w-0">
                  <span className="block text-sm text-navy-600">{r.label}</span>
                  {r.sub && <span className="block text-xs text-navy-400">{r.sub}</span>}
                </span>
                <span className={`shrink-0 text-base font-semibold tabular-nums ${r.tone ?? 'text-navy-800'}`} title={money(r.value)}>
                  {money(r.value)}
                </span>
              </Link>
            </li>
          ))}
        </ul>
      )}
    </Panel>
  )
}

// Products at or below their reorder level — shown to everyone, it isn't financial.
export function LowStockCard() {
  const [items, setItems] = useState(null)
  const [error, setError] = useState(null)
  useEffect(() => {
    axiosClient
      .get('/dashboard/low-stock')
      .then((res) => setItems(res.data.data))
      .catch((err) => setError(err.response?.data?.message || 'Could not load low stock'))
  }, [])
  const shown = items?.slice(0, 6) ?? []
  return (
    <Panel
      title={items && items.length > 0 ? `Low stock (${items.length})` : 'Low stock'}
      icon={AlertTriangle}
      action={
        <Link to="/stock" className="rounded-full border border-navy-100 px-3 py-1 text-xs font-medium text-navy-600 hover:bg-navy-50">
          View stock
        </Link>
      }
    >
      {error && <p className="text-sm text-red-600">{error}</p>}
      {!items && !error && <Skeleton className="h-40 w-full rounded" />}
      {items && items.length === 0 && (
        <p className="flex items-center gap-2 rounded-xl bg-green-50 px-3 py-3 text-sm text-green-800">
          <PackageCheck size={16} /> Everything is above its reorder level.
        </p>
      )}
      {shown.length > 0 && (
        <ul className="divide-y divide-navy-50">
          {shown.map((i) => {
            const out = Number(i.quantity) <= 0
            return (
              <li key={`${i.productId}-${i.warehouseName}`} className="flex items-center justify-between gap-3 py-2 text-sm">
                <span className="min-w-0">
                  <span className="block truncate font-medium text-navy-800">{i.productName}</span>
                  <span className="block truncate text-xs text-navy-400">
                    {i.warehouseName} · reorder at {qty(i.reorderLevel)}
                  </span>
                </span>
                <span
                  className={`shrink-0 rounded-full px-2 py-0.5 text-xs font-semibold tabular-nums ${out ? 'bg-red-100 text-red-700' : 'bg-orange-100 text-orange-700'}`}
                >
                  {out ? 'Out of stock' : `${qty(i.quantity)}${i.unitName ? ` ${i.unitName}` : ''} left`}
                </span>
              </li>
            )
          })}
        </ul>
      )}
      {items && items.length > shown.length && (
        <Link to="/reorders" className="mt-2 text-xs font-medium text-orange-600 hover:text-orange-700">
          + {items.length - shown.length} more — see reorder suggestions
        </Link>
      )}
    </Panel>
  )
}

// Sales today / this week / this month / this year, profit and expenses, stock value, and who
// owes what. Sales are completed invoices including VAT; profit comes from the books.
export default function BusinessGlance({ showFinancials }) {
  const [position, setPosition] = useState(null)
  const [error, setError] = useState(null)
  useEffect(() => {
    axiosClient
      .get('/dashboard/position')
      .then((res) => setPosition(res.data.data))
      .catch((err) => setError(err.response?.data?.message || 'Could not load the business summary'))
  }, [])

  if (error) {
    return <div className="rounded-2xl border border-orange-300 bg-orange-50 px-5 py-4 text-sm text-orange-800">{error}</div>
  }
  return (
    <section className="space-y-4" aria-label="Business at a glance">
      <div className="grid grid-cols-2 gap-3 xl:grid-cols-4">
        <SalesTile icon={CalendarClock} label="Sales today" period={position?.salesToday} />
        <SalesTile icon={CalendarRange} label="This week" period={position?.salesThisWeek} />
        <SalesTile icon={CalendarDays} label="This month" period={position?.salesThisMonth} />
        <SalesTile icon={Calendar} label="This year" period={position?.salesThisYear} />
      </div>
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
        {showFinancials && <ProfitCard position={position} />}
        <PositionCard position={position} />
        <LowStockCard />
      </div>
    </section>
  )
}
