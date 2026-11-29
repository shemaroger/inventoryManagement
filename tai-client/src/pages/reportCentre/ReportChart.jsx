import { ResponsiveContainer, BarChart, Bar, LineChart, Line, XAxis, YAxis, CartesianGrid, Tooltip, Legend } from 'recharts'
import { formatCell } from './reportFormat'

// Brand navy and orange: two series at most, so the pair stays easy to tell apart.
const COLORS = ['#e2690a', '#2a64ad']
const compact = (n) => Number(n ?? 0).toLocaleString(undefined, { notation: 'compact', maximumFractionDigits: 1 })
const tooltipStyle = { fontSize: 12, borderRadius: 8, borderColor: '#d4dee9' }

export default function ReportChart({ chart, rows, columns }) {
  const data = (chart.limit ? rows.slice(0, chart.limit) : rows).map((r) => {
    const point = { x: String(r[chart.xKey] ?? '').slice(0, 28) }
    chart.series.forEach((s) => (point[s.key] = Number(r[s.key] ?? 0)))
    return point
  })
  if (data.length === 0) return null
  const typeOf = (key) => columns.find((c) => c.key === key)?.type || 'MONEY'
  const common = (
    <>
      <CartesianGrid stroke="#eef2f7" vertical={false} />
      <XAxis dataKey="x" tick={{ fontSize: 11, fill: '#7e9bbd' }} interval="preserveStartEnd" minTickGap={12} />
      <YAxis tickFormatter={compact} tick={{ fontSize: 11, fill: '#7e9bbd' }} width={52} />
      <Tooltip contentStyle={tooltipStyle} formatter={(v, name, item) => [formatCell(v, typeOf(item.dataKey)), name]} />
      {chart.series.length > 1 && <Legend wrapperStyle={{ fontSize: 12 }} />}
    </>
  )
  return (
    <div className="h-72 w-full rounded-lg border border-navy-100 bg-white p-3 shadow-sm">
      <ResponsiveContainer width="100%" height="100%">
        {chart.type === 'line' ? (
          <LineChart data={data} margin={{ top: 8, right: 12, left: 0, bottom: 0 }}>
            {common}
            {chart.series.map((s, i) => (
              <Line key={s.key} type="monotone" dataKey={s.key} name={s.label} stroke={COLORS[i]} strokeWidth={2} dot={data.length < 40} />
            ))}
          </LineChart>
        ) : (
          <BarChart data={data} margin={{ top: 8, right: 12, left: 0, bottom: 0 }} barGap={2}>
            {common}
            {chart.series.map((s, i) => (
              <Bar key={s.key} dataKey={s.key} name={s.label} fill={COLORS[i]} radius={[4, 4, 0, 0]} maxBarSize={36} />
            ))}
          </BarChart>
        )}
      </ResponsiveContainer>
    </div>
  )
}
