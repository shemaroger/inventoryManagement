import { useEffect, useMemo, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { motion } from 'framer-motion'
import AnimatedNumber from '../../components/ui/AnimatedNumber'
import {
  Package,
  AlertTriangle,
  Sparkles,
  PackageSearch,
  DollarSign,
  Boxes,
  TrendingUp,
  ShoppingCart,
  Truck,
  History,
  ArrowUpRight,
  ArrowDownRight,
  RotateCcw,
  Users,
  Receipt,
  PieChart as PieChartIcon,
  Trophy,
  Lightbulb,
  CalendarDays,
  Star,
  Crown,
  Plus,
  FileBarChart,
  CheckCircle2,
  Clock,
  FileText,
  XCircle,
  Undo2,
  Flame,
  UserCheck,
} from 'lucide-react'
import { AreaChart, Area, XAxis, YAxis, CartesianGrid, Tooltip, ResponsiveContainer, PieChart, Pie, Cell } from 'recharts'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import Badge from '../../components/ui/Badge'
import { EmptyState } from '../../components/ui/ListStates'
import Skeleton from '../../components/ui/Skeleton'
import BusinessGlance, { LowStockCard } from './BusinessGlance'

// ---------- palette (brand navy + orange) ----------
// Single-series charts use the brand directly: orange for money, navy for counts.
// Category slots were checked with the dataviz validator (lightness, chroma, colour-blind
// separation): slot 1 is a stronger step of the brand navy, slot 2 the brand orange. Slots 3-5
// sit below 3:1 on white, so the donut always ships with a labelled legend. "Other" is neutral.
const ORANGE = '#e2690a'
const NAVY = '#2a64ad'
const CATEGORY_COLORS = ['#2a64ad', '#e2690a', '#1baf7a', '#eda100', '#e87ba4', '#4a3aa7']
const OTHER_COLOR = '#a9bdd3'
const GRID = '#eef2f7'
const AXIS_TEXT = '#7e9bbd'

// Sale statuses are states, not categories — each always appears with its icon and label.
const STATUS = [
  { key: 'completed', label: 'Completed', color: '#16a34a', icon: CheckCircle2 },
  { key: 'pending', label: 'Confirmed', color: '#eda100', icon: Clock },
  { key: 'quotations', label: 'Quotations', color: '#2a64ad', icon: FileText },
  { key: 'cancelled', label: 'Cancelled', color: '#a9bdd3', icon: XCircle },
  { key: 'reversed', label: 'Reversed', color: '#dc2626', icon: Undo2 },
]

const PERIODS = [
  { days: 7, label: 'Last 7 days' },
  { days: 30, label: 'Last 30 days' },
  { days: 90, label: 'Last 90 days' },
  { days: 365, label: 'Last 12 months' },
]

// Charts skip their entry animation for people who ask the OS for reduced motion.
const prefersReducedMotion = typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
const animate = !prefersReducedMotion

// ---------- formatting ----------
const fmt = (n) => Number(n ?? 0).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const whole = (n) => Number(n ?? 0).toLocaleString(undefined, { maximumFractionDigits: 0 })
const compact = (n) => Number(n ?? 0).toLocaleString(undefined, { notation: 'compact', maximumFractionDigits: 1 })
const shortDate = (d) => new Date(d).toLocaleDateString(undefined, { day: 'numeric', month: 'short' })
const longDate = (d) => new Date(d).toLocaleDateString(undefined, { day: 'numeric', month: 'long', year: 'numeric' })

function greeting() {
  const h = new Date().getHours()
  if (h < 12) return 'Good morning'
  if (h < 18) return 'Good afternoon'
  return 'Good evening'
}

function timeAgo(isoString) {
  const seconds = Math.floor((Date.now() - new Date(isoString).getTime()) / 1000)
  if (seconds < 60) return 'just now'
  const minutes = Math.floor(seconds / 60)
  if (minutes < 60) return `${minutes}m ago`
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return `${hours}h ago`
  return `${Math.floor(hours / 24)}d ago`
}

// Colour follows the category, not its rank: each name hashes to a slot, collisions resolved
// alphabetically, so changing the period doesn't repaint a category that's still on screen.
function categoryColors(slices) {
  const named = slices.filter((s) => s.name !== 'Other').map((s) => s.name).sort()
  const hash = (str) => [...str].reduce((h, c) => (h * 31 + c.charCodeAt(0)) >>> 0, 7)
  const used = new Set()
  const map = { Other: OTHER_COLOR }
  for (const name of named) {
    let slot = hash(name) % CATEGORY_COLORS.length
    for (let i = 0; i < CATEGORY_COLORS.length && used.has(slot); i++) slot = (slot + 1) % CATEGORY_COLORS.length
    used.add(slot)
    map[name] = CATEGORY_COLORS[slot]
  }
  return map
}

// Long periods are charted by week: a 90-day or 12-month line of mostly-empty days is a comb of
// spikes, not a trend. Each bucket is labelled by the date its week starts.
const WEEKLY_AFTER_DAYS = 45
function toChartSeries(daily) {
  if (!daily || daily.length <= WEEKLY_AFTER_DAYS) return { points: daily, weekly: false }
  const points = []
  for (let i = 0; i < daily.length; i += 7) {
    const week = daily.slice(i, i + 7)
    points.push({
      date: week[0].date,
      sales: week.reduce((sum, d) => sum + Number(d.sales), 0),
      orders: week.reduce((sum, d) => sum + d.orders, 0),
      customers: week.reduce((sum, d) => sum + d.customers, 0),
    })
  }
  return { points, weekly: true }
}

const tooltipStyle = { fontSize: 12, borderRadius: 8, borderColor: '#d4dee9', boxShadow: '0 4px 12px rgba(11,28,48,0.08)' }
const cardVariants = {
  hidden: { opacity: 0, y: 12 },
  visible: { opacity: 1, y: 0, transition: { type: 'spring', stiffness: 320, damping: 26 } },
}

// ---------- building blocks ----------
function Card({ title, icon: Icon, action, children, className = '' }) {
  return (
    // min-w-0: grid items otherwise grow to their content's width, and a wide table would
    // push every card past the screen edge on phones instead of scrolling inside its card.
    <div className={`flex min-w-0 flex-col rounded-2xl border border-navy-100 bg-white p-5 shadow-sm ${className}`}>
      {title && (
        <div className="mb-4 flex items-center justify-between gap-2">
          <h3 className="flex items-center gap-2 text-[15px] font-semibold text-navy-800">
            {Icon && <Icon size={17} className="text-orange-500" />} {title}
          </h3>
          {action}
        </div>
      )}
      {children}
    </div>
  )
}

function Delta({ change, suffix }) {
  if (change === null || change === undefined) return <p className="text-xs text-navy-400">No earlier period to compare</p>
  const value = Number(change)
  const up = value >= 0
  const Arrow = up ? ArrowUpRight : ArrowDownRight
  return (
    <p className="flex flex-wrap items-center gap-x-1 text-xs">
      <span className={`inline-flex items-center gap-0.5 font-semibold ${up ? 'text-green-700' : 'text-red-600'}`}>
        <Arrow size={13} aria-hidden="true" />
        {Math.abs(value).toFixed(1)}%
      </span>
      <span className="text-navy-400">{suffix}</span>
    </p>
  )
}

function Sparkline({ data, dataKey, color, id }) {
  return (
    <div className="h-12 w-24 shrink-0" aria-hidden="true">
      <ResponsiveContainer width="100%" height="100%">
        <AreaChart data={data} margin={{ top: 4, right: 0, left: 0, bottom: 0 }}>
          <defs>
            <linearGradient id={id} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor={color} stopOpacity={0.25} />
              <stop offset="100%" stopColor={color} stopOpacity={0} />
            </linearGradient>
          </defs>
          <Area isAnimationActive={animate} type="monotone" dataKey={dataKey} stroke={color} strokeWidth={2} fill={`url(#${id})`} dot={false} />
        </AreaChart>
      </ResponsiveContainer>
    </div>
  )
}

function KpiCard({ icon: Icon, tone, label, value, title, change, suffix, spark, sparkKey }) {
  const tones = { orange: 'bg-orange-50 text-orange-600', navy: 'bg-navy-50 text-navy-600' }
  const color = tone === 'orange' ? ORANGE : NAVY
  return (
    <motion.div variants={cardVariants} className="min-w-0 rounded-2xl border border-navy-100 bg-white p-5 shadow-sm">
      <div className="flex items-center gap-2.5">
        <span className={`flex h-9 w-9 items-center justify-center rounded-lg ${tones[tone]}`}>
          <Icon size={18} />
        </span>
        <p className="text-sm font-medium text-navy-500">{label}</p>
      </div>
      <div className="mt-3 flex items-end justify-between gap-3">
        <p className="min-w-0 truncate text-[26px] font-bold leading-tight text-navy-900" title={title}>
          {value}
        </p>
        {spark && <Sparkline data={spark} dataKey={sparkKey} color={color} id={`spark-${sparkKey}`} />}
      </div>
      <div className="mt-2">
        <Delta change={change} suffix={suffix} />
      </div>
    </motion.div>
  )
}

// Product photos need the auth header, so they're fetched as blobs rather than plain <img src>.
function ProductThumb({ productId, name, hasImage }) {
  const [src, setSrc] = useState(null)
  useEffect(() => {
    if (!hasImage) return
    let url
    axiosClient
      .get(`/products/${productId}/image`, { responseType: 'blob' })
      .then((res) => {
        url = URL.createObjectURL(res.data)
        setSrc(url)
      })
      .catch(() => {})
    return () => url && URL.revokeObjectURL(url)
  }, [productId, hasImage])
  const initials = name.split(/\s+/).slice(0, 2).map((w) => w[0]).join('').toUpperCase()
  return src ? (
    <img src={src} alt="" className="h-10 w-10 shrink-0 rounded-lg object-cover ring-1 ring-navy-100" />
  ) : (
    <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-lg bg-navy-50 text-xs font-semibold text-navy-500" aria-hidden="true">
      {initials}
    </span>
  )
}

// ---------- financial sections ----------
function TrendCard({ overview, periodLabel }) {
  const [metric, setMetric] = useState('sales')
  const daily = overview?.daily
  const { points: series, weekly } = useMemo(() => toChartSeries(daily), [daily])
  const empty = daily && daily.every((d) => Number(d.sales) === 0)
  const isSales = metric === 'sales'
  const color = isSales ? ORANGE : NAVY

  const highlights = useMemo(() => {
    if (!daily || daily.length === 0) return null
    const today = daily[daily.length - 1]
    const bestSales = daily.reduce((a, b) => (Number(b.sales) > Number(a.sales) ? b : a))
    const bestOrders = daily.reduce((a, b) => (b.orders > a.orders ? b : a))
    return { today, bestSales, bestOrders }
  }, [daily])

  return (
    <Card
      title={`Revenue & orders trend${weekly ? ' (weekly)' : ''}`}
      icon={TrendingUp}
      className="lg:col-span-2"
      action={
        <div className="flex rounded-full bg-navy-50 p-0.5 text-xs font-medium" role="tablist" aria-label="Metric">
          {[
            ['sales', 'Revenue'],
            ['orders', 'Orders'],
          ].map(([key, label]) => (
            <button
              key={key}
              type="button"
              role="tab"
              aria-selected={metric === key}
              onClick={() => setMetric(key)}
              className={`rounded-full px-3 py-1 transition-colors duration-150 ${metric === key ? 'bg-white text-navy-800 shadow-sm' : 'text-navy-500 hover:text-navy-700'}`}
            >
              {label}
            </button>
          ))}
        </div>
      }
    >
      {!daily && <Skeleton className="h-64 w-full rounded" />}
      {empty && <EmptyState icon={TrendingUp} title={`No completed sales in the ${periodLabel}`} description="Pick a longer period at the top to see your trend." />}
      {daily && !empty && (
        <>
          {/* Grows to fill the card so it lines up with the (taller) category card beside it. */}
          <div className="min-h-[240px] flex-1">
          <ResponsiveContainer width="100%" height="100%">
            <AreaChart data={series} margin={{ top: 8, right: 8, left: 0, bottom: 0 }}>
              <defs>
                <linearGradient id="trendFill" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" stopColor={color} stopOpacity={0.25} />
                  <stop offset="100%" stopColor={color} stopOpacity={0.02} />
                </linearGradient>
              </defs>
              <CartesianGrid stroke={GRID} vertical={false} />
              <XAxis dataKey="date" tick={{ fontSize: 11, fill: AXIS_TEXT }} tickLine={false} axisLine={{ stroke: GRID }} tickFormatter={shortDate} minTickGap={28} />
              <YAxis
                tick={{ fontSize: 11, fill: AXIS_TEXT }}
                tickLine={false}
                axisLine={false}
                width={44}
                allowDecimals={!isSales ? false : undefined}
                tickFormatter={isSales ? compact : whole}
              />
              <Tooltip
                formatter={(v) => [isSales ? fmt(v) : whole(v), isSales ? 'Revenue' : 'Orders']}
                labelFormatter={(d) =>
                  weekly
                    ? `Week of ${new Date(d).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })}`
                    : new Date(d).toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' })
                }
                contentStyle={tooltipStyle}
                cursor={{ stroke: '#a9bdd3', strokeWidth: 1 }}
              />
              <Area
                key={metric}
                isAnimationActive={animate}
                type="monotone"
                dataKey={metric}
                stroke={color}
                strokeWidth={2}
                fill="url(#trendFill)"
                activeDot={{ r: 5, stroke: '#fff', strokeWidth: 2 }}
              />
            </AreaChart>
          </ResponsiveContainer>
          </div>
          {highlights && (
            <div className="mt-4 grid grid-cols-2 gap-3 rounded-xl bg-orange-50/60 p-3 sm:grid-cols-4">
              <Highlight icon={DollarSign} label="Today's revenue" value={compact(highlights.today.sales)} title={fmt(highlights.today.sales)} />
              <Highlight icon={ShoppingCart} label="Today's orders" value={whole(highlights.today.orders)} />
              <Highlight icon={Flame} label="Best revenue day" value={compact(highlights.bestSales.sales)} sub={shortDate(highlights.bestSales.date)} />
              <Highlight icon={Star} label="Busiest day" value={`${highlights.bestOrders.orders} orders`} sub={shortDate(highlights.bestOrders.date)} />
            </div>
          )}
        </>
      )}
    </Card>
  )
}

function Highlight({ icon: Icon, label, value, sub, title }) {
  return (
    <div className="flex items-center gap-2.5">
      <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-white text-orange-600 shadow-sm">
        <Icon size={15} />
      </span>
      <div className="min-w-0">
        <p className="truncate text-[11px] text-navy-500">{label}</p>
        <p className="truncate text-sm font-semibold text-navy-800" title={title}>
          {value}
          {sub && <span className="ml-1 text-xs font-normal text-navy-400">· {sub}</span>}
        </p>
      </div>
    </div>
  )
}

function CategoryCard({ slices }) {
  const colors = useMemo(() => categoryColors(slices || []), [slices])
  const total = (slices || []).reduce((sum, s) => sum + Number(s.revenue), 0)
  const top = (slices || []).find((s) => s.name !== 'Other')

  return (
    <Card title="Sales by category" icon={PieChartIcon}>
      {!slices && <Skeleton className="h-72 w-full rounded" />}
      {slices && slices.length === 0 && <EmptyState icon={PieChartIcon} title="No sales in this period" description="The category split appears once sales are completed." />}
      {slices && slices.length > 0 && (
        <div className="flex flex-1 flex-col">
          <div className="relative mx-auto h-44 w-44">
            <ResponsiveContainer width="100%" height="100%">
              <PieChart>
                <Pie isAnimationActive={animate} data={slices} dataKey="revenue" nameKey="name" innerRadius="64%" outerRadius="100%" paddingAngle={1} stroke="#fff" strokeWidth={2}>
                  {slices.map((s) => (
                    <Cell key={s.name} fill={colors[s.name]} />
                  ))}
                </Pie>
                <Tooltip formatter={(value, name) => [fmt(value), name]} contentStyle={tooltipStyle} />
              </PieChart>
            </ResponsiveContainer>
            <div className="pointer-events-none absolute inset-0 flex flex-col items-center justify-center">
              <span className="text-xl font-bold text-navy-900">{compact(total)}</span>
              <span className="text-[11px] uppercase tracking-wide text-navy-400">Net sales</span>
            </div>
          </div>
          <ul className="mt-4 space-y-2 text-sm">
            {slices.map((s) => (
              <li key={s.name} className="flex items-center justify-between gap-3">
                <span className="flex min-w-0 items-center gap-2">
                  <span className="h-2.5 w-2.5 shrink-0 rounded-full" style={{ backgroundColor: colors[s.name] }} aria-hidden="true" />
                  <span className="min-w-0">
                    <span className="block truncate text-navy-700">{s.name}</span>
                    <span className="block text-[11px] text-navy-400">{compact(s.revenue)}</span>
                  </span>
                </span>
                <span className="shrink-0 tabular-nums font-semibold text-navy-800">{Number(s.sharePercent).toFixed(0)}%</span>
              </li>
            ))}
          </ul>
          {top && (
            <div className="mt-4 flex items-center gap-3 rounded-xl bg-orange-50 px-3 py-2.5">
              <Crown size={18} className="shrink-0 text-orange-500" />
              <p className="text-xs text-navy-600">
                <span className="block font-semibold text-orange-700">Top category</span>
                {top.name} brings in {Number(top.sharePercent).toFixed(0)}% of sales.
              </p>
            </div>
          )}
        </div>
      )}
    </Card>
  )
}

function TopProductsCard({ products }) {
  return (
    <Card
      title="Top selling products"
      icon={Trophy}
      action={
        <Link to="/reports/r/items-sold" className="rounded-full border border-navy-100 px-3 py-1 text-xs font-medium text-navy-600 hover:bg-navy-50">
          View all
        </Link>
      }
    >
      {!products && <Skeleton className="h-64 w-full rounded" />}
      {products && products.length === 0 && <EmptyState icon={Trophy} title="No sales in this period" description="Best sellers appear once sales are completed." />}
      {products && products.length > 0 && (
        <ol className="space-y-3">
          {products.map((p, i) => (
            <li key={p.productId} className="flex items-center gap-3">
              <span
                className={`flex h-6 w-6 shrink-0 items-center justify-center rounded-full text-xs font-bold ${
                  i === 0 ? 'bg-orange-500 text-white' : i < 3 ? 'bg-orange-100 text-orange-700' : 'bg-navy-50 text-navy-500'
                }`}
              >
                {i + 1}
              </span>
              <ProductThumb productId={p.productId} name={p.productName} hasImage={p.hasImage} />
              <div className="min-w-0 flex-1">
                <p className="truncate text-sm font-medium text-navy-800">{p.productName}</p>
                <p className="text-xs text-navy-400">{whole(p.quantity)} sold</p>
              </div>
              <span className="shrink-0 tabular-nums text-sm font-semibold text-navy-800" title={fmt(p.revenue)}>
                {compact(p.revenue)}
              </span>
            </li>
          ))}
        </ol>
      )}
    </Card>
  )
}

function SalesStatusCard({ counts }) {
  const rows = counts ? STATUS.map((s) => ({ ...s, value: counts[s.key] })) : []
  const total = rows.reduce((sum, r) => sum + r.value, 0)
  const shown = rows.filter((r) => r.value > 0)
  const closed = rows.filter((r) => r.key === 'cancelled' || r.key === 'reversed')
  const tiles = [
    ...rows.filter((r) => ['completed', 'pending', 'quotations'].includes(r.key)),
    { key: 'closed', label: 'Cancelled / reversed', color: '#dc2626', icon: XCircle, value: closed.reduce((sum, r) => sum + r.value, 0) },
  ]

  return (
    <Card title="Sales status" icon={Receipt}>
      {!counts && <Skeleton className="h-64 w-full rounded" />}
      {counts && total === 0 && <EmptyState icon={Receipt} title="No sales in this period" description="Quotations, confirmed and completed sales are counted here." />}
      {counts && total > 0 && (
        <>
          <div className="relative mx-auto h-28 w-56">
            <ResponsiveContainer width="100%" height="100%">
              <PieChart>
                <Pie
                  isAnimationActive={animate}
                  data={shown}
                  dataKey="value"
                  nameKey="label"
                  startAngle={180}
                  endAngle={0}
                  cy="100%"
                  innerRadius="140%"
                  outerRadius="190%"
                  paddingAngle={1}
                  stroke="#fff"
                  strokeWidth={2}
                >
                  {shown.map((r) => (
                    <Cell key={r.key} fill={r.color} />
                  ))}
                </Pie>
                <Tooltip formatter={(v, name) => [`${v} sale${v === 1 ? '' : 's'}`, name]} contentStyle={tooltipStyle} />
              </PieChart>
            </ResponsiveContainer>
            <div className="pointer-events-none absolute inset-x-0 bottom-0 text-center">
              <p className="text-2xl font-bold leading-none text-navy-900">{total}</p>
              <p className="text-[11px] uppercase tracking-wide text-navy-400">Sales</p>
            </div>
          </div>
          <div className="mt-4 grid grid-cols-2 gap-2">
            {tiles.map((r) => (
                <div key={r.key} className="rounded-xl border border-navy-100 px-3 py-2">
                  <p className="flex items-center gap-1.5 text-[11px] text-navy-500">
                    <r.icon size={13} style={{ color: r.color }} aria-hidden="true" />
                    {r.label}
                  </p>
                  <p className="mt-0.5 flex items-baseline justify-between">
                    <span className="text-lg font-semibold text-navy-800">{r.value}</span>
                    <span className="text-xs text-navy-400">{total ? Math.round((r.value / total) * 100) : 0}%</span>
                  </p>
                </div>
              ))}
          </div>
        </>
      )}
    </Card>
  )
}

function InsightsCard({ overview, summary, periodLabel }) {
  if (!overview) {
    return (
      <Card title="Business insights" icon={Lightbulb}>
        <Skeleton className="h-64 w-full rounded" />
      </Card>
    )
  }
  const change = overview.revenue.changePercent
  const best = overview.topProducts[0]
  const customer = overview.topCustomer
  const busiest = overview.daily.reduce((a, b) => (Number(b.sales) > Number(a.sales) ? b : a), overview.daily[0])
  const busiestDay = busiest && Number(busiest.sales) > 0 ? new Date(busiest.date).toLocaleDateString(undefined, { weekday: 'long' }) : null

  const tiles = [
    {
      label: 'Revenue',
      value: change === null || change === undefined ? '—' : `${Number(change) >= 0 ? '▲' : '▼'} ${Math.abs(Number(change)).toFixed(1)}%`,
      sub: `vs previous ${periodLabel}`,
      tone: change === null || change === undefined ? 'text-navy-800' : Number(change) >= 0 ? 'text-green-700' : 'text-red-600',
    },
    { label: 'Best seller', value: best?.productName ?? '—', sub: best ? `${whole(best.quantity)} sold` : 'No sales yet' },
    { label: 'Top customer', value: customer?.name ?? '—', sub: customer ? `${compact(customer.revenue)} · ${customer.orders} order${customer.orders === 1 ? '' : 's'}` : 'No sales yet' },
    { label: 'Best day', value: busiestDay ?? '—', sub: busiest && busiestDay ? `${compact(busiest.sales)} on ${shortDate(busiest.date)}` : 'No sales yet' },
  ]

  const footer =
    summary?.lowStockCount > 0
      ? { text: `${summary.lowStockCount} item${summary.lowStockCount === 1 ? ' needs' : 's need'} restocking soon`, to: '/reorders', icon: AlertTriangle }
      : overview.newCustomers > 0
        ? { text: `${overview.newCustomers} new customer${overview.newCustomers === 1 ? '' : 's'} this period — keep it going!`, icon: UserCheck }
        : null

  return (
    <Card title="Business insights" icon={Lightbulb}>
      <div className="mb-3 grid grid-cols-2 overflow-hidden rounded-xl border border-navy-100">
        {tiles.map((t, i) => (
          <div key={t.label} className={`min-w-0 px-3 py-3.5 ${i % 2 === 0 ? 'border-r' : ''} ${i < 2 ? 'border-b' : ''} border-navy-100`}>
            <p className="text-[11px] text-navy-400">{t.label}</p>
            <p className={`mt-0.5 truncate text-sm font-semibold ${t.tone ?? 'text-navy-800'}`} title={t.value}>
              {t.value}
            </p>
            <p className="truncate text-[11px] text-navy-400">{t.sub}</p>
          </div>
        ))}
      </div>
      {footer && (
        <Link
          to={footer.to ?? '#'}
          onClick={(e) => !footer.to && e.preventDefault()}
          className="mt-auto flex items-center justify-center gap-2 rounded-xl bg-orange-50 px-3 py-2 text-xs font-medium text-orange-700 hover:bg-orange-100"
        >
          <footer.icon size={14} /> {footer.text}
        </Link>
      )}
    </Card>
  )
}

const SALE_STATUS = {
  PAID: { label: 'Paid', variant: 'success' },
  DUE: { label: 'Due', variant: 'orange' },
  PENDING: { label: 'Pending', variant: 'neutral' },
  REVERSED: { label: 'Reversed', variant: 'danger' },
  CANCELLED: { label: 'Cancelled', variant: 'neutral' },
}

function RecentSalesTable({ sales }) {
  const navigate = useNavigate()
  return (
    <Card
      title="Recent sales"
      icon={Receipt}
      className="lg:col-span-2"
      action={
        <Link to="/sales" className="rounded-full border border-navy-100 px-3 py-1 text-xs font-medium text-navy-600 hover:bg-navy-50">
          View all
        </Link>
      }
    >
      {!sales && <Skeleton className="h-56 w-full rounded" />}
      {sales && sales.length === 0 && <EmptyState icon={Receipt} title="No sales yet" description="Sales appear here as soon as they're created." />}
      {sales && sales.length > 0 && (
        <div className="-mx-5 overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="text-xs text-navy-400">
              <tr className="border-b border-navy-100">
                <th className="px-5 py-2 font-medium">Date</th>
                <th className="px-3 py-2 font-medium">Customer</th>
                <th className="px-3 py-2 font-medium">Products</th>
                <th className="px-3 py-2 text-right font-medium">Amount</th>
                <th className="px-5 py-2 font-medium">Status</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-navy-50">
              {sales.map((s) => {
                const status = SALE_STATUS[s.status] || SALE_STATUS.PENDING
                return (
                  <tr key={s.saleId} onClick={() => navigate(`/sales/${s.saleId}`)} className="cursor-pointer transition-colors duration-150 hover:bg-navy-50/60">
                    <td className="whitespace-nowrap px-5 py-2.5 text-navy-500">{shortDate(s.saleDate)}</td>
                    <td className="max-w-[10rem] truncate px-3 py-2.5 font-medium text-navy-800">{s.customerName}</td>
                    <td className="max-w-[12rem] truncate px-3 py-2.5 text-navy-600">{s.products}</td>
                    <td className="whitespace-nowrap px-3 py-2.5 text-right tabular-nums text-navy-800">{fmt(s.amount)}</td>
                    <td className="px-5 py-2.5">
                      <Badge variant={status.variant}>{status.label}</Badge>
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )}
    </Card>
  )
}

function InventoryCard({ summary }) {
  const rows = [
    { icon: Boxes, label: 'Stock value', value: summary ? compact(summary.totalStockValue) : '—', title: summary ? fmt(summary.totalStockValue) : undefined },
    { icon: Package, label: 'Active products', value: summary ? whole(summary.totalActiveProducts) : '—', to: '/products' },
    { icon: AlertTriangle, label: 'Low stock items', value: summary ? summary.lowStockCount : '—', warn: summary?.lowStockCount > 0, to: '/stock' },
    { icon: PackageSearch, label: 'Open reorders', value: summary ? summary.openReorderCount : '—', to: '/reorders' },
  ]
  return (
    <Card title="Inventory at a glance" icon={Boxes}>
      <ul className="divide-y divide-navy-50">
        {rows.map((r) => {
          const content = (
            <>
              <span className={`flex h-9 w-9 shrink-0 items-center justify-center rounded-lg ${r.warn ? 'bg-orange-50 text-orange-600' : 'bg-navy-50 text-navy-500'}`}>
                <r.icon size={17} />
              </span>
              <span className="flex-1 text-sm text-navy-600">{r.label}</span>
              <span className={`text-base font-semibold ${r.warn ? 'text-orange-700' : 'text-navy-800'}`} title={r.title}>
                {r.value}
              </span>
            </>
          )
          return (
            <li key={r.label}>
              {r.to ? (
                <Link to={r.to} className="-mx-2 flex items-center gap-3 rounded-lg px-2 py-2.5 hover:bg-navy-50/60">{content}</Link>
              ) : (
                <div className="flex items-center gap-3 py-2.5">{content}</div>
              )}
            </li>
          )
        })}
      </ul>
    </Card>
  )
}

// ---------- operational widgets (every role) ----------
const ACTIVITY_ICON = { SALE: ShoppingCart, PURCHASE: Truck, STOCK_ADJUSTMENT: RotateCcw }
const CONFIDENCE_VARIANT = { insufficient_data: 'neutral', low: 'danger', medium: 'orange', high: 'success' }
const URGENCY_VARIANT = { low: 'neutral', medium: 'orange', high: 'danger' }

function useLoad(url, params) {
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const key = JSON.stringify(params || {})
  useEffect(() => {
    axiosClient
      .get(url, { params })
      .then((res) => setData(res.data.data))
      .catch((err) => setError(err.response?.data?.message || 'Failed to load'))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [url, key])
  return [data, error]
}

function ListSkeleton({ rows = 4 }) {
  return (
    <div className="space-y-2">
      {Array.from({ length: rows }).map((_, i) => (
        <Skeleton key={i} className="h-9 w-full" />
      ))}
    </div>
  )
}

function ReorderWidget() {
  const [summary, error] = useLoad('/reorder-suggestions/summary')
  return (
    <Card
      title="Reorder suggestions"
      icon={PackageSearch}
      action={
        <Link to="/reorders" className="rounded-full border border-navy-100 px-3 py-1 text-xs font-medium text-navy-600 hover:bg-navy-50">
          View all
        </Link>
      }
    >
      {error && <p className="text-sm text-red-600">{error}</p>}
      {!summary && !error && <ListSkeleton rows={3} />}
      {summary && summary.topUrgent.length === 0 && <EmptyState icon={PackageSearch} title="Nothing needs reordering" description="Every tracked product is above its reorder level." />}
      {summary && summary.topUrgent.length > 0 && (
        <div className="divide-y divide-navy-100">
          {summary.topUrgent.map((s) => (
            <div key={s.id} className="flex items-center justify-between gap-2 py-2.5 text-sm">
              <div className="min-w-0">
                <p className="truncate font-medium text-navy-800">{s.productName}</p>
                <p className="truncate text-xs text-navy-400">{s.warehouseName} · {Number(s.currentQuantity)} in stock</p>
              </div>
              <Badge variant={URGENCY_VARIANT[s.urgencyLevel]}>{s.urgencyLevel}</Badge>
            </div>
          ))}
        </div>
      )}
    </Card>
  )
}

function AtRiskWidget() {
  const [items, error] = useLoad('/ai/forecast/at-risk', { horizon: 'week' })
  return (
    <Card
      title="At risk this week"
      icon={Sparkles}
      action={
        <Link to="/forecast" className="rounded-full border border-navy-100 px-3 py-1 text-xs font-medium text-navy-600 hover:bg-navy-50">
          Forecast
        </Link>
      }
    >
      {error && <p className="text-sm text-red-600">{error}</p>}
      {!items && !error && <ListSkeleton rows={3} />}
      {items && items.length === 0 && <EmptyState icon={AlertTriangle} title="Nothing urgent" description="No low-stock items with a near-term stockout." />}
      {items && items.length > 0 && (
        <div className="divide-y divide-navy-100">
          {items.slice(0, 5).map((item) => (
            <div key={`${item.productId}-${item.warehouseId}`} className="flex items-center justify-between gap-2 py-2.5 text-sm">
              <div className="min-w-0">
                <p className="truncate font-medium text-navy-800">{item.productName}</p>
                <p className="truncate text-xs text-navy-400">{item.warehouseName} · {Number(item.currentStock)} in stock</p>
              </div>
              <div className="flex shrink-0 items-center gap-2">
                {item.daysUntilStockout != null ? (
                  <span className="text-xs font-medium text-navy-600">~{item.daysUntilStockout}d left</span>
                ) : (
                  <span className="text-xs text-navy-300">no trend</span>
                )}
                <Badge variant={CONFIDENCE_VARIANT[item.confidence]}>{item.confidence.replace('_', ' ')}</Badge>
              </div>
            </div>
          ))}
        </div>
      )}
    </Card>
  )
}

function ProductListWidget({ title, icon, url, render, emptyTitle, emptyText }) {
  const [rows, error] = useLoad(url, { limit: 6, period: 30 })
  return (
    <Card title={title} icon={icon}>
      {error && <p className="text-sm text-red-600">{error}</p>}
      {!rows && !error && <ListSkeleton />}
      {rows && rows.length === 0 && <EmptyState icon={icon} title={emptyTitle} description={emptyText} />}
      {rows && rows.length > 0 && (
        <div className="divide-y divide-navy-100">
          {rows.map((p) => (
            <div key={p.productId} className="flex items-center justify-between py-2.5 text-sm">
              <div className="min-w-0">
                <p className="truncate font-medium text-navy-800">{p.productName}</p>
                <p className="text-xs text-navy-400">{p.productSku}</p>
              </div>
              <div className="shrink-0 text-right">{render(p)}</div>
            </div>
          ))}
        </div>
      )}
    </Card>
  )
}

function RecentActivityWidget() {
  const [activity, error] = useLoad('/dashboard/recent-activity', { limit: 8 })
  return (
    <Card title="Recent activity" icon={History}>
      {error && <p className="text-sm text-red-600">{error}</p>}
      {!activity && !error && <ListSkeleton rows={5} />}
      {activity && activity.length === 0 && <EmptyState icon={History} title="No activity yet" description="Sales, purchases and stock changes show up here." />}
      {activity && activity.length > 0 && (
        <div className="space-y-3">
          {activity.map((a, i) => {
            const Icon = ACTIVITY_ICON[a.type] || History
            return (
              <div key={i} className="flex items-start gap-3 text-sm">
                <div className="mt-0.5 flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-navy-50 text-navy-500">
                  <Icon size={14} />
                </div>
                <div className="min-w-0 flex-1">
                  <p className="text-navy-700">{a.description}</p>
                  <p className="text-xs text-navy-400">{timeAgo(a.timestamp)}</p>
                </div>
              </div>
            )
          })}
        </div>
      )}
    </Card>
  )
}

const SLOW_MOVING_PROPS = {
  title: 'Slow moving (30 days)',
  icon: ArrowDownRight,
  url: '/dashboard/slow-moving',
  emptyTitle: 'Nothing to show',
  emptyText: 'No products currently in stock to evaluate.',
  render: (p) => (
    <>
      <p className="font-medium text-navy-800">{Number(p.currentStock)} in stock</p>
      <p className="text-xs text-navy-400">{Number(p.quantitySoldInPeriod)} sold</p>
    </>
  ),
}

// ---------- page ----------
export default function Dashboard() {
  const { user, can } = useAuth()
  const canSeeFinancials = can('REPORT_VIEW')

  const [days, setDays] = useState(30)
  // Until the user picks a period themselves, an empty default period is swapped for the shortest
  // one that contains the latest sale (remembering which period was empty, for the note).
  const [userPicked, setUserPicked] = useState(false)
  const [autoFrom, setAutoFrom] = useState(null)
  const pickPeriod = (value) => {
    setUserPicked(true)
    setAutoFrom(null)
    setDays(value)
  }
  const [summary, setSummary] = useState(null)
  const [overview, setOverview] = useState(null)
  const [overviewError, setOverviewError] = useState(null)
  const [reloadKey, setReloadKey] = useState(0)
  const [error, setError] = useState(null)

  useEffect(() => {
    axiosClient
      .get('/dashboard/summary')
      .then((res) => setSummary(res.data.data))
      .catch((err) => setError(err.response?.data?.message || 'Failed to load dashboard data'))
  }, [])

  useEffect(() => {
    if (!canSeeFinancials) return
    setOverview(null)
    setOverviewError(null)
    axiosClient
      .get('/dashboard/overview', { params: { days } })
      .then((res) => setOverview(res.data.data))
      .catch((err) => setOverviewError(err.response?.data?.message || 'Could not load the sales overview'))
  }, [days, canSeeFinancials, reloadKey])

  const period = PERIODS.find((p) => p.days === days)
  const periodLabel = days === 365 ? '12 months' : `${days} days`
  const suffix = `vs previous ${periodLabel}`
  const firstName = user?.fullName?.split(' ')[0]

  // Sparkline series: one point per day of the period.
  const spark = useMemo(
    () =>
      toChartSeries(overview?.daily).points?.map((d) => ({
        sales: Number(d.sales),
        orders: d.orders,
        customers: d.customers,
        aov: d.orders ? Number(d.sales) / d.orders : 0,
      })),
    [overview]
  )

  // When the chosen period has no sales, point at the shortest period that includes the latest one.
  const lastSaleDate = overview?.lastSaleDate
  const daysSinceLastSale = lastSaleDate
    ? Math.round((new Date(overview.endDate).getTime() - new Date(lastSaleDate).getTime()) / 86400000) + 1
    : null
  const coveringPeriod = daysSinceLastSale ? PERIODS.find((p) => p.days >= daysSinceLastSale) : null
  const periodIsEmpty = overview && Number(overview.orders.current) === 0
  const willAutoSwitch = periodIsEmpty && !userPicked && coveringPeriod && coveringPeriod.days !== days

  useEffect(() => {
    if (willAutoSwitch) {
      setAutoFrom(days)
      setDays(coveringPeriod.days)
    }
  }, [willAutoSwitch, coveringPeriod, days])

  return (
    <div className="space-y-6" data-own-motion>
      {/* Header */}
      <div className="flex flex-col gap-4 lg:flex-row lg:items-end lg:justify-between">
        <div>
          <h2 className="text-2xl font-bold text-navy-900 sm:text-[28px]">
            {greeting()}
            {firstName ? `, ${firstName}` : ''} <span aria-hidden="true">👋</span>
          </h2>
          <p className="mt-1 text-sm text-navy-500">
            Here's what's happening across your business{canSeeFinancials ? ` over the ${period?.label.toLowerCase()}` : ' today'}.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <span className="inline-flex items-center gap-2 rounded-xl border border-navy-100 bg-white px-3 py-2 text-sm text-navy-600 shadow-sm">
            <CalendarDays size={15} className="text-orange-500" aria-hidden="true" />
            {new Date().toLocaleDateString(undefined, { day: '2-digit', month: 'short', year: 'numeric' })}
          </span>
          {canSeeFinancials && (
            <label className="inline-flex items-center rounded-xl border border-navy-100 bg-white px-2 py-1 text-sm text-navy-700 shadow-sm">
              <span className="sr-only">Period</span>
              <select value={days} onChange={(e) => pickPeriod(Number(e.target.value))} className="cursor-pointer bg-transparent px-1 py-1 focus:outline-none">
                {PERIODS.map((p) => (
                  <option key={p.days} value={p.days}>{p.label}</option>
                ))}
              </select>
            </label>
          )}
          {can('FINANCIAL_REPORT_VIEW') && (
            <Link
              to="/reports/business"
              className="inline-flex items-center gap-2 rounded-xl border border-navy-100 bg-white px-3.5 py-2 text-sm font-medium text-navy-700 shadow-sm hover:bg-navy-50"
            >
              <FileBarChart size={15} /> Business report
            </Link>
          )}
          {can('SALE_CREATE') && (
            <Link to="/sales/new" className="inline-flex items-center gap-2 rounded-xl bg-orange-500 px-3.5 py-2 text-sm font-semibold text-white shadow-sm hover:bg-orange-600">
              <Plus size={15} /> New sale
            </Link>
          )}
        </div>
      </div>

      {error && <div className="rounded-md border border-orange-300 bg-orange-50 px-4 py-3 text-sm text-orange-700">{error}</div>}

      {canSeeFinancials && <BusinessGlance showFinancials={can('FINANCIAL_REPORT_VIEW')} />}

      {canSeeFinancials && overviewError && (
        <div className="flex flex-col gap-3 rounded-2xl border border-orange-300 bg-orange-50 px-5 py-4 text-sm text-orange-800 sm:flex-row sm:items-center sm:justify-between">
          <p className="flex items-start gap-2">
            <AlertTriangle size={16} className="mt-0.5 shrink-0" />
            <span>
              <span className="font-medium">The sales overview couldn't be loaded.</span> {overviewError}. If the backend was just updated, restart it and try again.
            </span>
          </p>
          <button
            type="button"
            onClick={() => setReloadKey((k) => k + 1)}
            className="shrink-0 self-start rounded-full bg-orange-500 px-4 py-1.5 text-sm font-medium text-white hover:bg-orange-600 sm:self-auto"
          >
            Retry
          </button>
        </div>
      )}

      {autoFrom && !periodIsEmpty && (
        <p className="-mt-2 text-xs text-navy-500">
          No completed sales in the last {autoFrom} days, so this shows the {period?.label.toLowerCase()}.{' '}
          <button type="button" onClick={() => pickPeriod(autoFrom)} className="font-medium text-orange-600 hover:text-orange-700">
            Show last {autoFrom} days anyway
          </button>
        </p>
      )}

      {periodIsEmpty && !willAutoSwitch && (
        <div className="flex flex-col gap-3 rounded-2xl border border-navy-100 bg-white px-5 py-4 text-sm shadow-sm sm:flex-row sm:items-center sm:justify-between">
          <p className="text-navy-600">
            <span className="font-medium text-navy-800">No completed sales in the {period?.label.toLowerCase()}.</span>{' '}
            {lastSaleDate ? `Your most recent sale was on ${longDate(lastSaleDate)}.` : 'Completed sales will show up here.'}
          </p>
          {coveringPeriod && coveringPeriod.days !== days && (
            <button
              type="button"
              onClick={() => pickPeriod(coveringPeriod.days)}
              className="shrink-0 self-start rounded-full bg-orange-500 px-4 py-1.5 text-sm font-medium text-white hover:bg-orange-600 sm:self-auto"
            >
              Show {coveringPeriod.label.toLowerCase()}
            </button>
          )}
        </div>
      )}

      {canSeeFinancials && !overviewError && (
        <>
          {/* KPIs */}
          <motion.div
            initial="hidden"
            animate="visible"
            variants={{ visible: { transition: { staggerChildren: 0.06 } } }}
            className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4"
          >
            <KpiCard
              icon={DollarSign}
              tone="orange"
              label="Total revenue"
              value={overview ? <AnimatedNumber value={overview.revenue.current} format={compact} /> : '—'}
              title={overview ? fmt(overview.revenue.current) : undefined}
              change={overview?.revenue.changePercent}
              suffix={suffix}
              spark={spark}
              sparkKey="sales"
            />
            <KpiCard
              icon={ShoppingCart}
              tone="navy"
              label="Total orders"
              value={overview ? <AnimatedNumber value={overview.orders.current} format={whole} /> : '—'}
              change={overview?.orders.changePercent}
              suffix={suffix}
              spark={spark}
              sparkKey="orders"
            />
            <KpiCard
              icon={Users}
              tone="navy"
              label="Customers"
              value={overview ? <AnimatedNumber value={overview.customers.current} format={whole} /> : '—'}
              change={overview?.customers.changePercent}
              suffix={suffix}
              spark={spark}
              sparkKey="customers"
            />
            <KpiCard
              icon={Receipt}
              tone="orange"
              label="Average order value"
              value={overview ? <AnimatedNumber value={overview.averageOrderValue.current} format={compact} /> : '—'}
              title={overview ? fmt(overview.averageOrderValue.current) : undefined}
              change={overview?.averageOrderValue.changePercent}
              suffix={suffix}
              spark={spark}
              sparkKey="aov"
            />
          </motion.div>

          <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
            <TrendCard overview={overview} periodLabel={period?.label.toLowerCase()} />
            <CategoryCard slices={overview?.salesByCategory} />
          </div>

          <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
            <TopProductsCard products={overview?.topProducts} />
            <SalesStatusCard counts={overview?.statusCounts} />
            <InsightsCard overview={overview} summary={summary} periodLabel={periodLabel} />
          </div>

          <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
            <RecentSalesTable sales={overview?.recentSales} />
            <InventoryCard summary={summary} />
          </div>
        </>
      )}

      {!canSeeFinancials && (
        <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
          <InventoryCard summary={summary} />
          <LowStockCard />
          <ProductListWidget
            title="Top selling (30 days)"
            icon={ArrowUpRight}
            url="/dashboard/top-products"
            emptyTitle="No sales in this period"
            emptyText="Top sellers appear once sales are completed."
            render={(p) => <p className="font-medium text-navy-800">{Number(p.quantitySold)} sold</p>}
          />
        </div>
      )}

      {/* Operations */}
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
        <ReorderWidget />
        <AtRiskWidget />
        <ProductListWidget {...SLOW_MOVING_PROPS} />
      </div>
      <RecentActivityWidget />
    </div>
  )
}
