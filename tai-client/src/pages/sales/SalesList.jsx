import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Plus, ShoppingCart, Eye, Pencil, Printer, FileText, Ban, History, Receipt } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import Button from '../../components/ui/Button'
import Select from '../../components/ui/Select'
import Badge from '../../components/ui/Badge'
import { SkeletonRows } from '../../components/ui/Skeleton'
import { ErrorState, EmptyState } from '../../components/ui/ListStates'
import { TablePagination } from '../../components/ui/Table'
import TableSearchInput from '../../components/ui/TableSearchInput'
import useDebouncedValue from '../../hooks/useDebouncedValue'
import RowActionsMenu from '../../components/ui/RowActionsMenu'
import { useToast } from '../../components/ui/ToastProvider'
import { downloadInvoicePdf } from './invoicePdf'
import { savedPrintFormat } from './printFormat'
import { saleDraftKey, readDraft, writeDraft } from './saleDraft'
import { SALE_STATUS_VARIANT, SALE_STATUS_LABEL, PAYMENT_TYPE_VARIANT, PAYMENT_TYPE_LABEL, paymentKind, isEditable } from './statusBadge'

const STATUS_OPTIONS = ['QUOTATION', 'CONFIRMED', 'COMPLETED', 'CANCELLED', 'REVERSED']

