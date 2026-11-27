import { useEffect, useState } from 'react'
import { useParams, Link, useNavigate } from 'react-router-dom'
import { ArrowLeft, CheckCircle2, XCircle, Ban, ClipboardList, Pencil } from 'lucide-react'
import axiosClient from '../../api/axiosClient'
import { useAuth } from '../../context/AuthContext'
import { useToast } from '../../components/ui/ToastProvider'
import Button from '../../components/ui/Button'
import Badge from '../../components/ui/Badge'
import { ErrorState } from '../../components/ui/ListStates'
import { STOCK_REQUEST_STATUS_VARIANT, STOCK_REQUEST_STATUS_LABEL } from './statusBadge'
import ApproveStockRequestModal from './ApproveStockRequestModal'
import RejectStockRequestModal from './RejectStockRequestModal'
import CreatePoFromRequestModal from './CreatePoFromRequestModal'
import NewStockRequestModal from './NewStockRequestModal'

export default function StockRequestDetailPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const { user, can } = useAuth()
  const canReview = can('STOCK_REQUEST_APPROVE')
  const canPurchase = can('PURCHASE_MANAGE')
  const { showToast } = useToast()

  const [request, setRequest] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [modal, setModal] = useState(null) // 'edit' | 'approve' | 'reject' | 'po'
  const [saving, setSaving] = useState(false)

  async function load() {
    setLoading(true)
    setError(null)
    try {
      const res = await axiosClient.get(`/stock-requests/${id}`)
      setRequest(res.data.data)
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to load stock request')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    load()
    // Reload when the request id changes; load() is redefined each render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id])

  async function act(path, payload, successMessage) {
    setSaving(true)
    try {
      const res = await axiosClient.post(`/stock-requests/${id}/${path}`, payload)
      setRequest(res.data.data)
      setModal(null)
      showToast(successMessage, { type: 'success' })
      return res.data.data
    } catch (err) {
      showToast(err.response?.data?.message || 'Action failed', { type: 'error' })
      return null
    } finally {
      setSaving(false)
    }
  }

  async function handleEdit(payload) {
    setSaving(true)
    try {
      const res = await axiosClient.put(`/stock-requests/${id}`, { notes: payload.notes, lines: payload.lines })
      setRequest(res.data.data)
      setModal(null)
      showToast('Request updated', { type: 'success' })
    } catch (err) {
      showToast(err.response?.data?.message || 'Could not save changes', { type: 'error' })
    } finally {
      setSaving(false)
    }
  }

  async function handleCancel() {
    if (!window.confirm(`Cancel ${request.requestNumber}?`)) return
    await act('cancel', null, 'Request cancelled')
  }

  async function handleCreatePo(payload) {
    const updated = await act('create-po', payload, 'Draft purchase order created')
    if (updated?.purchaseOrderId) navigate(`/purchase-orders/${updated.purchaseOrderId}`)
  }

  if (loading) return <div className="h-40 animate-pulse rounded-lg bg-navy-100" />
  if (error || !request) return <ErrorState message={error || 'Stock request not found'} />

  const isRequester = request.requestedById != null && request.requestedById === user?.userId
  const canApprove = canReview && request.status === 'PENDING'
  const canEdit = request.status === 'PENDING' && (isRequester || canReview)
  const canOrder = canPurchase && request.status === 'APPROVED'
  const canCancel = (request.status === 'PENDING' && (isRequester || canReview || canPurchase)) || (request.status === 'APPROVED' && (canReview || canPurchase))
  const reviewed = request.status !== 'PENDING' && request.reviewedAt

  return (
    <div className="mx-auto max-w-3xl space-y-6">
      <div>
        <Link to="/stock-requests" className="inline-flex items-center gap-1 text-sm text-navy-500 hover:text-navy-700">
          <ArrowLeft size={14} /> Back to stock requests
        </Link>
      </div>

      <div className="flex flex-col gap-4 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <div className="flex flex-wrap items-center gap-3">
            <h2 className="text-2xl font-bold text-navy-800">{request.requestNumber}</h2>
            <Badge variant={STOCK_REQUEST_STATUS_VARIANT[request.status]}>{STOCK_REQUEST_STATUS_LABEL[request.status]}</Badge>
            {request.source === 'AUTO' && <Badge variant="neutral">Auto-generated</Badge>}
          </div>
          <p className="text-navy-400">
            {request.warehouseName} · requested by {request.requestedByName || 'the reorder engine'} on{' '}
            {new Date(request.createdAt).toLocaleString()}
          </p>
          {request.notes && <p className="mt-1 text-sm text-navy-500">{request.notes}</p>}
        </div>
        <div className="flex flex-wrap gap-2">
          {canEdit && (
            <Button variant="secondary" onClick={() => setModal('edit')} disabled={saving}>
              <Pencil size={14} /> Edit
            </Button>
          )}
          {canApprove && (
            <Button onClick={() => setModal('approve')} disabled={saving}>
              <CheckCircle2 size={14} /> Approve
            </Button>
          )}
          {canApprove && (
            <Button variant="ghost" onClick={() => setModal('reject')} disabled={saving} className="text-red-600 hover:bg-red-50">
              <XCircle size={14} /> Reject
            </Button>
          )}
          {canOrder && (
            <Button onClick={() => setModal('po')} disabled={saving}>
              <ClipboardList size={14} /> Create purchase order
            </Button>
          )}
          {canCancel && (
            <Button variant="ghost" onClick={handleCancel} disabled={saving} className="text-red-600 hover:bg-red-50">
              <Ban size={14} /> Cancel request
            </Button>
          )}
        </div>
      </div>

      {request.status === 'PENDING' && !canReview && (
        <p className="rounded-md border border-navy-100 bg-navy-50 px-4 py-3 text-sm text-navy-600">Waiting for an administrator to approve.</p>
      )}

      {reviewed && (
        <div
          className={`rounded-md border px-4 py-3 text-sm ${
            request.status === 'REJECTED' ? 'border-red-200 bg-red-50 text-red-700' : 'border-green-200 bg-green-50 text-green-700'
          }`}
        >
          {request.status === 'REJECTED' ? 'Rejected' : 'Approved'} by {request.reviewedByName || '—'} on {new Date(request.reviewedAt).toLocaleString()}
          {request.reviewNote && <> — {request.reviewNote}</>}
        </div>
      )}

      {request.purchaseOrderId && (
        <p className="text-sm text-navy-600">
          Ordered on{' '}
          <Link to={`/purchase-orders/${request.purchaseOrderId}`} className="font-medium text-orange-600 hover:text-orange-700">
            Purchase Order #{request.purchaseOrderId}
          </Link>
        </p>
      )}

      <div className="overflow-hidden rounded-lg border border-navy-100 bg-white shadow-sm">
        <ul className="divide-y divide-navy-100 sm:hidden">
          {request.lines.map((l) => {
            const low = Number(l.currentStock) <= Number(l.reorderLevel ?? 0)
            return (
              <li key={l.id} className="px-4 py-3 text-sm">
                <p className="font-medium text-navy-800">{l.productName}</p>
                <p className="text-xs text-navy-400">
                  {l.productSku}
                  {l.reorderSuggestionId && ' · from reorder suggestion'}
                </p>
                <dl className="mt-2 grid grid-cols-2 gap-x-4 gap-y-1 text-xs">
                  <div className="flex justify-between gap-2">
                    <dt className="text-navy-400">In stock</dt>
                    <dd className={`tabular-nums ${low ? 'font-medium text-orange-600' : 'text-navy-700'}`}>{Number(l.currentStock)}</dd>
                  </div>
                  <div className="flex justify-between gap-2">
                    <dt className="text-navy-400">Reorder level</dt>
                    <dd className="tabular-nums text-navy-700">{Number(l.reorderLevel ?? 0)}</dd>
                  </div>
                  <div className="flex justify-between gap-2">
                    <dt className="text-navy-400">Requested</dt>
                    <dd className="tabular-nums text-navy-700">{Number(l.requestedQuantity)}</dd>
                  </div>
                  <div className="flex justify-between gap-2">
                    <dt className="text-navy-400">Approved</dt>
                    <dd className="tabular-nums font-medium text-navy-800">
                      {l.approvedQuantity != null ? Number(l.approvedQuantity) : '—'}
                    </dd>
                  </div>
                </dl>
              </li>
            )
          })}
        </ul>
        <div className="hidden overflow-x-auto sm:block">
          <table className="w-full text-left text-sm">
            <thead className="bg-navy-50 text-navy-500">
              <tr>
                <th className="px-4 py-3 font-medium">Product</th>
                <th className="px-4 py-3 font-medium text-right">In stock now</th>
                <th className="px-4 py-3 font-medium text-right">Reorder level</th>
                <th className="px-4 py-3 font-medium text-right">Requested</th>
                <th className="px-4 py-3 font-medium text-right">Approved</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-navy-100">
              {request.lines.map((l) => {
                const low = Number(l.currentStock) <= Number(l.reorderLevel ?? 0)
                return (
                  <tr key={l.id}>
                    <td className="px-4 py-3">
                      <p className="font-medium text-navy-800">{l.productName}</p>
                      <p className="text-xs text-navy-400">
                        {l.productSku}
                        {l.reorderSuggestionId && ' · from reorder suggestion'}
                      </p>
                    </td>
                    <td className={`px-4 py-3 text-right tabular-nums ${low ? 'font-medium text-orange-600' : 'text-navy-600'}`}>
                      {Number(l.currentStock)}
                    </td>
                    <td className="px-4 py-3 text-right tabular-nums text-navy-600">{Number(l.reorderLevel ?? 0)}</td>
                    <td className="px-4 py-3 text-right tabular-nums text-navy-800">{Number(l.requestedQuantity)}</td>
                    <td className="px-4 py-3 text-right tabular-nums font-medium text-navy-800">
                      {l.approvedQuantity != null ? Number(l.approvedQuantity) : '—'}
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      </div>

      <NewStockRequestModal
        open={modal === 'edit'}
        onClose={() => setModal(null)}
        onSubmit={handleEdit}
        saving={saving}
        request={request}
      />
      <ApproveStockRequestModal
        open={modal === 'approve'}
        onClose={() => setModal(null)}
        onSubmit={(payload) => act('approve', payload, 'Request approved')}
        saving={saving}
        request={request}
      />
      <RejectStockRequestModal
        open={modal === 'reject'}
        onClose={() => setModal(null)}
        onSubmit={(payload) => act('reject', payload, 'Request rejected')}
        saving={saving}
        request={request}
      />
      <CreatePoFromRequestModal
        open={modal === 'po'}
        onClose={() => setModal(null)}
        onSubmit={handleCreatePo}
        saving={saving}
        request={request}
      />
    </div>
  )
}
