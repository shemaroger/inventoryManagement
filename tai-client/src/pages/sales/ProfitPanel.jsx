import { useState } from 'react'
import { TrendingUp, AlertTriangle, ShieldCheck, Info } from 'lucide-react'
import Button from '../../components/ui/Button'
import Badge from '../../components/ui/Badge'
import { money } from '../../utils/money'

const pct = (n) => (n === null || n === undefined ? '—' : `${Number(n).toFixed(1)}%`)
const margin = (n) => `${Number(n).toLocaleString(undefined, { maximumFractionDigits: 2 })}%`

// The profit on a sale before VAT: what it sells for, what the goods cost, and whether any price
// is below the minimum margin. `lines` are [{ key, name, profit }] where profit is the server's
// LineProfit; `summary` is its SaleProfitDto. Used live on the sale form and on the sale page.
export default function ProfitPanel({ summary, lines, live = false, loading = false, canApprove = false, onApprove, approving = false }) {
  const [note, setNote] = useState('')
  if (!summary) {
    return live && loading ? (
      <div className="rounded-xl border border-navy-100 bg-white p-4 text-sm text-navy-400">Working out the profit…</div>
    ) : null
  }
  const profit = Number(summary.profit)
  const loss = profit < 0
  const missing = lines.filter((l) => l.profit?.costMissing)
  const below = lines.filter((l) => l.profit?.belowMinimum)

  return (
    <section className="space-y-3 rounded-xl border border-navy-100 bg-white p-4 shadow-sm" aria-live={live ? 'polite' : undefined}>
      <div className="flex items-center justify-between gap-2">
        <h3 className="flex items-center gap-2 text-sm font-semibold text-navy-800">
          <TrendingUp size={16} className="text-orange-500" /> {live ? 'Expected profit' : 'Profit on this sale'}
        </h3>
        <span className="text-xs text-navy-400">{live && loading ? 'Updating…' : 'Before VAT'}</span>
      </div>

      <dl className="grid grid-cols-2 gap-2 sm:grid-cols-4">
        {[
          ['Sells for', money(summary.revenue)],
          ['Goods cost', money(summary.cost)],
          ['Profit', money(summary.profit), loss ? 'text-red-600' : 'text-green-700'],
          ['Margin', pct(summary.marginPercent), loss ? 'text-red-600' : 'text-navy-800'],
        ].map(([label, value, tone]) => (
          <div key={label} className="min-w-0 rounded-lg bg-navy-50/70 px-3 py-2">
            <dt className="text-[11px] text-navy-500">{label}</dt>
            <dd className={`truncate text-base font-semibold tabular-nums ${tone ?? 'text-navy-800'}`} title={value}>
              {value}
            </dd>
          </div>
        ))}
      </dl>

      {lines.length > 0 && (
        <div className="-mx-4 overflow-x-auto">
          <table className="w-full min-w-[34rem] text-left text-xs">
            <thead className="text-navy-400">
              <tr className="border-b border-navy-100">
                <th className="px-4 py-1.5 font-medium">Product</th>
                <th className="px-2 py-1.5 text-right font-medium">Cost / unit</th>
                <th className="px-2 py-1.5 text-right font-medium">Price / unit</th>
                <th className="px-2 py-1.5 text-right font-medium">Lowest allowed</th>
                <th className="px-2 py-1.5 text-right font-medium">Profit</th>
                <th className="px-4 py-1.5 text-right font-medium">Margin</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-navy-50">
              {lines.map(({ key, name, profit: p }) =>
                p ? (
                  <tr key={key} className={p.belowMinimum ? 'bg-orange-50/70' : undefined}>
                    <td className="max-w-[12rem] px-4 py-1.5">
                      <span className="flex items-center gap-1.5">
                        {p.belowMinimum && <AlertTriangle size={12} className="shrink-0 text-orange-600" aria-label="Below the minimum margin" />}
                        <span className="truncate font-medium text-navy-700">{name}</span>
                      </span>
                    </td>
                    <td className="px-2 py-1.5 text-right tabular-nums text-navy-600">{p.costMissing ? '—' : money(p.unitCost)}</td>
                    <td className={`px-2 py-1.5 text-right tabular-nums ${p.belowMinimum ? 'font-semibold text-orange-700' : 'text-navy-600'}`}>
                      {money(p.netUnitPrice)}
                    </td>
                    <td className="px-2 py-1.5 text-right tabular-nums text-navy-500" title={`${margin(p.minMarginPercent)} minimum margin`}>
                      {p.costMissing ? '—' : money(p.minUnitPrice)}
                    </td>
                    <td className={`px-2 py-1.5 text-right tabular-nums font-medium ${Number(p.profit) < 0 ? 'text-red-600' : 'text-navy-800'}`}>
                      {p.costMissing ? '—' : money(p.profit)}
                    </td>
                    <td className="px-4 py-1.5 text-right tabular-nums text-navy-600">{p.costMissing ? '—' : pct(p.marginPercent)}</td>
                  </tr>
                ) : null,
              )}
            </tbody>
          </table>
        </div>
      )}

      {missing.length > 0 && (
        <p className="flex items-start gap-2 text-xs text-navy-500">
          <Info size={13} className="mt-0.5 shrink-0" />
          No cost price for {missing.map((l) => l.name).join(', ')} — set it on the product so its profit can be worked out.
        </p>
      )}

      {summary.needsApproval && (
        <div className="space-y-2 rounded-lg border border-orange-200 bg-orange-50 px-3 py-2.5 text-sm text-orange-800">
          <p className="flex items-start gap-2">
            <AlertTriangle size={15} className="mt-0.5 shrink-0" />
            <span>
              <span className="font-semibold">
                {below.length === 1 ? `${below[0].name} is` : `${below.length} products are`} priced below the minimum margin.
              </span>{' '}
              {canApprove
                ? live
                  ? 'You can approve it on the sale page, or complete it yourself — that counts as your approval.'
                  : 'Approve the prices so the sale can be completed, or edit them.'
                : 'A manager must approve these prices before the sale can be completed. They have been told once it is saved.'}
            </span>
          </p>
          {canApprove && onApprove && (
            <div className="flex flex-col gap-2 sm:flex-row">
              <input
                value={note}
                onChange={(e) => setNote(e.target.value)}
                maxLength={500}
                placeholder="Reason (optional) — e.g. bulk order, regular customer"
                aria-label="Reason for approving"
                className="min-w-0 flex-1 rounded-md border border-orange-200 bg-white px-3 py-1.5 text-sm text-navy-800 focus:border-orange-400 focus:outline-none"
              />
              <Button onClick={() => onApprove(note)} loading={approving} className="shrink-0 px-3 py-1.5 text-xs">
                <ShieldCheck size={14} /> Approve prices
              </Button>
            </div>
          )}
        </div>
      )}

      {summary.approvedAt && (
        <p className="flex flex-wrap items-center gap-2 text-xs text-green-800">
          <Badge variant="success">
            <ShieldCheck size={12} className="mr-1" /> Prices approved
          </Badge>
          by {summary.approvedByName ?? 'a manager'} on {new Date(summary.approvedAt).toLocaleString()}
          {summary.approvalNote && <span className="text-navy-500">— {summary.approvalNote}</span>}
        </p>
      )}
    </section>
  )
}