export default function SalesList() {
  const { can, user } = useAuth()
  const canCreate = can('SALE_CREATE')
  // A quotation that was started but never created, saved by the sale form as you typed.
  const draftKey = saleDraftKey(user?.userId, null)
  const [draft, setDraft] = useState(() => (canCreate ? readDraft(draftKey) : null))
  const navigate = useNavigate()
  const { showToast } = useToast()
  const [reloadKey, setReloadKey] = useState(0)

  const [sales, setSales] = useState([])
  const [totalElements, setTotalElements] = useState(0)
  const [totalPages, setTotalPages] = useState(0)
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)

  const [customers, setCustomers] = useState([])
  const [customerFilter, setCustomerFilter] = useState('')
  const [statusFilter, setStatusFilter] = useState('')
  const [searchInput, setSearchInput] = useState('')
  const debouncedSearch = useDebouncedValue(searchInput, 300)

  useEffect(() => {
    axiosClient.get('/customers').then((res) => setCustomers(res.data.data)).catch(() => {})
  }, [])

  useEffect(() => {
    setPage(0)
  }, [customerFilter, statusFilter, debouncedSearch])

  useEffect(() => {
    let cancelled = false
    setLoading(true)
    setError(null)
    axiosClient
      .get('/sales', {
        params: {
          customerId: customerFilter || undefined,
          status: statusFilter || undefined,
          search: debouncedSearch.trim() || undefined,
          page,
          size: 10,
        },
      })
      .then((res) => {
        if (cancelled) return
        const pageData = res.data.data
        setSales(pageData.content)
        setTotalElements(pageData.totalElements)
        setTotalPages(pageData.totalPages)
      })
      .catch((err) => {
        if (!cancelled) setError(err.response?.data?.message || 'Failed to load sales')
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [customerFilter, statusFilter, debouncedSearch, page, reloadKey])

  // The POS roll width last chosen on this device (80 mm unless 58 mm was picked).
  const posFormat = () => (savedPrintFormat() === 'POS58' ? 'POS58' : 'POS80')

  async function printOrDownload(sale, action, format = 'A4') {
    try {
      await downloadInvoicePdf(sale.id, action, format)
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to generate the document', { type: 'error' })
    }
  }

  async function cancelSale(sale) {
    if (!window.confirm(`Cancel sale #${sale.id} for ${sale.customerName}?`)) return
    try {
      await axiosClient.patch(`/sales/${sale.id}/cancel`)
      showToast(`Sale #${sale.id} cancelled`, { type: 'success' })
      setReloadKey((k) => k + 1)
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to cancel', { type: 'error' })
    }
  }

  function rowActions(sale) {
    const editable = canCreate && isEditable(sale)
    const docName = sale.invoiceNumber ? 'invoice' : 'quotation'
    return [
      { label: 'View', icon: <Eye size={14} />, onClick: () => navigate(`/sales/${sale.id}`) },
      ...(editable ? [{ label: 'Edit', icon: <Pencil size={14} />, onClick: () => navigate(`/sales/${sale.id}/edit`) }] : []),
      ...(sale.status !== 'CANCELLED'
        ? [
            { label: `Print ${docName} (A4)`, icon: <Printer size={14} />, onClick: () => printOrDownload(sale, 'print') },
            { label: `Print ${docName} (POS)`, icon: <Receipt size={14} />, onClick: () => printOrDownload(sale, 'print', posFormat()) },
            { label: 'Download PDF', icon: <FileText size={14} />, onClick: () => printOrDownload(sale, 'download') },
          ]
        : []),
      ...(editable ? [{ label: 'Cancel sale', icon: <Ban size={14} />, danger: true, onClick: () => cancelSale(sale) }] : []),
    ]
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <h2 className="text-2xl font-bold text-navy-800">Sales</h2>
          <p className="text-navy-400">Quotations, confirmed orders, and completed sales.</p>
        </div>
        {canCreate && (
          <Button onClick={() => navigate('/sales/new')} className="w-full sm:w-auto">
            <Plus size={16} /> New Sale
          </Button>
        )}
      </div>

      {draft && (
        <div className="animate-tai-fade-in flex flex-col gap-3 rounded-lg border border-orange-200 bg-orange-50 px-4 py-3 text-sm text-orange-800 sm:flex-row sm:items-center sm:justify-between">
          <p className="flex items-center gap-2">
            <History size={16} className="shrink-0" />
            <span>
              You have an unfinished quotation
              {draft.savedAt ? ` — last changed ${new Date(draft.savedAt).toLocaleString()}` : ''}.
            </span>
          </p>
          <div className="flex gap-2">
            <Button variant="ghost" className="px-3 py-1.5 text-xs text-orange-700 hover:bg-orange-100" onClick={() => {
              writeDraft(draftKey, null)
              setDraft(null)
            }}>
              Discard
            </Button>
            <Button className="px-3 py-1.5 text-xs" onClick={() => navigate('/sales/new')}>
              Continue
            </Button>
          </div>
        </div>
      )}

      <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
        <TableSearchInput value={searchInput} onChange={setSearchInput} placeholder="Search by sale #, invoice # or customer…" className="sm:w-72" />
        <Select value={customerFilter} onChange={(e) => setCustomerFilter(e.target.value)} className="sm:w-56" aria-label="Filter by customer">
          <option value="">All customers</option>
          {customers.map((c) => (
            <option key={c.id} value={c.id}>{c.name}</option>
          ))}
        </Select>
        <Select value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)} className="sm:w-48" aria-label="Filter by status">
          <option value="">All statuses</option>
          {STATUS_OPTIONS.map((s) => (
            <option key={s} value={s}>{SALE_STATUS_LABEL[s]}</option>
          ))}
        </Select>
      </div>

      {error && <ErrorState message={error} />}

      <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="bg-navy-50 text-navy-500">
              <tr>
                <th className="px-4 py-3 font-medium">Sale #</th>
                <th className="px-4 py-3 font-medium">Invoice</th>
                <th className="px-4 py-3 font-medium">Customer</th>
                <th className="px-4 py-3 font-medium">Warehouse</th>
                <th className="px-4 py-3 font-medium">Date</th>
                <th className="px-4 py-3 font-medium">Payment</th>
                <th className="px-4 py-3 font-medium">Status</th>
                <th className="px-4 py-3 font-medium text-right">Total (incl. VAT)</th>
                <th className="px-4 py-3 font-medium text-right">Profit</th>
                <th className="w-12 px-2 py-3"><span className="sr-only">Actions</span></th>
              </tr>
            </thead>
            {loading ? (
              <SkeletonRows rows={6} columns={10} />
            ) : (
              !error &&
              sales.length > 0 && (
                <tbody className="divide-y divide-navy-100">
                  {sales.map((s) => (
                    <tr
                      key={s.id}
                      onClick={() => navigate(`/sales/${s.id}`)}
                      className="cursor-pointer transition-colors duration-150 hover:bg-navy-50/50"
                    >
                      <td className="px-4 py-3 font-medium text-navy-800">#{s.id}</td>
                      <td className="px-4 py-3 tabular-nums text-navy-600">{s.invoiceNumber || '—'}</td>
                      <td className="px-4 py-3 text-navy-600">{s.customerName}</td>
                      <td className="px-4 py-3 text-navy-600">{s.warehouseName}</td>
                      <td className="px-4 py-3 text-navy-600">{s.saleDate}</td>
                      <td className="px-4 py-3">
                        <Badge variant={PAYMENT_TYPE_VARIANT[paymentKind(s)]}>{PAYMENT_TYPE_LABEL[paymentKind(s)]}</Badge>
                      </td>
                      <td className="px-4 py-3">
                        <Badge variant={SALE_STATUS_VARIANT[s.status]}>{SALE_STATUS_LABEL[s.status]}</Badge>
                        {s.profit?.needsApproval && (
                          <Badge variant="orange" className="ml-1">Needs approval</Badge>
                        )}
                      </td>
                      <td className="px-4 py-3 text-right tabular-nums font-medium text-navy-800">
                        {Number(s.totalAmount).toFixed(2)}
                      </td>
                      <td
                        className={`whitespace-nowrap px-4 py-3 text-right tabular-nums ${Number(s.profit?.profit) < 0 ? 'text-red-600' : 'text-navy-600'}`}
                        title={s.profit?.marginPercent != null ? `${Number(s.profit.marginPercent).toFixed(1)}% margin` : undefined}
                      >
                        {s.profit ? Number(s.profit.profit).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 }) : '—'}
                        {s.profit?.marginPercent != null && <span className="ml-1 text-xs text-navy-400">{Number(s.profit.marginPercent).toFixed(0)}%</span>}
                      </td>
                      <td className="px-2 py-3 text-right" onClick={(e) => e.stopPropagation()}>
                        <RowActionsMenu label={`Actions for sale #${s.id}`} items={rowActions(s)} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              )
            )}
          </table>

          {!loading && !error && sales.length === 0 && (
            <EmptyState
              icon={ShoppingCart}
              title="No sales yet"
              description="Create your first quotation to start selling."
              action={canCreate && <Button onClick={() => navigate('/sales/new')}><Plus size={16} /> New Sale</Button>}
            />
          )}
        </div>

        {!loading && !error && totalElements > 0 && (
          <TablePagination page={page} totalPages={totalPages} onPageChange={setPage} />
        )}
      </div>
    </div>
  )
}
