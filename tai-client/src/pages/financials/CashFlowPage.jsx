import { useEffect, useState } from 'react'
import { Download } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import Input from '../../components/ui/Input'
import Button from '../../components/ui/Button'
import { ErrorState } from '../../components/ui/ListStates'
import Skeleton from '../../components/ui/Skeleton'

function firstOfMonth() {
  const d = new Date()
  return new Date(d.getFullYear(), d.getMonth(), 1).toISOString().slice(0, 10)
}

// Cash out shown in brackets, the usual accounting convention.
function amount(n) {
  const v = Number(n)
  const text = Math.abs(v).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })
  return v < 0 ? `(${text})` : text
}

const SECTIONS = [
  { key: 'operating', title: 'Operating activities', empty: 'No operating cash movements' },
  { key: 'investing', title: 'Investing activities', empty: 'No investing activity' },
  { key: 'financing', title: 'Financing activities', empty: 'No financing activity' },
]

export default function CashFlowPage() {
  const [startDate, setStartDate] = useState(firstOfMonth())
  const [endDate, setEndDate] = useState(() => new Date().toISOString().slice(0, 10))
  const [report, setReport] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)

  useEffect(() => {
    let cancelled = false
    setLoading(true)
    setError(null)
    axiosClient
      .get('/reports/cash-flow', { params: { startDate, endDate } })
      .then((res) => {
        if (!cancelled) setReport(res.data.data)
      })
      .catch((err) => {
        if (!cancelled) setError(err.response?.data?.message || 'Failed to load cash-flow report')
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [startDate, endDate])

  async function handleExport() {
    const res = await axiosClient.get('/reports/cash-flow/export', { params: { startDate, endDate }, responseType: 'blob' })
    const url = window.URL.createObjectURL(new Blob([res.data]))
    const a = document.createElement('a')
    a.href = url
    a.download = `cash-flow-${startDate}-to-${endDate}.csv`
    document.body.appendChild(a)
    a.click()
    a.remove()
    window.URL.revokeObjectURL(url)
  }

  const increased = report && Number(report.netChange) >= 0

  return (
    <div className="space-y-6">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <h2 className="text-2xl font-bold text-navy-800">Cash Flow</h2>
          <p className="text-navy-400">Where cash came from and went, from actual movements in your cash and bank accounts.</p>
        </div>
        <Button variant="secondary" onClick={handleExport} disabled={loading || !report}>
          <Download size={16} /> Export CSV
        </Button>
      </div>

      <div className="flex flex-wrap items-end gap-3 rounded-lg border border-navy-100 bg-white p-4 shadow-sm">
        <Input label="Start date" type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} className="w-44" />
        <Input label="End date" type="date" value={endDate} onChange={(e) => setEndDate(e.target.value)} className="w-44" />
        {report && <p className="pb-2 text-xs text-navy-400">Cash accounts: {report.cashAccounts.join(', ')}</p>}
      </div>

      {error && <ErrorState message={error} />}

      {loading ? (
        <Skeleton className="h-64 rounded-lg" />
      ) : (
        !error &&
        report && (
          <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
            <div className="overflow-x-auto">
              <table className="w-full text-left text-sm">
                <tbody className="divide-y divide-navy-100">
                  <tr>
                    <td className="px-4 py-3 font-medium text-navy-700">Opening cash balance ({report.startDate})</td>
                    <td className="px-4 py-3 text-right tabular-nums font-medium text-navy-800">{amount(report.openingBalance)}</td>
                  </tr>

                  {SECTIONS.map(({ key, title, empty }) => (
                    <SectionRows key={key} title={title} empty={empty} section={report[key]} />
                  ))}

                  <tr className={`border-t-2 ${increased ? 'bg-green-50' : 'bg-orange-50'}`}>
                    <td className={`px-4 py-3 font-bold ${increased ? 'text-green-700' : 'text-orange-700'}`}>
                      Net {increased ? 'increase' : 'decrease'} in cash
                    </td>
                    <td className={`px-4 py-3 text-right tabular-nums font-bold ${increased ? 'text-green-700' : 'text-orange-700'}`}>
                      {amount(report.netChange)}
                    </td>
                  </tr>
                  <tr>
                    <td className="px-4 py-3 font-semibold text-navy-800">Closing cash balance ({report.endDate})</td>
                    <td className="px-4 py-3 text-right tabular-nums font-semibold text-navy-800">{amount(report.closingBalance)}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        )
      )}
    </div>
  )
}

function SectionRows({ title, empty, section }) {
  return (
    <>
      <tr className="bg-navy-50">
        <td colSpan={2} className="px-4 py-2 text-xs font-semibold uppercase tracking-wide text-navy-500">{title}</td>
      </tr>
      {section.lines.length === 0 ? (
        <tr>
          <td colSpan={2} className="px-4 py-2 text-navy-400">{empty}</td>
        </tr>
      ) : (
        section.lines.map((l) => (
          <tr key={l.label}>
            <td className="px-4 py-2 pl-8 text-navy-600">{l.label}</td>
            <td className={`px-4 py-2 text-right tabular-nums ${Number(l.amount) < 0 ? 'text-orange-700' : 'text-navy-800'}`}>{amount(l.amount)}</td>
          </tr>
        ))
      )}
      <tr className="border-t border-navy-200">
        <td className="px-4 py-2 font-medium text-navy-700">Net cash from {title.toLowerCase()}</td>
        <td className="px-4 py-2 text-right tabular-nums font-medium text-navy-800">{amount(section.total)}</td>
      </tr>
    </>
  )
}
