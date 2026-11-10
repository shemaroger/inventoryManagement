import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Undo2, UserSquare2, Truck } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import Badge from '../../components/ui/Badge'
import { SkeletonRows } from '../../components/ui/Skeleton'
import { ErrorState, EmptyState } from '../../components/ui/ListStates'
import { TablePagination } from '../../components/ui/Table'
import TableSearchInput from '../../components/ui/TableSearchInput'
import useDebouncedValue from '../../hooks/useDebouncedValue'
import { settlementLabel } from './returnLabels'
import Tabs from '../../components/ui/Tabs'

// Returns are recorded from the sale / purchase order they belong to; this page is the
// register of all of them, and each row links back to its source document.
const TABS = [
  {
    key: 'customer',
    perm: 'SALE_VIEW',
    label: 'Customer returns',
    icon: UserSquare2,
    endpoint: '/sales-returns',
    placeholder: 'Search by credit note, invoice, sale # or customer…',
    partyHeader: 'Customer',
    sourceHeader: 'Invoice',
    party: (r) => r.customerName,
    source: (r) => r.saleInvoiceNumber || `Sale #${r.saleId}`,
    link: (r) => `/sales/${r.saleId}`,
    emptyHint: 'Record a return from a completed sale.',
  },
  {
    key: 'supplier',
    perm: 'PURCHASE_VIEW',
    label: 'Supplier returns',
    icon: Truck,
    endpoint: '/purchase-returns',
    placeholder: 'Search by debit note, PO # or supplier…',
    partyHeader: 'Supplier',
    sourceHeader: 'Purchase order',
    party: (r) => r.supplierName,
    source: (r) => `PO #${r.purchaseOrderId}`,
    link: (r) => `/purchase-orders/${r.purchaseOrderId}`,
    emptyHint: 'Record a return from a received purchase order.',
  },
]

export default function ReturnsPage() {
  const navigate = useNavigate()
  const { can } = useAuth()
  const tabs = TABS.filter((t) => can(t.perm))
  const [activeTab, setActiveTab] = useState(() => tabs[0]?.key ?? 'customer')
  const tab = tabs.find((t) => t.key === activeTab) ?? TABS[0]

  const [rows, setRows] = useState([])
  const [totalElements, setTotalElements] = useState(0)
  const [totalPages, setTotalPages] = useState(0)
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [searchInput, setSearchInput] = useState('')
  const debouncedSearch = useDebouncedValue(searchInput, 300)

  useEffect(() => {
    setPage(0)
  }, [activeTab, debouncedSearch])

  useEffect(() => {
    let cancelled = false
    setLoading(true)
    setError(null)
    axiosClient
      .get(tab.endpoint, { params: { search: debouncedSearch.trim() || undefined, page, size: 10 } })
      .then((res) => {
        if (cancelled) return
        const pageData = res.data.data
        setRows(pageData.content)
        setTotalElements(pageData.totalElements)
        setTotalPages(pageData.totalPages)
      })
      .catch((err) => {
        if (!cancelled) setError(err.response?.data?.message || 'Failed to load returns')
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [tab, debouncedSearch, page])

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-2xl font-bold text-navy-800">Returns</h2>
        <p className="text-navy-400">Goods customers brought back (credit notes) and goods sent back to suppliers (debit notes).</p>
      </div>

      <Tabs
        tabs={tabs}
        value={activeTab}
        onChange={(key) => {
          setActiveTab(key)
          setSearchInput('')
        }}
      />

      <TableSearchInput value={searchInput} onChange={setSearchInput} placeholder={tab.placeholder} className="sm:w-96" />

      {error && <ErrorState message={error} />}

      <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="bg-navy-50 text-navy-500">
              <tr>
                <th className="px-4 py-3 font-medium">Number</th>
                <th className="px-4 py-3 font-medium">Date</th>
                <th className="px-4 py-3 font-medium">{tab.partyHeader}</th>
                <th className="px-4 py-3 font-medium">{tab.sourceHeader}</th>
                <th className="px-4 py-3 font-medium">Items</th>
                <th className="px-4 py-3 font-medium">Settled by</th>
                <th className="px-4 py-3 font-medium text-right">Total (incl. VAT)</th>
              </tr>
            </thead>
            {loading ? (
              <SkeletonRows rows={6} columns={7} />
            ) : (
              !error &&
              rows.length > 0 && (
                <tbody className="divide-y divide-navy-100">
                  {rows.map((r) => (
                    <tr
                      key={r.id}
                      onClick={() => navigate(tab.link(r))}
                      className="cursor-pointer transition-colors duration-150 hover:bg-navy-50/50"
                    >
                      <td className="px-4 py-3 font-medium text-navy-800">
                        {r.returnNumber}
                        {r.reversal && <Badge variant="orange" className="ml-2">Reversal</Badge>}
                      </td>
                      <td className="px-4 py-3 text-navy-600">{r.returnDate}</td>
                      <td className="px-4 py-3 text-navy-600">{tab.party(r)}</td>
                      <td className="px-4 py-3 text-navy-600">{tab.source(r)}</td>
                      <td className="px-4 py-3 text-navy-600">
                        {r.lines.map((l) => (
                          <p key={l.id}>
                            {Number(l.quantity)} × {l.productName}
                            {l.condition === 'DAMAGED' && <Badge variant="danger" className="ml-2">Damaged</Badge>}
                          </p>
                        ))}
                      </td>
                      <td className="px-4 py-3 text-navy-600">{settlementLabel(r)}</td>
                      <td className="px-4 py-3 text-right tabular-nums font-medium text-navy-800">{Number(r.totalAmount).toFixed(2)}</td>
                    </tr>
                  ))}
                </tbody>
              )
            )}
          </table>

          {!loading && !error && rows.length === 0 && (
            <EmptyState icon={Undo2} title={debouncedSearch ? 'No matching returns' : 'No returns yet'} description={tab.emptyHint} />
          )}
        </div>

        {!loading && !error && totalElements > 0 && (
          <TablePagination page={page} totalPages={totalPages} onPageChange={setPage} />
        )}
      </div>
    </div>
  )
}
