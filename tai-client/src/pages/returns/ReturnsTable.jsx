import { FileText } from 'lucide-react'
import Badge from '../../components/ui/Badge'
import { settlementLabel } from './returnLabels'

// Returns recorded against one sale / purchase order, shown on its detail page.
export default function ReturnsTable({ title, returns, onDownload, downloadingId }) {
  if (returns.length === 0) return null
  return (
    <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
      <div className="border-b border-navy-100 px-4 py-3">
        <h3 className="text-sm font-semibold text-navy-700">{title}</h3>
      </div>
      <div className="overflow-x-auto">
        <table className="w-full text-left text-sm">
          <thead className="bg-navy-50 text-navy-500">
            <tr>
              <th className="px-4 py-3 font-medium">Number</th>
              <th className="px-4 py-3 font-medium">Date</th>
              <th className="px-4 py-3 font-medium">Items</th>
              <th className="px-4 py-3 font-medium">Settled by</th>
              <th className="px-4 py-3 font-medium text-right">Total</th>
              <th className="px-4 py-3" />
            </tr>
          </thead>
          <tbody className="divide-y divide-navy-100">
            {returns.map((r) => (
              <tr key={r.id}>
                <td className="px-4 py-3 font-medium text-navy-800">
                  {r.returnNumber}
                  {r.reversal && <Badge variant="orange" className="ml-2">Reversal</Badge>}
                </td>
                <td className="px-4 py-3 text-navy-600">{r.returnDate}</td>
                <td className="px-4 py-3 text-navy-600">
                  {r.lines.map((l) => (
                    <p key={l.id}>
                      {Number(l.quantity)} × {l.productName}
                      {l.condition === 'DAMAGED' && <Badge variant="danger" className="ml-2">Damaged</Badge>}
                    </p>
                  ))}
                  <p className="text-xs text-navy-400">{r.reason}</p>
                </td>
                <td className="px-4 py-3 text-navy-600">{settlementLabel(r)}</td>
                <td className="px-4 py-3 text-right tabular-nums font-medium text-navy-800">{Number(r.totalAmount).toFixed(2)}</td>
                <td className="px-4 py-3 text-right">
                  <button
                    type="button"
                    onClick={() => onDownload(r)}
                    disabled={downloadingId === r.id}
                    className="inline-flex items-center gap-1 text-xs font-medium text-orange-600 hover:text-orange-700 disabled:opacity-50"
                  >
                    <FileText size={14} /> PDF
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}
