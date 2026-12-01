import { ArrowDownRight, ArrowUpRight, Minus } from 'lucide-react'
import { change, formatCell } from './reportFormat'

const shortDate = (d) => new Date(`${d}T00:00:00`).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })

// The report's key figures, each with the change since the comparable period before.
export default function HighlightCards({ highlights, previousFrom, previousTo }) {
  if (!highlights?.length) return null
  return (
    <div className={`grid grid-cols-2 gap-3 ${highlights.length >= 4 ? 'lg:grid-cols-4' : 'lg:grid-cols-3'}`}>
      {highlights.map((h) => {
        const c = change(h)
        const good = c && c.diff !== 0 && c.diff > 0 === h.goodWhenUp
        const Arrow = !c || c.diff === 0 ? Minus : c.diff > 0 ? ArrowUpRight : ArrowDownRight
        const tone = !c || c.diff === 0 ? 'text-navy-400' : good ? 'text-green-700' : 'text-red-600'
        return (
          <div key={h.key} className="min-w-0 rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
            <p className="truncate text-xs font-medium text-navy-500">{h.label}</p>
            <p className="mt-1 truncate text-xl font-bold tabular-nums text-navy-900" title={formatCell(h.value, h.type)}>
              {formatCell(h.value, h.type)}
            </p>
            {previousFrom && h.previous !== null && h.previous !== undefined && (
              <p className="mt-1 flex flex-wrap items-center gap-x-1 text-xs">
                {c && (
                  <span className={`inline-flex items-center gap-0.5 font-semibold ${tone}`}>
                    <Arrow size={13} aria-hidden="true" /> {c.text}
                  </span>
                )}
                <span className="text-navy-400" title={`${previousFrom} to ${previousTo}`}>
                  vs {formatCell(h.previous, h.type)} ({shortDate(previousFrom)} – {shortDate(previousTo)})
                </span>
              </p>
            )}
            {previousFrom && (h.previous === null || h.previous === undefined) && <p className="mt-1 text-xs text-navy-400">As of today</p>}
          </div>
        )
      })}
    </div>
  )
}
