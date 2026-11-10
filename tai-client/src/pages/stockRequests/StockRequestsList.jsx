import { useEffect, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { Plus, ClipboardCheck, Sparkles } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Select from '../../components/ui/Select'
import Badge from '../../components/ui/Badge'
import { SkeletonRows } from '../../components/ui/Skeleton'
import { ErrorState, EmptyState } from '../../components/ui/ListStates'
import { TablePagination } from '../../components/ui/Table'
import TableSearchInput from '../../components/ui/TableSearchInput'
import useDebouncedValue from '../../hooks/useDebouncedValue'
import { STOCK_REQUEST_STATUS_VARIANT, STOCK_REQUEST_STATUS_LABEL } from './statusBadge'
import NewStockRequestModal from './NewStockRequestModal'

const STATUS_OPTIONS = ['PENDING', 'APPROVED', 'ORDERED', 'REJECTED', 'CANCELLED']

export default function StockRequestsList() {
  const navigate = useNavigate()
  const { can } = useAuth()
  const canRequest = can('STOCK_REQUEST_CREATE')
  const canGenerate = can('PURCHASE_MANAGE')
  const { showToast } = useToast()

  const [requests, setRequests] = useState([])
  const [totalElements, setTotalElements] = useState(0)
  const [totalPages, setTotalPages] = useState(0)
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [reloadKey, setReloadKey] = useState(0)

  // Approvers land on what needs their attention.
  const [statusFilter, setStatusFilter] = useState(can('STOCK_REQUEST_APPROVE') ? 'PENDING' : '')
  const [searchInput, setSearchInput] = useState('')
  const debouncedSearch = useDebouncedValue(searchInput, 300)

  const [newOpen, setNewOpen] = useState(false)
  const [saving, setSaving] = useState(false)
  const [generating, setGenerating] = useState(false)

  useEffect(() => {
    setPage(0)
  }, [statusFilter, debouncedSearch])

  useEffect(() => {
    let cancelled = false
    setLoading(true)
    setError(null)
    axiosClient
      .get('/stock-requests', {
        params: { status: statusFilter || undefined, search: debouncedSearch.trim() || undefined, page, size: 10 },
      })
      .then((res) => {
        if (cancelled) return
        const pageData = res.data.data
        setRequests(pageData.content)
        setTotalElements(pageData.totalElements)
        setTotalPages(pageData.totalPages)
      })
      .catch((err) => {
        if (!cancelled) setError(err.response?.data?.message || 'Failed to load stock requests')
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [statusFilter, debouncedSearch, page, reloadKey])

  async function handleCreate(payload) {
    setSaving(true)
    try {
      const res = await axiosClient.post('/stock-requests', payload)
      showToast(`${res.data.data.requestNumber} submitted for approval`, { type: 'success' })
      setNewOpen(false)
      navigate(`/stock-requests/${res.data.data.id}`)
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to submit request', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  async function handleGenerate() {
    setGenerating(true)
    try {
      const res = await axiosClient.post('/stock-requests/generate')
      showToast(res.data.message, { type: 'success' })
      setReloadKey((k) => k + 1)
    } catch (err) {
      showToast(err.response?.data?.message || 'Failed to generate requests', { type: 'error' })
    } finally {
      setGenerating(false)
    }
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div>
          <h2 className="text-2xl font-bold text-navy-800">Stock Requests</h2>
          <p className="text-navy-400">Requests for more stock, waiting for approval before they become purchase orders.</p>
        </div>
        <div className="flex flex-wrap gap-2">
          {canGenerate && (
            <Button variant="secondary" onClick={handleGenerate} loading={generating}>
              <Sparkles size={16} /> Generate from reorder suggestions
            </Button>
          )}
          {canRequest && (
            <Button onClick={() => setNewOpen(true)}>
              <Plus size={16} /> New request
            </Button>
          )}
        </div>
      </div>

      <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
        <TableSearchInput value={searchInput} onChange={setSearchInput} placeholder="Search by request # or warehouse…" className="sm:w-72" />
        <Select value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)} className="sm:w-56" aria-label="Filter by status">
          <option value="">All statuses</option>
          {STATUS_OPTIONS.map((s) => (
            <option key={s} value={s}>{STOCK_REQUEST_STATUS_LABEL[s]}</option>
          ))}
        </Select>
      </div>

      {error && <ErrorState message={error} />}

      <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="bg-navy-50 text-navy-500">
              <tr>
                <th className="px-4 py-3 font-medium">Request</th>
                <th className="px-4 py-3 font-medium">Warehouse</th>
                <th className="px-4 py-3 font-medium">Items</th>
                <th className="px-4 py-3 font-medium">Requested by</th>
                <th className="px-4 py-3 font-medium">Date</th>
                <th className="px-4 py-3 font-medium">Status</th>
              </tr>
            </thead>
            {loading ? (
              <SkeletonRows rows={6} columns={6} />
            ) : (
              !error &&
              requests.length > 0 && (
                <tbody className="divide-y divide-navy-100">
                  {requests.map((r) => (
                    <tr
                      key={r.id}
                      onClick={() => navigate(`/stock-requests/${r.id}`)}
                      className="cursor-pointer transition-colors duration-150 hover:bg-navy-50/50"
                    >
                      <td className="px-4 py-3 font-medium text-navy-800">
                        {r.requestNumber}
                        {r.source === 'AUTO' && <Badge variant="neutral" className="ml-2">Auto</Badge>}
                      </td>
                      <td className="px-4 py-3 text-navy-600">{r.warehouseName}</td>
                      <td className="px-4 py-3 text-navy-600">
                        {r.lines.slice(0, 2).map((l) => (
                          <p key={l.id}>{Number(l.requestedQuantity)} × {l.productName}</p>
                        ))}
                        {r.lines.length > 2 && <p className="text-xs text-navy-400">+{r.lines.length - 2} more</p>}
                      </td>
                      <td className="px-4 py-3 text-navy-600">{r.requestedByName || 'Reorder engine'}</td>
                      <td className="px-4 py-3 text-navy-600">{new Date(r.createdAt).toLocaleDateString()}</td>
                      <td className="px-4 py-3">
                        <Badge variant={STOCK_REQUEST_STATUS_VARIANT[r.status]}>{STOCK_REQUEST_STATUS_LABEL[r.status]}</Badge>
                      </td>
                    </tr>
                  ))}
                </tbody>
              )
            )}
          </table>

          {!loading && !error && requests.length === 0 && (
            <EmptyState
              icon={ClipboardCheck}
              title={statusFilter === 'PENDING' ? 'Nothing waiting for approval' : 'No stock requests'}
              description="Raise a request when a warehouse needs stock, or generate them from reorder suggestions."
              action={canRequest && <Button onClick={() => setNewOpen(true)}><Plus size={16} /> New request</Button>}
            />
          )}
        </div>

        {!loading && !error && totalElements > 0 && (
          <TablePagination page={page} totalPages={totalPages} onPageChange={setPage} />
        )}
      </div>

      <NewStockRequestModal open={newOpen} onClose={() => setNewOpen(false)} onSubmit={handleCreate} saving={saving} />
    </div>
  )
}
